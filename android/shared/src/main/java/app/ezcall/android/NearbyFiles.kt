package app.ezcall.android

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.Closeable
import java.lang.ref.WeakReference
import java.util.UUID
import kotlin.concurrent.thread

/** One bounded, explicitly accepted transfer. The SIM phone always hosts the Wi-Fi socket.
 * Only metadata and acknowledgements travel over the existing authenticated control link. */
internal class NearbyFiles(
    context: Context,
    private val host: Boolean,
    private val send: (String, JSONObject) -> Boolean,
    private val changed: () -> Unit,
) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var socket: Closeable? = null
    private var pending: Transfer? = null
    private var timeout: Runnable? = null
    var result: Boolean? = null
        private set
    var received: ByteArray? = null
        private set
    val current get() = pending
    data class Transfer(val id: String, val peer: String, val name: String, val bytes: Int,
                        val upload: ByteArray?, var accepted: Boolean = false,
                        var served: Boolean = false, var acknowledged: Boolean = false) {
        fun packet(type: String) = JSONObject().put("type", type).put("id", id)
    }

    private fun begin(item: Transfer) {
        pending = item
        result = null
        timeout = Runnable { if (pending === item) cancel() }.also { handler.postDelayed(it, 90_000) }
    }

    fun offer(peer: String, name: String, data: ByteArray) {
        if (pending != null || data.size !in 1..LIMIT) return
        val item = Transfer(UUID.randomUUID().toString(), peer, cleanName(name), data.size, data)
        begin(item)
        if (!send(peer, item.packet("file_invite").put("name", item.name).put("bytes", item.bytes))) finish(false)
        else changed()
    }

    fun handle(peer: String, message: JSONObject) {
        val id = message.optString("id")
        val type = message.optString("type")
        if (type == "file_invite") {
            val size = message.opt("bytes") as? Int ?: return
            val name = message.opt("name") as? String ?: return
            if (size !in 1..LIMIT || !validId(id)) return
            if (pending != null) {
                if (pending?.id != id || pending?.peer != peer)
                    send(peer, JSONObject().put("type", "file_cancel").put("id", id))
                return
            }
            begin(Transfer(id, peer, cleanName(name), size, null))
            changed()
            return
        }
        val item = pending?.takeIf { it.peer == peer && it.id == id } ?: return
        if (received != null) return
        when (type) {
            "file_cancel" -> finish(false)
            "file_accept" -> if (host && !item.accepted && item.upload != null) {
                item.accepted = true
                serve(item)
            }
            "file_lan" -> if (!host && socket == null && (item.upload != null || item.accepted)) {
                val offer = RecordingLanOffer.read(message) ?: return cancel()
                if (offer.bytes != item.bytes.toLong() || offer.recordingId != item.id) {
                    offer.key.fill(0)
                    return cancel()
                }
                item.accepted = true
                val output = if (item.upload == null) ByteArray(item.bytes) else null
                var offset = 0
                val client = RecordingLanClient(offer, upload = item.upload)
                socket = client
                client.start(app, { chunk ->
                    chunk.copyInto(checkNotNull(output), offset)
                    offset += chunk.size
                }) { ok -> handler.post {
                    if (pending === item) {
                        if (ok) {
                            send(peer, item.packet("file_done"))
                            finish(true, output)
                        } else cancel()
                    }
                } }
                changed()
            }
            "file_done" -> if (host && item.upload != null && item.accepted && socket != null) {
                item.acknowledged = true
                if (item.served) finish(true)
            }
        }
    }

    fun accept() {
        val item = pending?.takeIf { it.upload == null && !it.accepted } ?: return
        item.accepted = true
        if (host) serve(item)
        else if (!send(item.peer, item.packet("file_accept"))) finish(false)
        changed()
    }

    private fun serve(item: Transfer) {
        changed()
        thread(name = "ezcall-file-offer", isDaemon = true) {
            val data = item.upload ?: ByteArray(item.bytes)
            val server = runCatching {
                RecordingLanServer.file(data, item.upload == null, LanAudio.wifiAddresses(app))
            }.getOrNull()
            handler.post {
                if (pending !== item) { server?.close(); return@post }
                if (server == null) { cancel(); return@post }
                socket = server
                val offer = server.offer(item.id)
                val packet = offer.write(item.packet("file_lan"))
                offer.key.fill(0)
                if (!send(item.peer, packet)) { cancel(); return@post }
                server.start { ok -> handler.post {
                    if (pending === item && received == null) {
                        if (!ok) cancel()
                        else if (item.upload == null) finish(true, data)
                        else {
                            item.served = true
                            if (item.acknowledged) finish(true)
                        }
                    }
                } }
            }
        }
    }

    fun cancel(notify: Boolean = true) {
        val item = pending ?: return
        if (notify && received == null) send(item.peer, item.packet("file_cancel"))
        finish(false)
    }

    fun saved() = finish(true)

    private fun finish(ok: Boolean, data: ByteArray? = null) {
        timeout?.let(handler::removeCallbacks)
        timeout = null
        socket?.close()
        socket = null
        received = data
        if (data == null) pending = null
        result = ok
        changed()
    }

    companion object {
        const val LIMIT = 8 * 1024 * 1024
        private val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        fun validId(id: String) = uuid.matches(id)
        fun cleanName(raw: String) = raw.filter { it !in "/\\:" && !it.isISOControl() &&
            it !in '\u202a'..'\u202e' && it !in '\u2066'..'\u2069' }.trim(' ', '.').take(100).ifBlank { "file" }

        // Accepting offers requires the transfer screen on both phones. No background file imports.
        private var screen: WeakReference<NearbyFiles>? = null
        var open: NearbyFiles?
            get() = screen?.get()
            set(value) { screen = value?.let { WeakReference(it) } }
        fun dispatch(peer: String, message: JSONObject, busy: Boolean, reply: (JSONObject) -> Unit) {
            val target = open
            if (busy || target == null) {
                val id = message.optString("id")
                if (message.optString("type") == "file_invite" && validId(id))
                    reply(JSONObject().put("type", "file_cancel").put("id", id))
            } else target.handle(peer, message)
        }
        fun interrupted(peer: String? = null) {
            open?.let { screen ->
                if (screen.received == null && (peer == null || peer == screen.current?.peer))
                    screen.cancel(notify = false)
            }
        }
    }
}
