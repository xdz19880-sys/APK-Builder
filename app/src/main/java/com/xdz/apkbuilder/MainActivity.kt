package com.xdz.apkbuilder

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONObject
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
    private lateinit var rootLayout: LinearLayout
    private var verifyButton: Button? = null
    private lateinit var clientId: EditText
    private lateinit var repoName: EditText
    private var zipUri: Uri? = null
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
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 42, 36, 24)
        }
        fun label(s: String) { root.addView(TextView(this).apply { text=s; textSize=16f; setPadding(0,18,0,8) }) }
        fun field(hintText: String): EditText {
            return EditText(this).also { it.hint=hintText; root.addView(it, ViewGroup.LayoutParams(-1,-2)) }
        }
        rootLayout = root
        label("APK Builder")
        label("1) أدخل Client ID لتطبيق OAuth الذي فعّلت فيه Device Flow")
        clientId = field("GitHub OAuth Client ID")
        label("2) اسم المستودع العام الذي سيُنشأ")
        repoName = field("مثال: android-project-build")
        button(root, "تسجيل الدخول إلى GitHub") { startDeviceLogin() }
        button(root, "اختيار ملف المشروع ZIP") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type="application/zip"; addCategory(Intent.CATEGORY_OPENABLE)
            }, 11)
        }
        button(root, "رفع المشروع وبدء بناء Debug + Release") { uploadAndBuild() }
        status = TextView(this).apply { text="الحالة: جاهز"; textSize=14f; setPadding(0,24,0,0) }
        root.addView(status)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun button(root: LinearLayout, text: String, action: () -> Unit) {
        root.addView(Button(this).apply { this.text=text; setOnClickListener { action() } })
    }
    private fun say(s: String) { main.post { status.text=s } }
    private fun token(): String? = prefs.getString("github_token", null)

    private fun request(method: String, path: String, body: JSONObject? = null, auth: Boolean = true): JSONObject {
        val c = (URL("https://api.github.com$path").openConnection() as HttpURLConnection)
        c.requestMethod=method; c.connectTimeout=20000; c.readTimeout=30000
        c.setRequestProperty("Accept","application/vnd.github+json")
        c.setRequestProperty("X-GitHub-Api-Version","2022-11-28")
        if (auth) c.setRequestProperty("Authorization","Bearer ${token() ?: error("سجّل الدخول أولاً")}")
        if (body != null) {
            c.doOutput=true; c.setRequestProperty("Content-Type","application/json; charset=utf-8")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val code=c.responseCode
        val stream=if(code in 200..299) c.inputStream else c.errorStream
        val raw=stream?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        if(code !in 200..299) error("GitHub API $code: $raw")
        return if(raw.isBlank()) JSONObject() else JSONObject(raw)
    }

    private fun startDeviceLogin() {
        val id=clientId.text.toString().trim()
        if(id.isBlank()) { say("أدخل OAuth Client ID أولاً"); return }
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
                verifyUrl=j.optString("verification_uri","https://github.com/login/device")
                say("افتح $verifyUrl وأدخل الرمز: $userCode ثم اضغط «تحقق من تسجيل الدخول».")
                main.post {
                    if (verifyButton == null) {
                        verifyButton = Button(this).apply {
                            text="تحقق من تسجيل الدخول"
                            setOnClickListener { pollDeviceToken() }
                        }
                        rootLayout.addView(verifyButton)
                    }
                }
            } catch(e: Exception) { say("تعذر بدء الدخول: ${e.message}") }
        }
    }

    private fun pollDeviceToken() {
        val id=clientId.text.toString().trim(); val dc=deviceCode ?: run { say("ابدأ تسجيل الدخول أولاً"); return }
        io.execute {
            try {
                val c=URL("https://github.com/login/oauth/access_token").openConnection() as HttpURLConnection
                c.requestMethod="POST"; c.doOutput=true
                c.setRequestProperty("Accept","application/json")
                c.setRequestProperty("Content-Type","application/x-www-form-urlencoded")
                c.connectTimeout=20000; c.readTimeout=30000
                c.outputStream.use { it.write("client_id=${java.net.URLEncoder.encode(id, "UTF-8")}&device_code=${java.net.URLEncoder.encode(dc, "UTF-8")}&grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Adevice_code".toByteArray()) }
                val code=c.responseCode
                val stream=if(code in 200..299) c.inputStream else c.errorStream
                val raw=stream?.bufferedReader()?.use { it.readText() } ?: ""
                c.disconnect()
                if(code !in 200..299) error("GitHub HTTP $code: $raw")
                val j=JSONObject(raw)
                val t=j.optString("access_token")
                if(t.isNotBlank()) { prefs.edit().putString("github_token",t).apply(); say("تم تسجيل الدخول بنجاح. يمكنك اختيار ZIP.") }
                else say("لم يكتمل التفويض بعد: ${j.optString("error_description",j.optString("error"))}")
            } catch(e: Exception) { say("خطأ تسجيل الدخول: ${e.message}") }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==11 && resultCode==Activity.RESULT_OK) {
            zipUri=data?.data
            say(if(zipUri!=null) "تم اختيار ZIP. جاهز للرفع." else "لم يتم اختيار ملف.")
        }
    }

    private fun uploadAndBuild() {
        if(token()==null) { say("سجّل الدخول إلى GitHub أولاً"); return }
        val uri=zipUri ?: run { say("اختر ملف ZIP أولاً"); return }
        val name=repoName.text.toString().trim().ifBlank { "android-build-${System.currentTimeMillis()}" }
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
      - uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: '8.9'
      - name: Build Debug and Release
        shell: bash
        run: |
          if [ -f ./gradlew ]; then chmod +x ./gradlew; ./gradlew assembleDebug assembleRelease
          elif [ -f ./gradlew.bat ]; then gradle assembleDebug assembleRelease
          else gradle assembleDebug assembleRelease
          fi
      - uses: actions/upload-artifact@v4
        if: always()
        with:
          name: android-apks
          path: '**/build/outputs/apk/**/*.apk'
          if-no-files-found: warn
          retention-days: 30
""".trimIndent().toByteArray(Charsets.UTF_8)
                if(files.isEmpty()) error("ملف ZIP فارغ أو غير صالح")
                say("إنشاء المستودع العام…")
                val repo=request("POST","/user/repos",JSONObject().put("name",name).put("private",false).put("auto_init",false))
                val full=repo.getString("full_name")
                val blobs=org.json.JSONArray()
                files.forEach { (path,bytes) ->
                    say("رفع الملف ${blobs.length()+1}/${files.size}: $path")
                    val b=request("POST","/repos/$full/git/blobs",JSONObject()
                        .put("content",Base64.getEncoder().encodeToString(bytes)).put("encoding","base64"))
                    blobs.put(JSONObject().put("path",path).put("mode","100644").put("type","blob").put("sha",b.getString("sha")))
                }
                val tree=request("POST","/repos/$full/git/trees",JSONObject().put("tree",blobs))
                val commit=request("POST","/repos/$full/git/commits",JSONObject()
                    .put("message","Upload Android project").put("tree",tree.getString("sha")).put("parents",org.json.JSONArray()))
                request("POST","/repos/$full/git/refs",JSONObject().put("ref","refs/heads/main").put("sha",commit.getString("sha")))
                say("تم الرفع. GitHub Actions سيبدأ البناء تلقائياً. افتح المستودع لمتابعة النتائج: https://github.com/$full/actions")
            } catch(e: Exception) { say("فشل البناء/الرفع: ${e.message}") }
        }
    }
}
