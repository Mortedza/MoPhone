package app.ezcall.android

import android.content.Context
import android.media.AudioFormat
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.Call
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.sin

/** No remote participant owns a mailbox call. All Telecom decisions run on the main looper. */
internal class Mailbox(private val context: Context, private val controls: SenderCallControls,
                       private val audio: () -> CallAudio?, private val idle: () -> Boolean,
                       private val nextAttempt: () -> Int) {
    private val handler = Handler(Looper.getMainLooper())
    private var waiting: String? = null
    private var answered: SenderCallControls.RingingDestination? = null
    private var callId: String? = null
    private var prompt: ByteArray? = null
    private var attempt = 0
    private var playing = false
    private var recording = false
    private var confirmed = false
    private var greetingEnded = false
    private val recorder by lazy {
        CallRecorder(context.applicationContext, onState = { status ->
            handler.post {
                if (status is CallRecorder.Status.Failed && status.callId == callId) stop()
                RelayState.notifyRecordingsChanged()
            }
        })
    }
    val active get() = answered != null
    fun owns(token: Int) = token > 0 && token == attempt && active
    private val timeout = Runnable { stop() }
    private val answer = Runnable {
        val id = waiting ?: return@Runnable
        waiting = null
        val destination = controls.mailboxDestination(id) ?: return@Runnable
        if (!canAnswer() || prompt == null || destination.native.details.videoState != 0) return@Runnable
        answered = destination
        callId = id
        if (!controls.answerOnHandset(id)) { clear(); return@Runnable }
        handler.postDelayed(timeout, 12_000)
    }

    private fun canAnswer() = enabled(context) && idle() && !recorder.busy &&
        SenderInCallService.calls().size == 1 && controls.enabled() &&
        audio()?.status == CallAudio.Status.TWO_WAY && route(context) != null

    fun update(rows: List<SenderCallControls.Snapshot>) {
        val destination = answered
        if (destination != null) {
            val current = rows.singleOrNull { it.call.id == callId }
            val state = destination.native.stateCompat
            if (current == null || current.owner != null || !enabled(context) ||
                SenderInCallService.calls().size != 1 || !idle()) {
                stop(disconnect = current?.owner == null)
                return
            }
            if (state == Call.STATE_RINGING && attempt == 0) return
            if (state != Call.STATE_ACTIVE) { stop(disconnect = state == Call.STATE_HOLDING); return }
            if (attempt != 0) return
            val path = route(context) ?: return stop()
            val engine = audio() ?: return stop()
            attempt = nextAttempt()
            engine.begin(current.call.id, attempt, 480, path.media, supportsPairs = false,
                normal = path.normal, lanPcm = false, isolateHandset = true, method = path.method, mailbox = true)
            return
        }
        val row = rows.singleOrNull()
        val candidate = row?.takeIf { it.incoming && it.owner == null && it.call.state == "ringing" &&
            canAnswer() }?.call?.id
        if (candidate == waiting) return
        clear()
        if (candidate == null) return
        waiting = candidate
        val file = greeting(context)
        kotlin.concurrent.thread(name = "ezcall-mailbox-prompt") {
            val bytes = runCatching { file.takeIf { it.length() in 1..MAX_BYTES }?.readBytes() }.getOrNull()
            handler.post {
                if (waiting == candidate && bytes != null && bytes.size % AudioBridge.FRAME_BYTES == 0)
                    prompt = bytes
            }
        }
        handler.postDelayed(answer, RING_MS)
    }

    fun started(token: Int, uplink: Boolean) {
        if (!owns(token)) return
        if (!uplink) stop() else audio()?.setReceiverReady(token)
    }

    fun activated(token: Int) {
        if (!owns(token) || playing) return
        val engine = audio() ?: return stop()
        val pcm = prompt ?: return stop()
        playing = true
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, 15_000)
        engine.playMailboxPrompt(token, pcm) { done ->
            handler.post {
                if (!owns(token)) return@post
                if (!done) { stop(); return@post }
                handler.postDelayed({
                    if (!owns(token)) return@postDelayed
                    greetingEnded = true
                    if (confirmed) startRecording(engine)
                    else handler.postDelayed({ if (owns(token) && !recording) stop() }, 1_000)
                }, 300)
            }
        }
    }

    // A previous calibration selects the route. The current call must independently
    // confirm the injected greeting before we can retain any of the caller's voice.
    fun checked(token: Int, result: Int) {
        if (!owns(token) || !playing || recording) return
        if (result != AudioBridge.CHECK_REACHED) return stop()
        confirmed = true
        if (greetingEnded) startRecording(audio() ?: return stop())
    }

    private fun startRecording(engine: CallAudio) {
        val destination = answered ?: return
        val id = callId ?: return
        if (!confirmed || !greetingEnded || !idle() || !enabled(context) || destination.native.stateCompat != Call.STATE_ACTIVE ||
            SenderInCallService.calls().size != 1 || controls.stateOf(id) != "active") return stop()
        val fa = context.ezcallContext().resources.configuration.locales[0].language == "fa"
        val prefix = if (fa) "پیام صوتی" else "Voicemail"
        val identify = Feature.CALLER.active(context)
        val name = if (identify) SenderInCallService.callerName(context, destination.native) else null
        val title = if (name.isNullOrBlank()) prefix else "$prefix · $name"
        val result = recorder.start(id, if (identify) destination.number else "", title, "in", destination.subscription)
        if (result !is CallRecorder.StartResult.Started) return stop()
        recording = true
        engine.setRecordingTap(id, recorder)
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, RECORD_MS)
    }

    fun stop(disconnect: Boolean = true) {
        val native = answered?.native
        if (attempt > 0) {
            val engine = audio()
            if (recording) {
                engine?.setRecordingTap(null, null)
                recorder.stop(callId)
            }
            engine?.end(restoreHandset = true)
        }
        clear()
        if (disconnect && native != null && native in SenderInCallService.calls() &&
            native.stateCompat in setOf(Call.STATE_ACTIVE, Call.STATE_HOLDING)) runCatching { native.disconnect() }
    }

    private fun clear() {
        handler.removeCallbacks(answer)
        handler.removeCallbacks(timeout)
        waiting = null
        answered = null
        callId = null
        attempt = 0
        prompt = null
        playing = false
        recording = false
        confirmed = false
        greetingEnded = false
    }

    companion object {
        const val RING_MS = 25_000L
        const val RECORD_MS = 60_000L
        const val MAX_BYTES = 48_000L * 2 * 12
        fun greeting(context: Context) = File(context.noBackupFilesDir, "voicemail.pcm")
        fun enabled(context: Context) = context.getSharedPreferences("mailbox", Context.MODE_PRIVATE)
            .getBoolean("enabled", false)

        // Never experiment with an unverified uplink on a call answered unattended.
        fun route(context: Context): CallAudioCalibration.Route? {
            if (!supportsHandsetAudioIsolation()) return null
            val calibrated = PairedReceivers(context).records().asSequence().filterNot { it.paused || it.needsRepair }
                .mapNotNull { UplinkHealth.calibration(context, it.id) }
                .firstOrNull { !it.method.reduced && it.sim == SimPath.SYSTEM }
            if (calibrated != null) return calibrated
            val normal = UplinkHealth.preferredAutomaticRouteIsNormal(context) ?: false
            return listOf(normal, !normal).firstOrNull { UplinkHealth.confirmed(context, !it) }
                ?.let { CallAudioCalibration.Route(it, CallMedia.GATT) }
        }
    }
}

