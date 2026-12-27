package app.ezcall.android

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textview.MaterialTextView
import org.json.JSONObject
import kotlin.concurrent.thread

internal abstract class CompanionTools : AppCompatActivity() {
    protected abstract val hosting: Boolean
    protected abstract fun peers(): Map<String, String>
    protected abstract fun transmit(peer: String, packet: JSONObject): Boolean
    protected abstract fun options(panel: LinearLayout)
    protected val fa get() = resources.configuration.locales[0].language == "fa"
    protected fun label(en: String, persian: String) = if (fa) persian else en
    protected fun note(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    protected fun LinearLayout.heading(value: String) = addView(MaterialTextView(context).apply {
        text = value
        setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
        ViewCompat.setAccessibilityHeading(this, true)
        setPadding(0, dp(20), 0, 0)
    })
    protected fun LinearLayout.caption(value: String) = addView(MaterialTextView(context).apply {
        text = value
        accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        setPadding(0, dp(12), 0, dp(8))
    })
    protected fun LinearLayout.button(title: String, clicked: () -> Unit) = addView(MaterialButton(context).apply {
        text = title
        isAllCaps = false
        minHeight = dp(48)
        setOnClickListener { clicked() }
    })
    protected fun LinearLayout.toggle(title: String, enabled: Boolean, change: (Boolean) -> Unit) =
        MaterialSwitch(context).also { control ->
            control.text = title
            control.switchPadding = dp(12)
            control.isChecked = enabled
            control.minHeight = dp(52)
            control.setOnClickListener { change(control.isChecked) }
            addView(control)
        }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private val files by lazy { NearbyFiles(this, hosting, ::transmit, ::render) }
    private lateinit var panel: LinearLayout
    private var target: String? = null
    private var working = false
    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = target
        target = null
        if (uri != null && id != null) load(uri, id)
    }
    private val save = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val data = files.received
        if (uri != null && data != null && !working) {
            working = true
            render()
            thread(name = "ezcall-file-save") {
                val ok = runCatching { checkNotNull(contentResolver.openOutputStream(uri)).use { it.write(data) } }.isSuccess
                runOnUiThread {
                    working = false
                    if (ok) files.saved() else {
                        note(label("Could not save this file.", "ذخیرهٔ فایل انجام نشد."))
                        render()
                    }
                }
            }
        }
    }

    private fun load(uri: Uri, id: String) {
        working = true
        render()
        thread(name = "ezcall-file-read") {
            val result = runCatching {
                val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "file"
                val data = checkNotNull(contentResolver.openInputStream(uri)).use { source ->
                    val bytes = ByteArray(NearbyFiles.LIMIT)
                    var size = 0
                    while (size < bytes.size) {
                        val count = source.read(bytes, size, bytes.size - size)
                        if (count < 0) break
                        require(count > 0)
                        size += count
                    }
                    require(size > 0 && (size < bytes.size || source.read() == -1))
                    bytes.copyOf(size)
                }
                name to data
            }.getOrNull()
            runOnUiThread {
                working = false
                if (isDestroyed || isFinishing) return@runOnUiThread
                if (result != null && NearbyFiles.open === files && files.current == null && id in peers())
                    files.offer(id, result.first, result.second)
                else note(label("Check the connection and choose a nonempty file up to 8 MB.",
                    "اتصال را بررسی و فایلی غیرخالی تا ۸ مگابایت انتخاب کنید."))
                render()
            }
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val toolbar = MaterialToolbar(this).apply {
            setTitleCentered(false)
            title = label("Sharing tools", "ابزارهای اشتراک‌گذاری")
            setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            navigationContentDescription = label("Back", "بازگشت")
            setNavigationOnClickListener { finish() }
        }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), 0, dp(20), dp(24))
        }
        root.addView(toolbar)
        root.addView(ScrollView(this).apply { addView(panel) }, LinearLayout.LayoutParams(-1, 0, 1f))
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        NearbyFiles.open = files
        render()
    }

    override fun onStop() {
        if (NearbyFiles.open === files) NearbyFiles.open = null
        if (files.received == null) files.cancel()
        super.onStop()
    }

    protected fun render() {
        if (!::panel.isInitialized || isDestroyed) return
        panel.removeAllViews()
        with(panel) {
            heading(label("Files", "فایل‌ها"))
            caption(label("Open Sharing tools on both phones on the same Wi-Fi. Files up to 8 MB require approval. Calls interrupt transfers.",
                "این صفحه را روی هر دو گوشی در یک وای‌فای باز کنید. دریافت فایل تا ۸ مگابایت نیاز به تأیید دارد. تماس، انتقال را متوقف می‌کند."))
            val item = files.current
            val devices = peers()
            if (working) caption(label("Working…", "در حال پردازش…"))
            else if (item != null) {
                val peer = devices[item.peer] ?: label("Paired phone", "گوشی جفت‌شده")
                caption("$peer · ${item.name} · ${android.text.format.Formatter.formatShortFileSize(context, item.bytes.toLong())}")
                when {
                    files.received != null -> button(label("Save file", "ذخیرهٔ فایل")) { save.launch(item.name) }
                    item.accepted -> caption(label("Transferring…", "در حال انتقال…"))
                    item.upload == null -> button(label("Accept file", "پذیرش فایل")) { files.accept() }
                    else -> caption(label("Waiting for approval…", "منتظر تأیید…"))
                }
                button(label("Cancel", "لغو")) { files.cancel() }
            } else {
                if (files.result == false) caption(label("Transfer stopped. Check both phones and Wi-Fi.", "انتقال متوقف شد. هر دو گوشی و وای‌فای را بررسی کنید."))
                if (files.result == true) caption(label("Transfer complete", "انتقال کامل شد"))
                if (devices.isEmpty()) button(label("Check for paired phones", "بررسی اتصال گوشی‌ها")) {
                    if (peers().isEmpty()) note(label("Connect both phones and update both apps.", "هر دو گوشی را وصل و برنامه‌ها را به‌روز کنید."))
                    render()
                }
                devices.forEach { (id, name) ->
                    button(label("Send file to $name", "ارسال فایل به $name")) {
                        target = id
                        pick.launch(arrayOf("*/*"))
                    }
                }
            }
        }
        panel.heading(label("App notifications", "اعلان برنامه‌ها"))
        options(panel)
    }
}
