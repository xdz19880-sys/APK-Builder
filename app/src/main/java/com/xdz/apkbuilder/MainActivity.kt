package com.xdz.apkbuilder

import android.app.Activity
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONObject
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

class MainActivity : AppCompatActivity() {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private lateinit var codeView: TextView
    private lateinit var rootLayout: LinearLayout
    private lateinit var selectedFileView: TextView
    private lateinit var accountView: TextView
    private lateinit var lastBuildView: TextView
    private lateinit var progressBar: ProgressBar
    private var verifyButton: Button? = null
    private val githubClientId = "Ov23liFxGfzKSULoBsYa"
    private lateinit var repoName: EditText
    private var zipUri: Uri? = null
    private var uploadInProgress = false
    private var deviceCode: String? = null
    private var userCode: String? = null
    private var verifyUrl: String? = null
    private val prefs by lazy {
        val key = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(this, "secure_auth", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(9, 15, 31)
        window.navigationBarColor = Color.rgb(9, 15, 31)
        val d = resources.displayMetrics.density
        val pad = (20 * d).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.rgb(9, 15, 31))
        }
        rootLayout = root
        zipUri = prefs.getString("selected_zip_uri", null)?.let { Uri.parse(it) }

        fun card(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(Color.rgb(20, 31, 55))
                cornerRadius = 22f * d
                setStroke((1 * d).toInt(), Color.rgb(42, 58, 88))
            }
            root.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (14 * d).toInt() })
        }
        fun text(parent: LinearLayout, value: String, size: Float, color: Int, bold: Boolean = false): TextView =
            TextView(this).apply {
                this.text = value
                textSize = size
                setTextColor(color)
                if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(0, 3, 0, 8)
                parent.addView(this, ViewGroup.LayoutParams(-1, -2))
            }

        val hero = card()
        hero.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.rgb(22, 75, 130), Color.rgb(22, 39, 75), Color.rgb(20, 31, 55))).apply {
            cornerRadius = 25f * d
        }
        text(hero, "APK BUILDER  •  PRO", 12f, Color.rgb(125, 211, 252), true)
        text(hero, "حوّل مشروعك إلى تطبيق Android", 23f, Color.WHITE, true)
        text(hero, "ارفع مشروع ZIP وابنِ نسختَي Debug وRelease عبر GitHub Actions مجاناً.", 14f, Color.rgb(215, 228, 246))
        accountView = text(hero, if (token() == null) "● حساب GitHub غير متصل" else "● حساب GitHub متصل",
            13f, if (token() == null) Color.rgb(251, 191, 36) else Color.rgb(74, 222, 128), true)
        if (token() == null) {
            button(hero, "ربط حساب GitHub") { startDeviceLogin() }
        } else {
            button(hero, "فصل حساب GitHub") {
                androidx.appcompat.app.AlertDialog.Builder(this).setTitle("فصل الحساب")
                    .setMessage("سيتم حذف رمز الدخول المحفوظ من هذا الجهاز فقط.")
                    .setNegativeButton("إلغاء", null)
                    .setPositiveButton("فصل") { _, _ ->
                        prefs.edit().remove("github_token").apply()
                        accountView.text = "● حساب GitHub غير متصل"
                        accountView.setTextColor(Color.rgb(251, 191, 36))
                        say("تم فصل حساب GitHub.")
                    }.show()
            }
        }

        val project = card()
        text(project, "01  /  المشروع", 17f, Color.WHITE, true)
        text(project, "اختر ملف ZIP يحتوي على مشروع Android أو Gradle.", 13f, Color.rgb(165, 183, 211))
        selectedFileView = text(project,
            prefs.getString("selected_zip_name", null)?.let { "الملف المحدد: $it" } ?: "لم يتم اختيار ملف بعد",
            13f, Color.rgb(125, 211, 252), true)
        button(project, "اختيار ملف المشروع ZIP") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "application/zip"
                addCategory(Intent.CATEGORY_OPENABLE)
            }, 11)
        }
        text(project, "اسم المستودع على GitHub (اختياري)", 12f, Color.rgb(165, 183, 211))
        repoName = EditText(this).apply {
            hint = "مثال: my-android-project"
            setSingleLine(true)
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(120, 140, 170))
            setPadding(14, 8, 14, 8)
            background = GradientDrawable().apply {
                setColor(Color.rgb(12, 22, 42))
                cornerRadius = 12f * d
                setStroke((1 * d).toInt(), Color.rgb(55, 76, 110))
            }
            project.addView(this, LinearLayout.LayoutParams(-1, (52 * d).toInt()))
        }
        button(project, "رفع المشروع وبدء البناء  ↗") { uploadAndBuild() }

        val activity = card()
        text(activity, "02  /  حالة العملية", 17f, Color.WHITE, true)
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
        }
        activity.addView(progressBar, LinearLayout.LayoutParams(-1, (5 * d).toInt()))
        status = text(activity, "الحالة: جاهز — اختر مشروع ZIP للبدء.", 14f, Color.rgb(220, 232, 248))
        status.setOnLongClickListener {
            val cb = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("APK Builder status", status.text))
            Toast.makeText(this, "تم نسخ الحالة", Toast.LENGTH_SHORT).show()
            true
        }
        codeView = TextView(this).apply {
            text = "رمز التحقق من GitHub سيظهر هنا عند بدء الربط"
            textSize = 16f
            setTextColor(Color.rgb(125, 211, 252))
            setPadding(14, 14, 14, 14)
            background = GradientDrawable().apply { setColor(Color.rgb(12, 22, 42)); cornerRadius = 14f * d }
            setOnLongClickListener {
                val code = userCode
                if (!code.isNullOrBlank()) {
                    val cb = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("GitHub verification code", code))
                    Toast.makeText(this@MainActivity, "تم نسخ رمز التحقق", Toast.LENGTH_SHORT).show()
                } else Toast.makeText(this@MainActivity, "لا يوجد رمز لنسخه حالياً", Toast.LENGTH_SHORT).show()
                true
            }
        }
        activity.addView(codeView, LinearLayout.LayoutParams(-1, -2))

        val tools = card()
        text(tools, "03  /  أدوات سريعة", 17f, Color.WHITE, true)
        lastBuildView = text(tools,
            prefs.getString("last_repo_full", null)?.let { "آخر مستودع: $it" } ?: "لا توجد عملية بناء سابقة",
            12f, Color.rgb(165, 183, 211))
        button(tools, "فتح آخر عملية بناء") {
            val url = prefs.getString("last_actions_url", null)
            if (!url.isNullOrBlank()) startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            else Toast.makeText(this, "لا يوجد رابط بناء محفوظ بعد", Toast.LENGTH_SHORT).show()
        }
        button(tools, "سجل المشاريع وعمليات البناء") { showBuildHistory() }
        text(root, "تُحفظ بيانات الربط على جهازك، بينما تتم عملية البناء على GitHub Actions.", 11f, Color.rgb(119, 139, 169))
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(root) })
    }

    private fun button(parent: LinearLayout, text: String, action: () -> Unit) {
        val d = resources.displayMetrics.density
        parent.addView(Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            minHeight = (48 * d).toInt()
            background = GradientDrawable().apply { setColor(Color.rgb(37, 99, 235)); cornerRadius = 14f * d }
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(-1, (50 * d).toInt()).apply {
            topMargin = (7 * d).toInt()
            bottomMargin = (5 * d).toInt()
        })
    }

    private fun say(s: String) {
        main.post {
            status.text = s
            if (::progressBar.isInitialized) {
                progressBar.visibility = if (uploadInProgress || s.contains("إعادة المحاولة")) View.VISIBLE else View.GONE
            }
        }
    }
    private fun token(): String? = prefs.getString("github_token", null)

    private fun request(method: String, path: String, body: JSONObject? = null, auth: Boolean = true): JSONObject {
        var lastError: Exception? = null
        val maxAttempts = 4
        for (attempt in 1..maxAttempts) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL("https://api.github.com$path").openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    connectTimeout = 45000
                    readTimeout = 60000
                    useCaches = false
                    setRequestProperty("Connection", "close")
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                    setRequestProperty("User-Agent", "APK-Builder-Android")
                    if (auth) setRequestProperty("Authorization", "Bearer ${token() ?: error("سجّل الدخول أولاً")}")
                    if (body != null) {
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    }
                }
                if (body != null) {
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val raw = stream?.bufferedReader()?.use { it.readText() } ?: ""
                if (code in 200..299) {
                    return if (raw.isBlank()) JSONObject() else JSONObject(raw)
                }
                val retryableHttp = code == 408 || code == 429 || code in 500..599
                if (retryableHttp && attempt < maxAttempts) {
                    val retryAfter = connection.getHeaderField("Retry-After")?.toLongOrNull()
                    val delay = ((retryAfter ?: (2L shl (attempt - 1))).coerceIn(2L, 20L)) * 1000L
                    say("GitHub مشغول أو الاتصال متقطع (HTTP $code). إعادة المحاولة $attempt/$maxAttempts…")
                    Thread.sleep(delay)
                    lastError = java.io.IOException("GitHub HTTP $code: $raw")
                    continue
                }
                throw IllegalStateException("GitHub API $code: $raw")
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IllegalStateException("تم إيقاف الاتصال أثناء المحاولة", e)
            } catch (e: Exception) {
                lastError = e
                val transient = e is java.io.IOException ||
                    (e.cause is java.io.IOException)
                if (!transient || attempt == maxAttempts) {
                    if (transient) {
                        throw IllegalStateException(
                            "تعذر الوصول إلى api.github.com بعد $maxAttempts محاولات. تحقق من الإنترنت أو جرّب شبكة أخرى. التفاصيل: ${e.message}",
                            e
                        )
                    }
                    throw e
                }
                val delay = (2L shl (attempt - 1)).coerceAtMost(15L) * 1000L
                say("انقطع الاتصال بـ GitHub. إعادة المحاولة $attempt/$maxAttempts بعد ${delay / 1000} ثوانٍ…")
                try {
                    Thread.sleep(delay)
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IllegalStateException("تم إيقاف إعادة الاتصال", interrupted)
                }
            } finally {
                connection?.disconnect()
            }
        }
        throw IllegalStateException("فشل الاتصال بـ GitHub: ${lastError?.message ?: "خطأ غير معروف"}", lastError)
    }

    private fun startDeviceLogin() {
        val id=githubClientId
        io.execute {
            try {
                val c=URL("https://github.com/login/device/code").openConnection() as HttpURLConnection
                c.requestMethod="POST"; c.connectTimeout=20000; c.readTimeout=30000; c.doOutput=true
                c.setRequestProperty("Accept","application/json")
                c.setRequestProperty("Content-Type","application/x-www-form-urlencoded")
                c.outputStream.use { it.write("client_id=${java.net.URLEncoder.encode(id, "UTF-8")}&scope=repo%20workflow".toByteArray()) }
                val code=c.responseCode
                val stream=if(code in 200..299) c.inputStream else c.errorStream
                val raw=stream?.bufferedReader()?.use { it.readText() } ?: ""
                c.disconnect()
                if(code !in 200..299) error("GitHub HTTP $code: $raw")
                val j=JSONObject(raw)
                deviceCode=j.getString("device_code"); userCode=j.getString("user_code")
                verifyUrl=j.optString("verification_uri_complete").ifBlank { j.optString("verification_uri","https://github.com/login/device") }
                say("تم إنشاء رمز التحقق. اضغط مطولاً على الرمز لنسخه، ثم أدخله في صفحة GitHub واضغط Authorize.")
                main.post {
                    codeView.text = "رمز التحقق: " + userCode + "\nاضغط مطولاً هنا لنسخه"
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(verifyUrl)))
                }
                pollDeviceTokenAutomatically(id, deviceCode!!, j.optInt("interval",5), j.optInt("expires_in",900))
            } catch(e: Exception) {
                val detail = e.message ?: "خطأ غير معروف"
                say("تعذر بدء الدخول: $detail")
                main.post {
                    val friendly = when {
                        detail.contains("incorrect_client_credentials", true) ||
                            detail.contains("client_id", true) ||
                            detail.contains("bad_verification_code", true) ->
                            "تعذّر بدء التفويض لأن Client ID غير صحيح أو أن Device Flow غير مفعّل في إعدادات تطبيق OAuth على GitHub. افتح إعدادات OAuth App وتأكد من تفعيل Enable Device Flow."
                        detail.contains("UnknownHost", true) || detail.contains("Unable to resolve", true) ->
                            "لا يوجد اتصال بالإنترنت أو تعذّر الوصول إلى GitHub. تحقق من الإنترنت ثم حاول مجدداً."
                        detail.contains("GitHub HTTP 404", true) || detail.contains("HTTP 404", true) ->
                            "GitHub أعاد HTTP 404 عند طلب بدء Device Flow. غالباً أن Client ID المضمّن لا يعود إلى OAuth App موجودة/صحيحة، أو أن Device Flow غير مفعّل لها. افتح GitHub > Settings > Developer settings > OAuth Apps، وافتح التطبيق الصحيح، وفعّل Enable Device Flow. ثم يجب تحديث Client ID داخل APK Builder وإعادة بناء التطبيق. لا علاقة لهذا الخطأ بكلمة مرور حسابك.\\n\\nتفاصيل استجابة GitHub: $detail"
                        detail.contains("timeout", true) ->
                            "انتهت مهلة الاتصال بـ GitHub. حاول مجدداً مع اتصال إنترنت مستقر."
                        else -> "لم يتمكن التطبيق من بدء تسجيل الدخول إلى GitHub.\n\nالتفاصيل: $detail"
                    }
                    androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle("تعذّر تسجيل الدخول")
                        .setMessage(friendly)
                        .setPositiveButton("حسناً", null)
                        .show()
                }
            }
        }
    }

    private fun pollDeviceTokenAutomatically(id: String, dc: String, initialInterval: Int, expiresIn: Int) {
        var interval = initialInterval.coerceAtLeast(5)
        val deadline = System.currentTimeMillis() + expiresIn.coerceAtLeast(60) * 1000L
        var transientErrors = 0
        say("افتح صفحة GitHub وأدخل الرمز ثم اضغط Authorize. التطبيق ينتظر الموافقة تلقائياً…")
        while (System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(interval * 1000L)
                val c = URL("https://github.com/login/oauth/access_token").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Accept", "application/json")
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                c.connectTimeout = 20000
                c.readTimeout = 30000
                val form = "client_id=" + java.net.URLEncoder.encode(id, "UTF-8") +
                    "&device_code=" + java.net.URLEncoder.encode(dc, "UTF-8") +
                    "&grant_type=" + java.net.URLEncoder.encode("urn:ietf:params:oauth:grant-type:device_code", "UTF-8")
                c.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
                val httpCode = c.responseCode
                val stream = if (httpCode in 200..299) c.inputStream else c.errorStream
                val raw = stream?.bufferedReader()?.use { it.readText() } ?: ""
                c.disconnect()
                if (raw.isBlank()) throw IllegalStateException("رد GitHub فارغ (HTTP $httpCode)")
                val j = JSONObject(raw)
                val accessToken = j.optString("access_token")
                if (accessToken.isNotBlank()) {
                    prefs.edit().putString("github_token", accessToken).apply()
                    say("✓ تم تأكيد الموافقة وربط GitHub بنجاح. يمكنك الآن اختيار ملف ZIP.")
                    main.post {
                        codeView.text = "✓ GitHub متصل بنجاح"
                    accountView.text = "● حساب GitHub متصل"
                    accountView.setTextColor(Color.rgb(74, 222, 128))
                        Toast.makeText(this, "تم ربط حساب GitHub بنجاح", Toast.LENGTH_LONG).show()
                    }
                    return
                }
                when (j.optString("error")) {
                    "authorization_pending" -> {
                        transientErrors = 0
                        say("تم إدخال الرمز؟ اضغط Authorize في GitHub. التطبيق ينتظر الموافقة تلقائياً…")
                    }
                    "slow_down" -> {
                        interval += 5
                        say("GitHub طلب إبطاء التحقق. ما زلنا ننتظر الموافقة…")
                    }
                    "expired_token" -> {
                        say("انتهت صلاحية رمز الربط. اضغط ربط GitHub وابدأ من جديد.")
                        return
                    }
                    "access_denied" -> {
                        say("لم تتم الموافقة على التطبيق في GitHub.")
                        return
                    }
                    "incorrect_client_credentials", "incorrect_client_id" -> {
                        say("رفض GitHub بيانات التطبيق. تحقق من Client ID وإعداد Device Flow.")
                        return
                    }
                    else -> {
                        transientErrors++
                        say("لم يؤكد GitHub الموافقة بعد (HTTP $httpCode). إعادة المحاولة…")
                    }
                }
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            } catch (e: Exception) {
                transientErrors++
                say("تعذر الاتصال مؤقتاً بـ GitHub. إعادة التحقق تلقائياً…")
                if (transientErrors >= 8) {
                    say("تعذر التحقق بعد عدة محاولات. تحقق من الإنترنت ثم أعد ربط GitHub.")
                    return
                }
                try { Thread.sleep((interval * 1000L).coerceAtMost(15000L)) } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
            }
        }
        say("انتهت صلاحية طلب الربط. اضغط ربط GitHub للمحاولة مجدداً.")
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==11 && resultCode==Activity.RESULT_OK) {
            zipUri=data?.data
            val uri = zipUri
            if (uri != null) {
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
                val info = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val n = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME).let { if (it >= 0) cursor.getString(it) else "project.zip" }
                        val size = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE).let { if (it >= 0 && !cursor.isNull(it)) cursor.getLong(it) else -1L }
                        n to size
                    } else "project.zip" to -1L
                } ?: ("project.zip" to -1L)
                prefs.edit().putString("selected_zip_uri", uri.toString()).putString("selected_zip_name", info.first).apply()
                val sizeText = if (info.second >= 0) String.format(java.util.Locale.US, "%.1f MB", info.second / 1048576.0) else "الحجم غير معروف"
                selectedFileView.text = "الملف المحدد: ${info.first}  •  $sizeText"
                say("تم اختيار ${info.first} ($sizeText). سيبدأ الفحص والرفع تلقائياً.")
                uploadAndBuild()
            } else {
                say("لم يتم اختيار ملف.")
            }
        }
    }

    private fun showBuildHistory() {
        val history = try { JSONArray(prefs.getString("build_history", "[]")) } catch (_: Exception) { JSONArray() }
        if (history.length() == 0) {
            Toast.makeText(this, "لا توجد عمليات بناء محفوظة بعد", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = Array(history.length()) { i ->
            val item = history.getJSONObject(i)
            val whenText = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(item.optLong("time")))
            "${item.optString("name")}  •  $whenText"
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("سجل المشاريع")
            .setItems(labels) { _, which ->
                val url = history.getJSONObject(which).optString("url")
                if (url.isNotBlank()) startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
            .setPositiveButton("إغلاق", null)
            .show()
    }

    private fun saveBuildHistory(name: String, fullName: String, actionsUrl: String) {
        val old = try { JSONArray(prefs.getString("build_history", "[]")) } catch (_: Exception) { JSONArray() }
        val next = JSONArray().put(JSONObject()
            .put("name", name)
            .put("full_name", fullName)
            .put("url", actionsUrl)
            .put("time", System.currentTimeMillis()))
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optString("full_name") != fullName && next.length() < 10) next.put(item)
        }
        prefs.edit().putString("build_history", next.toString()).apply()
    }

    private fun uploadAndBuild() {
        if(token()==null) { say("سجّل الدخول إلى GitHub أولاً"); return }
        val uri=zipUri ?: run { say("اختر ملف ZIP أولاً"); return }
        if (uploadInProgress) { say("هناك عملية رفع وبناء جارية بالفعل."); return }
        uploadInProgress = true
        val typedName = repoName.text.toString().trim()
        val name = typedName.replace(Regex("[^A-Za-z0-9._-]"), "-").trim('.', '-')
            .take(90).ifBlank { "android-build-${System.currentTimeMillis()}" }
        io.execute {
            try {
                say("جاري قراءة ZIP وفحص الملفات…")
                val files=linkedMapOf<String,ByteArray>()
                var totalBytes=0L
                contentResolver.openInputStream(uri).use { input ->
                    ZipInputStream(input).use { zip ->
                        while(true) {
                            val e=zip.nextEntry ?: break
                            val p=e.name.replace('\\','/')
                            val parts=p.split("/")
                            val ignored=parts.any { it in setOf(".git", ".gradle", ".idea", ".kotlin", "build", "node_modules") } ||
                                p==".DS_Store" || p.endsWith("/.DS_Store")
                            if(!e.isDirectory && !p.startsWith("/") && parts.none { it==".." } && !ignored) {
                                val out=ByteArrayOutputStream(); zip.copyTo(out)
                                if(out.size()>90*1024*1024) error("الملف أكبر من 90MB: $p")
                                totalBytes += out.size()
                                if(totalBytes>180L*1024*1024) error("الحجم الإجمالي يتجاوز 180MB. احذف ملفات build والكاش ثم أعد ضغط المشروع.")
                                files[p]=out.toByteArray()
                                if(files.size>2000) error("عدد الملفات يتجاوز الحد الجديد (2000). احذف الملفات غير الضرورية.")
                            }
                            zip.closeEntry()
                        }
                    }
                }
                files[".github/workflows/android-build.yml"] = """
name: Build uploaded Android project
on:
  push:
    branches: [ main ]
  workflow_dispatch:
permissions:
  contents: read
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '17'
      - uses: android-actions/setup-android@v3
        with:
          packages: platform-tools
      - uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: '8.9'
      - name: Locate Android Gradle project
        id: project
        shell: bash
        run: |
          set -euo pipefail
          ROOT_FILE="$(find . -type f \( -name settings.gradle -o -name settings.gradle.kts -o -name build.gradle -o -name build.gradle.kts \) -not -path '*/.gradle/*' -not -path '*/build/*' | awk -F/ '{ print NF "\t" $0 }' | sort -n | head -n1 | cut -f2-)"
          if [ -z "${'$'}ROOT_FILE" ]; then
            echo "::error::No Gradle settings/build file found in uploaded ZIP."
            echo "Top-level files:"; find . -maxdepth 3 -type f | head -100
            exit 1
          fi
          ROOT_DIR="$(dirname "${'$'}ROOT_FILE")"
          [ "${'$'}ROOT_DIR" = "." ] || cd "${'$'}ROOT_DIR"
          echo "Gradle project root: ${'$'}PWD"
          echo "root=${'$'}PWD" >> "${'$'}GITHUB_OUTPUT"
          if [ -f ./gradlew ]; then chmod +x ./gradlew; fi
      - name: Build Debug and Release
        shell: bash
        run: |
          set -euo pipefail
          cd "${'$'}{{ steps.project.outputs.root }}"
          if [ -f ./gradlew ]; then
            ./gradlew --no-daemon --stacktrace assembleDebug assembleRelease
          else
            gradle --no-daemon --stacktrace assembleDebug assembleRelease
          fi
      - name: Upload APKs
        uses: actions/upload-artifact@v4
        if: always()
        with:
          name: android-apks
          path: '**/build/outputs/apk/**/*.apk'
          if-no-files-found: warn
          retention-days: 30
""".trimIndent().toByteArray(Charsets.UTF_8)
                if(files.isEmpty()) error("ملف ZIP فارغ أو غير صالح")
                say("إنشاء المستودع العام…")
                // Initialize the repository first. Git data endpoints reject writes to an empty repository.
                val repo=try {
                    request("POST","/user/repos",JSONObject()
                        .put("name",name).put("private",false).put("auto_init",true).put("default_branch","main"))
                } catch (createError: Exception) {
                    // A previous failed upload may have already created this repository.
                    val owner=request("GET","/user").getString("login")
                    request("GET","/repos/$owner/$name")
                }
                val full=repo.getString("full_name")
                // Recover repositories left empty by an earlier failed upload.
                try {
                    request("GET","/repos/$full/git/ref/heads/main")
                } catch (_: Exception) {
                    request("PUT","/repos/$full/contents/README.md",JSONObject()
                        .put("message","Initialize repository for APK Builder")
                        .put("content",Base64.getEncoder().encodeToString("APK Builder project upload\\n".toByteArray(Charsets.UTF_8))))
                }
                val branchRef=request("GET","/repos/$full/git/ref/heads/main")
                val parentSha=branchRef.getJSONObject("object").getString("sha")
                val parentCommit=request("GET","/repos/$full/git/commits/$parentSha")
                val baseTreeSha=parentCommit.getJSONObject("tree").getString("sha")
                val blobs=org.json.JSONArray()
                files.forEach { (path,bytes) ->
                    say("رفع الملف ${blobs.length()+1}/${files.size}: $path")
                    val b=request("POST","/repos/$full/git/blobs",JSONObject()
                        .put("content",Base64.getEncoder().encodeToString(bytes)).put("encoding","base64"))
                    blobs.put(JSONObject().put("path",path).put("mode","100644").put("type","blob").put("sha",b.getString("sha")))
                }
                val tree=request("POST","/repos/$full/git/trees",JSONObject()
                    .put("base_tree",baseTreeSha).put("tree",blobs))
                val parents=org.json.JSONArray().put(parentSha)
                val commit=request("POST","/repos/$full/git/commits",JSONObject()
                    .put("message","Upload Android project").put("tree",tree.getString("sha")).put("parents",parents))
                request("PATCH","/repos/$full/git/refs/heads/main",JSONObject()
                    .put("sha",commit.getString("sha")).put("force",false))
                val actionsUrl = "https://github.com/$full/actions"
                prefs.edit().putString("last_repo_full", full).putString("last_actions_url", actionsUrl).apply()
                main.post { if (::lastBuildView.isInitialized) lastBuildView.text = "آخر مستودع: $full" }
                saveBuildHistory(name, full, actionsUrl)
                say("✓ تم رفع ${files.size} ملفاً (${String.format(java.util.Locale.US, "%.1f", totalBytes / 1048576.0)} MB). بدأ GitHub Actions البناء تلقائياً. افتح سجل البناء من الزر المخصص.")
            } catch(e: Exception) {
                say("فشل البناء/الرفع: ${e.message}")
            } finally {
                uploadInProgress = false
            }
        }
    }
}
