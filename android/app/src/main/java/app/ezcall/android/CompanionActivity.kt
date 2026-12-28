package app.ezcall.android

import android.app.Notification
import android.app.RemoteInput
import android.os.Bundle
import android.os.SystemClock
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.widget.LinearLayout
import androidx.core.content.edit
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject
import java.util.UUID
import kotlin.concurrent.thread

internal class CompanionActivity : CompanionTools() {
    override val hosting = true
    private val saved by lazy { getSharedPreferences("pair", MODE_PRIVATE) }
    override fun peers() = PairedReceivers(this).records().filter {
        !it.paused && !it.needsRepair && RelayService.toolsConnected(it.id)
    }.associate { it.id to (it.name?.takeIf(String::isNotBlank) ?: it.platform?.label.orEmpty()) + " · " + it.id.take(5) }

    override fun transmit(peer: String, packet: JSONObject) = RelayService.sendTool(peer, packet)

    override fun options(panel: LinearLayout) = with(panel) {
        caption(label("Choose which apps may share new notification titles and text with one connected phone. They can contain private information. Enable receipt on the other phone too.",
            "عنوان و متن اعلان‌های جدید برنامه‌های انتخابی ممکن است خصوصی باشد. فقط یک گوشی متصل را انتخاب و دریافت اعلان را روی آن هم روشن کنید."))
        val chosen = saved.getString("mirrorPeer", null)
        if (chosen != null) button(label("Stop sharing notifications", "توقف اشتراک اعلان‌ها")) {
            SharedAlerts.revoke()
            saved.edit { remove("mirrorPeer").remove("mirrorApps").remove("mirrorReplies") }
            render()
        }
        val allowed = if (Build.VERSION.SDK_INT >= 27) {
            getSystemService(android.app.NotificationManager::class.java)
                .isNotificationListenerAccessGranted(ComponentName(context, SharedAlerts::class.java))
        } else packageName in androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context)
        if (!allowed) button(label("Grant notification access", "اجازهٔ دسترسی به اعلان‌ها")) {
            runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                .onFailure { note(label("Open Notification access in Settings.", "دسترسی اعلان‌ها را در تنظیمات باز کنید.")) }
        }
        else if (peers().isEmpty()) caption(label("Connect a paired phone to choose apps.",
            "برای انتخاب برنامه‌ها، یک گوشی جفت‌شده را متصل کنید."))
        else peers().forEach { (id, name) ->
            val count = if (chosen == id) saved.getStringSet("mirrorApps", emptySet()).orEmpty().size else 0
            button(label("Choose apps for $name ($count)", "انتخاب برنامه‌ها برای $name ($count)")) { apps(id) }
        }
        if (allowed && chosen != null && Build.VERSION.SDK_INT >= 28) {
            toggle(label("Allow quick replies from the selected phone", "اجازهٔ پاسخ سریع از گوشی انتخابی"),
                saved.getBoolean("mirrorReplies", false)) { enabled ->
                SharedAlerts.revoke()
                saved.edit { putBoolean("mirrorReplies", enabled) }
            }
            caption(label("For five minutes, the other phone can reply as you through supported app notifications. This may incur messaging charges.",
                "گوشی دیگر تا پنج دقیقه می‌تواند از طرف شما به اعلان‌های سازگار پاسخ بدهد. ارسال پیام ممکن است هزینه داشته باشد."))
        }
        mailbox(panel)
    }

    private fun apps(id: String) {
        val notes = saved.getStringSet("mirrorApps", emptySet()).orEmpty()
        val picked = if (saved.getString("mirrorPeer", null) == id) notes.toMutableSet() else mutableSetOf()
        thread(name = "ezcall-shareable-apps") {
            val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .filterNot { SharedAlerts.excluded(it.activityInfo.packageName) }
                .distinctBy { it.activityInfo.packageName }
                .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
                .sortedBy { it.second.lowercase() }
            runOnUiThread {
                if (isFinishing || isDestroyed || id !in peers()) return@runOnUiThread
                val labels = apps.map { (pkg, name) -> "$name\n$pkg" }.toTypedArray()
                MaterialAlertDialogBuilder(this)
                    .setTitle(label("Share with ", "اشتراک با ") + peers()[id])
                    .setMultiChoiceItems(labels, BooleanArray(apps.size) { apps[it].first in picked }) { _, index, checked ->
                        if (checked) picked.add(apps[index].first) else picked.remove(apps[index].first)
                    }.setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(label("Save", "ذخیره")) { _, _ ->
                        if (id in peers()) {
                            SharedAlerts.revoke()
                            saved.edit {
                                if (id != saved.getString("mirrorPeer", null) || picked.isEmpty()) remove("mirrorReplies")
                                putString("mirrorPeer", id.takeIf { picked.isNotEmpty() })
                                putStringSet("mirrorApps", picked)
                            }
                            render()
                        }
                    }.show()
            }
        }
    }

    private var preparing = false
    private fun mailbox(panel: LinearLayout) {
        with(panel) {
            heading(label("Voicemail", "صندوق صوتی"))
            caption(label("As the default dialer, answer an unanswered SIM call after 25 seconds. Play the recording notice and tone, then save up to 60 seconds in Recordings. If the greeting cannot be verified on the call, the call ends without recording. Enable only with consent. Carrier voicemail may answer first.",
                "اگر موفون شماره‌گیر پیش‌فرض باشد، بعد از ۲۵ ثانیه به تماس بی‌پاسخ سیم‌کارت پاسخ می‌دهد. پس از اعلام ضبط و بوق، حداکثر ۶۰ ثانیه در ضبط‌های تماس ذخیره می‌شود. اگر ارسال پیام صوتی تأیید نشود، تماس بدون ضبط پایان می‌یابد. فقط با رضایت روشن کنید. ممکن است اپراتور زودتر پاسخ دهد."))
            if (preparing) {
                caption(label("Preparing the offline greeting…", "در حال آماده‌سازی پیام آفلاین…"))
                return
            }
            toggle(label("Answer unanswered calls", "پاسخ به تماس‌های بی‌پاسخ"), Mailbox.enabled(context)) { on ->
                if (on && (!SenderInCallService.roleHeld(context) || RelayState.audio != CallAudio.Status.TWO_WAY))
                    note(label("Set MoPhone as default dialer and set up two-way audio first.",
                        "ابتدا موفون را شماره‌گیر پیش‌فرض کنید و صدای دوطرفه را راه‌اندازی کنید."))
                else if (on && (Mailbox.route(context) == null || !Feature.CALLS.active(context) || !Feature.CONTROL.active(context)))
                    note(label("Enable calls and call control, then verify two-way audio with Pezhvak on Android 14 or later.",
                        "تماس و کنترل تماس را فعال کنید و صدای دوطرفه را با پژواک روی اندروید ۱۴ یا جدیدتر تأیید کنید."))
                else if (!on) RelayService.setMailbox(context, false)
                else {
                    preparing = true
                    MailboxPrompt.prepare(context, fa) { ready ->
                        preparing = false
                        if (!isDestroyed && !isFinishing) {
                            if (ready) RelayService.setMailbox(context, true)
                            else note(label("Install an offline English text-to-speech voice and try again.",
                                "صدای آفلاین فارسی را برای تبدیل متن به گفتار نصب کنید و دوباره امتحان کنید."))
                            render()
                        }
                    }
                }
                render()
            }
        }
    }
}

