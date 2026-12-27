package app.ezcall.receiver

import android.annotation.SuppressLint
import android.app.Notification
import android.app.KeyguardManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Intent
import androidx.core.net.toUri
import androidx.core.content.edit
import android.widget.Toast
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import app.ezcall.android.CompanionTools
import app.ezcall.android.NearbyFiles
import app.ezcall.android.ezcallContext
import org.json.JSONObject

internal class CompanionActivity : CompanionTools() {
    override val hosting = false
    override fun peers() = if (ReceiverService.current?.toolsReady == true)
        mapOf("sender" to label("Sender", "فرستنده")) else emptyMap()
    override fun transmit(peer: String, packet: JSONObject) = ReceiverService.current?.sendTool(packet) == true
    private val request = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allow ->
        setAllowed(this, allow)
        if (!allow) note(label("Allow notifications in Android settings to receive alerts.",
            "برای دریافت اعلان‌ها، دسترسی اعلان را در تنظیمات اندروید فعال کنید."))
        render()
    }

    override fun options(panel: LinearLayout) {
        with(panel) {
            caption(label("Receive new notifications from the apps selected on your Sender. Their text may contain private information.",
                "اعلان‌های جدید برنامه‌های انتخابی روی فرستنده دریافت می‌شوند. متن آن‌ها ممکن است خصوصی باشد."))
            toggle(label("Receive app notifications", "دریافت اعلان برنامه‌ها"),
                getSharedPreferences("companion", MODE_PRIVATE).getBoolean("alerts", false)) { on ->
                if (on && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) request.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else setAllowed(context, on)
            }
        }
    }

    companion object {
        const val CHANNEL = "companion-notices"
        fun setAllowed(context: Context, enabled: Boolean) {
            context.getSharedPreferences("companion", Context.MODE_PRIVATE).edit { putBoolean("alerts", enabled) }
            ReceiverService.current?.takeIf { it.toolsReady }?.advertiseTools()
            if (!enabled) {
                val manager = context.getSystemService(NotificationManager::class.java)
                manager.activeNotifications.filter { it.notification.channelId == CHANNEL }.forEach { manager.cancel(it.tag, it.id) }
            }
        }

        @SuppressLint("MissingPermission")
        fun notice(context: Context, packet: JSONObject) {
            if (!context.getSharedPreferences("companion", Context.MODE_PRIVATE).getBoolean("alerts", false)) return
            val id = packet.optString("id")
            if (!NearbyFiles.validId(id)) return
            val manager = context.getSystemService(NotificationManager::class.java)
            if (!manager.areNotificationsEnabled()) return
            val fa = context.ezcallContext().resources.configuration.locales[0].language == "fa"
            manager.createNotificationChannel(NotificationChannel(CHANNEL, if (fa) "اعلان‌های فرستنده" else "Sender apps",
                NotificationManager.IMPORTANCE_DEFAULT))
            val title = packet.optString("app").take(64)
            val text = listOf(packet.optString("title").take(128), packet.optString("body").take(420))
                .filter(String::isNotBlank).joinToString("\n")
            val builder = Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_ezcall_notification).setContentTitle(title).setContentText(text)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setStyle(Notification.BigTextStyle().bigText(text))
                .setTimeoutAfter(3_600_000)
            if (packet.opt("canReply") == true) {
                val reply = Intent(context, SharedNoticeReply::class.java).setData("ezcall-notice://reply/$id".toUri())
                val action = PendingIntent.getBroadcast(context, 0, reply,
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_ONE_SHOT)
                val label = if (fa) "پاسخ" else "Reply"
                val button = Notification.Action.Builder(null, label, action)
                    .addRemoteInput(RemoteInput.Builder("reply").setLabel(label).build())
                    .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
                if (Build.VERSION.SDK_INT >= 31) button.setAuthenticationRequired(true)
                builder.addAction(button.build())
            }
            manager.notify(CHANNEL, id.hashCode(), builder.build())
        }
    }
}

internal class SharedNoticeReply : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.data?.lastPathSegment?.takeIf(NearbyFiles::validId) ?: return
        val body = RemoteInput.getResultsFromIntent(intent)?.getCharSequence("reply")?.toString() ?: return
        if (!context.getSharedPreferences("companion", Context.MODE_PRIVATE).getBoolean("alerts", false) ||
            context.getSystemService(KeyguardManager::class.java).isDeviceLocked || body.isBlank() || body.length > 1_000 ||
            ReceiverService.current?.sendTool(JSONObject().put("type", "notice_reply")
                .put("id", id).put("body", body)) != true) result(context, id, false)
    }

    companion object {
        fun result(context: Context, id: String, ok: Boolean) {
            if (!NearbyFiles.validId(id)) return
            context.getSystemService(NotificationManager::class.java).cancel(CompanionActivity.CHANNEL, id.hashCode())
            val fa = context.ezcallContext().resources.configuration.locales[0].language == "fa"
            val message = if (ok) {
                if (fa) "پاسخ به برنامهٔ مبدأ تحویل شد" else "Reply passed to the source app"
            } else if (fa) "ارسال پاسخ ممکن نشد. برنامهٔ مبدأ را بررسی کنید." else "Couldn't reply. Check the source app."
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
}