/** Prepare the spoken notice before enabling auto-answer. Never send text or call audio to an online voice. */
internal object MailboxPrompt {
    fun build(bytes: ByteArray, rate: Int): ByteArray {
        require(rate in 8_000..96_000 && bytes.size in rate..rate * 20 && bytes.size % 2 == 0)
        val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val length = (input.limit().toLong() * 48_000 / rate).toInt()
        val start = 9_600
        val tone = start + length + 9_600
        val size = ((tone + 14_400 + 959) / 960) * 960
        val result = ByteArray(size * 2)
        val output = ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        var voiced = 0
        for (index in 0 until length) {
            val sample = input[(index.toLong() * rate / 48_000).toInt()]
            if (kotlin.math.abs(sample.toInt()) > 300) voiced++
            output.put(start + index, sample)
        }
        require(voiced > 2_400)
        for (i in 0 until 12_000) {
            val gain = minOf(240, i, 11_999 - i) / 240.0
            output.put(tone + i, (sin(2 * PI * 880 * i / 48_000) * 7_000 * gain).toInt().toShort())
        }
        return result
    }

    fun prepare(context: Context, persian: Boolean, done: (Boolean) -> Unit) {
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        val finished = AtomicBoolean()
        val id = UUID.randomUUID().toString()
        val output = File(app.cacheDir, "$id.wav")
        var engine: TextToSpeech? = null
        fun finish(data: ByteArray? = null) {
            if (!finished.compareAndSet(false, true)) return
            main.post {
                engine?.shutdown()
                output.delete()
                val ok = data != null && runCatching { Mailbox.greeting(app).writeBytes(data) }.isSuccess
                done(ok)
            }
        }
        main.postDelayed({ finish() }, 15_000)
        engine = TextToSpeech(app) { status ->
            main.post {
                val tts = engine
                if (finished.get() || tts == null || status != TextToSpeech.SUCCESS) {
                    finish()
                    return@post
                }
                runCatching {
                    val lang = if (persian) "fa" else "en"
                    val voice = tts.voices.orEmpty().firstOrNull {
                        !it.isNetworkConnectionRequired && it.locale.language == lang &&
                            "notInstalled" !in it.features.orEmpty()
                    } ?: error("No offline voice")
                    check(tts.setVoice(voice) == TextToSpeech.SUCCESS)
                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        val pcm = ByteArrayOutputStream()
                        var rate = 0
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onError(utteranceId: String?) = finish()
                        override fun onBeginSynthesis(utteranceId: String?, sampleRateInHz: Int, audioFormat: Int, channelCount: Int) {
                            if (channelCount != 1 || audioFormat != AudioFormat.ENCODING_PCM_16BIT) finish()
                            else rate = sampleRateInHz
                        }
                        override fun onAudioAvailable(utteranceId: String?, audio: ByteArray) {
                            if (pcm.size() + audio.size > 2_000_000) finish()
                            else if (!finished.get()) pcm.write(audio)
                        }
                        override fun onDone(utteranceId: String?) {
                            finish(runCatching { build(pcm.toByteArray(), rate) }.getOrNull())
                        }
                    })
                    val notice = if (persian) "تماس شما به صندوق صوتی منتقل شد. اگر مایل هستید، بعد از بوق پیام بگذارید. پیام شما ضبط می‌شود."
                        else "You have reached voicemail. If you agree to be recorded, please leave a message after the tone."
                    check(tts.synthesizeToFile(notice, android.os.Bundle(), output, id) == TextToSpeech.SUCCESS)
                }.onFailure { finish() }
            }
        }
    }
}