internal class SharedAlerts : NotificationListenerService() {
    companion object {
        private data class Reply(val peer: String, val pkg: String, val key: String, val expires: Long,
                                 val action: Notification.Action, val input: RemoteInput)
        private val replies = linkedMapOf<String, Reply>()

        fun revoke(peer: String? = null) {
            replies.entries.removeAll { peer == null || it.value.peer == peer }
        }

        // A one-shot action belongs to the exact notification and connection that offered it.
        // Never accept a package, recipient, intent or action supplied by the other device.
        fun reply(context: Context, peer: String, id: String, body: String): Boolean {
            val item = replies[id]?.takeIf { it.peer == peer } ?: return false
            replies.remove(id)
            val pref = context.getSharedPreferences("pair", Context.MODE_PRIVATE)
            if (SystemClock.elapsedRealtime() >= item.expires || body.isBlank() || body.length > 1_000 ||
                !pref.getBoolean("mirrorReplies", false) || pref.getString("mirrorPeer", null) != peer ||
                item.pkg !in pref.getStringSet("mirrorApps", emptySet()).orEmpty()) return false
            return runCatching {
                val intent = Intent()
                RemoteInput.addResultsToIntent(arrayOf(item.input), intent, Bundle().apply {
                    putCharSequence(item.input.resultKey, body)
                })
                item.action.actionIntent.send(context, 0, intent)
            }.isSuccess
        }

        private fun action(sbn: StatusBarNotification, peer: String): Reply? {
            if (Build.VERSION.SDK_INT < 28) return null
            val action = sbn.notification.actions.orEmpty().singleOrNull {
                it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY &&
                    it.actionIntent?.creatorPackage == sbn.packageName &&
                    (Build.VERSION.SDK_INT < 31 || !it.isAuthenticationRequired)
            } ?: return null
            val input = action.remoteInputs?.singleOrNull()?.takeIf { it.allowFreeFormInput } ?: return null
            return Reply(peer, sbn.packageName, sbn.key, SystemClock.elapsedRealtime() + 300_000, action, input)
        }

        fun excluded(pkg: String) = pkg == "com.mortedza.mophone.sender" || pkg == "app.ezcall.receiver" ||
            pkg == "android" || pkg == "com.android.systemui"
        fun shareable(flags: Int, visibility: Int, category: String?) =
            visibility != Notification.VISIBILITY_SECRET &&
                flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_GROUP_SUMMARY or
                    Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_LOCAL_ONLY) == 0 &&
                category != Notification.CATEGORY_CALL
    }

    private val sent = object : LinkedHashMap<String, Int>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?) = size > 100
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        replies.entries.removeAll { it.value.key == sbn.key || it.value.expires <= SystemClock.elapsedRealtime() }
        if (excluded(pkg) || pkg == packageName || sbn.user != android.os.Process.myUserHandle()) return
        val pref = getSharedPreferences("pair", Context.MODE_PRIVATE)
        val peer = pref.getString("mirrorPeer", null) ?: return
        if (pkg !in pref.getStringSet("mirrorApps", emptySet()).orEmpty() || !RelayService.toolsConnected(peer, notices = true)) return
        val n = sbn.notification
        if (!shareable(n.flags, n.visibility, n.category)) return
        runCatching {
            val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().take(128)
            val text = (n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: n.extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty().take(420)
            if (title.isBlank() && text.isBlank()) return
            val hash = Triple(peer, title, text).hashCode()
            val reply = if (pref.getBoolean("mirrorReplies", false)) action(sbn, peer) else null
            if (reply == null && sent[sbn.key] == hash) return
            val app = packageManager.getApplicationInfo(pkg, 0).loadLabel(packageManager).toString().take(64)
            val id = UUID.randomUUID().toString()
            if (RelayService.sendTool(peer, PhoneData.packet("app_notice", id)
                .put("app", app).put("title", title).put("body", text).put("canReply", reply != null))) {
                sent[sbn.key] = hash
                if (reply != null) {
                    if (replies.size >= 40) replies.remove(replies.keys.first())
                    replies[id] = reply
                }
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        sent.remove(sbn.key)
        replies.entries.removeAll { it.value.key == sbn.key }
    }

    override fun onListenerDisconnected() {
        revoke()
        sent.clear()
    }
}
