package th.ogay.tasora

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A release published on GitHub, reduced to what the updater needs. */
data class Release(
    val tag: String,
    val version: String,
    val notes: String,
    val url: String,
    val size: Long,
    val sha256: String?,
    val published: String
)

/** A failure with a sentence that can be shown to the person as it is. */
class UpdateError(val reason: String) : Exception(reason)

/** Looks for a newer release on GitHub, downloads its APK and hands it to the system installer. */
object Updates {
    private const val REPO = "BunnyBubui/Tasora"
    private const val LATEST = "https://api.github.com/repos/$REPO/releases/latest"
    private const val DOWNLOADS = "https://github.com/$REPO/releases/download/"

    /** Reads the answer of the "latest release" call. Returns null when it has no APK or is a draft. */
    fun parse(json: String): Release? {
        val o = try { JSONObject(json) } catch (_: Exception) { return null }
        val tag = o.optString("tag_name")
        if (tag.isBlank() || o.optBoolean("draft")) return null
        val assets = o.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val s = assets.optJSONObject(i) ?: continue
            val url = s.optString("browser_download_url")
            if (!s.optString("name").endsWith(".apk") || !url.startsWith(DOWNLOADS)) continue
            val sha = s.optString("digest").removePrefix("sha256:").lowercase().takeIf { it.length == 64 }
            return Release(tag, tag.removePrefix("v"), o.optString("body"), url, s.optLong("size"), sha, o.optString("published_at").take(10))
        }
        return null
    }

    private fun parts(v: String) = v.substringBefore('-').split('.').map { p -> p.filter { it.isDigit() }.toIntOrNull() ?: 0 }

    /** True when [latest] is a higher version than [current], comparing 0.16.1 style numbers part by part. */
    fun newer(latest: String, current: String): Boolean {
        val a = parts(latest)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Release notes as plain lines: no heading marks, emphasis marks or list dashes. */
    fun plain(notes: String, maxLines: Int = 12): String = notes.replace("\r", "").lines()
        .map { it.trim().trimStart('#', ' ').replace(Regex("[*`]+"), "").removePrefix("- ").trim() }
        .filter { it.isNotEmpty() }
        .take(maxLines)
        .joinToString("\n")

    fun installed(c: Context): String = try { c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }

    private fun open(url: String, accept: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000
        readTimeout = 20000
        setRequestProperty("Accept", accept)
        setRequestProperty("User-Agent", "Tasora")
    }

    /** Asks GitHub for the newest published release. Blocks, so call it off the main thread. */
    fun fetchLatest(): Release {
        val c = open(LATEST, "application/vnd.github+json")
        try {
            when (val code = c.responseCode) {
                200 -> {}
                404 -> throw UpdateError("ยังไม่มีรุ่นที่ปล่อยบน GitHub")
                403, 429 -> throw UpdateError("GitHub จำกัดจำนวนการเช็กชั่วคราว ลองใหม่ภายหลัง")
                else -> throw UpdateError("GitHub ตอบกลับผิดปกติ (รหัส $code)")
            }
            val text = c.inputStream.bufferedReader().use { it.readText().take(1_000_000) }
            return parse(text) ?: throw UpdateError("อ่านข้อมูลรุ่นล่าสุดไม่ได้")
        } catch (e: UpdateError) {
            throw e
        } catch (_: IOException) {
            throw UpdateError("เชื่อมต่ออินเทอร์เน็ตไม่ได้")
        } finally {
            c.disconnect()
        }
    }

    private fun dir(c: Context) = File(c.cacheDir, "updates")

    /** Removes downloaded APKs. Called when the app is already up to date. */
    fun clean(c: Context) { dir(c).listFiles()?.forEach { it.delete() } }

    @Suppress("DEPRECATION")
    private fun versionCode(i: android.content.pm.PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) i.longVersionCode else i.versionCode.toLong()

    /**
     * Downloads the APK and checks it before returning: size, SHA-256 when GitHub gives one, and that it is this app
     * with a higher version code. Android still checks the signature when it installs.
     */
    fun download(c: Context, r: Release, progress: (Int) -> Unit): File {
        val d = dir(c).apply { mkdirs() }
        clean(c)
        val part = File(d, "Tasora-${r.version}.part")
        val done = File(d, "Tasora-${r.version}.apk")
        val con = open(r.url, "application/octet-stream")
        try {
            if (con.responseCode != 200) throw UpdateError("ดาวน์โหลดไม่ได้ (รหัส ${con.responseCode})")
            val total = con.contentLengthLong.takeIf { it > 0 } ?: r.size
            val md = MessageDigest.getInstance("SHA-256")
            var got = 0L
            var last = -1
            con.inputStream.use { input ->
                FileOutputStream(part).use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        md.update(buf, 0, n)
                        got += n
                        if (total > 0) {
                            val p = (got * 100 / total).toInt().coerceIn(0, 100)
                            if (p != last) { last = p; progress(p) }
                        }
                    }
                }
            }
            if (r.size > 0 && got != r.size) throw UpdateError("ไฟล์ที่ได้มาไม่ครบ ลองดาวน์โหลดใหม่")
            val hex = md.digest().joinToString("") { "%02x".format(it) }
            if (r.sha256 != null && hex != r.sha256) throw UpdateError("ไฟล์ไม่ตรงกับที่ GitHub ประกาศไว้ จึงไม่ติดตั้ง")
            @Suppress("DEPRECATION")
            val info = c.packageManager.getPackageArchiveInfo(part.path, 0)
            if (info == null || info.packageName != c.packageName) throw UpdateError("ไฟล์นี้ไม่ใช่แอป Tasora")
            val mine = c.packageManager.getPackageInfo(c.packageName, 0)
            if (versionCode(info) <= versionCode(mine)) throw UpdateError("ไฟล์นี้ไม่ใหม่กว่ารุ่นที่ติดตั้งอยู่")
            if (!part.renameTo(done)) throw UpdateError("เก็บไฟล์ไม่ได้")
            return done
        } catch (e: UpdateError) {
            part.delete()
            throw e
        } catch (_: IOException) {
            part.delete()
            throw UpdateError("การดาวน์โหลดขาดช่วง ลองใหม่อีกครั้ง")
        } finally {
            con.disconnect()
        }
    }

    /** Opens the system installer. Returns false when the person must first allow installs from Tasora. */
    fun install(a: Activity, f: File): Boolean {
        if (!a.packageManager.canRequestPackageInstalls()) {
            a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName)))
            return false
        }
        val uri = FileProvider.getUriForFile(a, a.packageName + ".files", f)
        a.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
        return true
    }
}
