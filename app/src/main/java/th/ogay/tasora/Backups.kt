package th.ogay.tasora

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant

/** A reason a backup step failed, already worded for the person. */
class BackupError(val reason: String) : Exception(reason)

class DriveProfile(val name: String, val email: String, val photo: String?)

class DriveFile(val id: String, val modified: Long, val size: Long)

/** What a backup file holds, for the summary line and for checking it before it replaces anything. */
class BackupMeta(val tasks: Int, val bytes: Int)

object Backups {
    const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
    const val FILE_NAME = "Tasora-backup.json"
    const val AUTO_EVERY_MS = 20L * 3600_000L
    const val MAX_BYTES = 5 * 1024 * 1024

    /** The automatic backup runs when it is switched on, a day has passed, and the phone is on an unmetered network. */
    fun due(now: Long, last: Long, enabled: Boolean, unmetered: Boolean): Boolean =
        enabled && unmetered && now - last >= AUTO_EVERY_MS

    fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** Reads a backup file and refuses anything that is not one, so a bad file can never replace the person's data. */
    fun check(json: String): BackupMeta {
        if (json.length > MAX_BYTES) throw BackupError("ไฟล์สำรองใหญ่เกินไป")
        val doc = try { JSONObject(json) } catch (_: Exception) { throw BackupError("ไฟล์สำรองใช้ไม่ได้") }
        val tasks = doc.optJSONArray("tasks") ?: throw BackupError("ไฟล์สำรองใช้ไม่ได้")
        return BackupMeta(tasks.length(), json.toByteArray(Charsets.UTF_8).size)
    }

    /** A multipart/related body with the file's details first and its content second, as Drive's upload endpoint wants. */
    fun multipart(boundary: String, metadata: String, content: String): ByteArray {
        val s = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadata\r\n" +
            "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$content\r\n--$boundary--"
        return s.toByteArray(Charsets.UTF_8)
    }

    /** The newest file in a Drive file list, or null when the list is empty. */
    fun parseFile(body: String): DriveFile? {
        val files = try { JSONObject(body).optJSONArray("files") } catch (_: Exception) { null } ?: return null
        val f = files.optJSONObject(0) ?: return null
        val id = f.optString("id").takeIf { it.isNotBlank() } ?: return null
        val at = try { Instant.parse(f.optString("modifiedTime")).toEpochMilli() } catch (_: Exception) { 0L }
        return DriveFile(id, at, f.optString("size").toLongOrNull() ?: 0L)
    }

    /** Words for a failure code from Google Play services. */
    fun explain(code: Int): String = when (code) {
        10 -> "ยังไม่ได้ตั้งรหัสแอปใน Google Cloud (รหัส 10)"
        7, 8 -> "ไม่มีอินเทอร์เน็ต"
        16, 12501 -> "ยกเลิกการอนุญาต"
        1, 2, 3, 9, 17 -> "เครื่องนี้ใช้ Google Play Services ไม่ได้"
        else -> "ติดต่อ Google ไม่สำเร็จ (รหัส $code)"
    }

    fun failure(status: Int, body: String): BackupError = when {
        status == 401 -> BackupError("ต้องอนุญาตอีกครั้ง")
        status == 403 && (body.contains("accessNotConfigured") || body.contains("SERVICE_DISABLED")) -> BackupError("ยังไม่ได้เปิด Google Drive API ในโปรเจกต์ Google Cloud")
        status == 403 -> BackupError("Google ไม่อนุญาตให้เข้าถึง Drive (403)")
        status == 404 -> BackupError("ไม่พบไฟล์สำรอง")
        status == 429 || status >= 500 -> BackupError("Google ไม่ว่างตอนนี้ ลองใหม่ภายหลัง")
        else -> BackupError("Google ตอบกลับผิดปกติ ($status)")
    }
}

/** Talks to Google Drive's hidden app folder. The app can see only the files it made there. */
class DriveApi(private val token: String, private val base: String = "https://www.googleapis.com") {
    private fun send(url: String, method: String, override: String? = null, type: String? = null, body: ByteArray? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.setRequestProperty("Authorization", "Bearer $token")
            if (override != null) c.setRequestProperty("X-HTTP-Method-Override", override)
            if (type != null) c.setRequestProperty("Content-Type", type)
            if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body) } }
            val status = c.responseCode
            val stream = if (status in 200..299) c.inputStream else c.errorStream
            val text = stream?.use { s ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = s.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > Backups.MAX_BYTES + 4096) throw BackupError("ไฟล์สำรองใหญ่เกินไป")
                }
                out.toString("UTF-8")
            }.orEmpty()
            if (status !in 200..299) throw Backups.failure(status, text)
            return text
        } catch (e: IOException) {
            throw BackupError("ไม่มีอินเทอร์เน็ต")
        } finally {
            c.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun find(): DriveFile? {
        val url = base + "/drive/v3/files?spaces=appDataFolder&pageSize=1&orderBy=" + enc("modifiedTime desc") +
            "&fields=" + enc("files(id,modifiedTime,size)") + "&q=" + enc("name='" + Backups.FILE_NAME + "' and trashed=false")
        return Backups.parseFile(send(url, "GET"))
    }

    fun write(id: String?, json: String) {
        val boundary = "tasora" + System.nanoTime()
        val meta = if (id == null) """{"name":"${Backups.FILE_NAME}","parents":["appDataFolder"]}""" else """{"name":"${Backups.FILE_NAME}"}"""
        val url = base + "/upload/drive/v3/files" + (if (id != null) "/" + enc(id) else "") + "?uploadType=multipart"
        send(url, "POST", override = if (id != null) "PATCH" else null, type = "multipart/related; boundary=$boundary", body = Backups.multipart(boundary, meta, json))
    }

    fun about(): DriveProfile? {
        val u = org.json.JSONObject(send(base + "/drive/v3/about?fields=" + enc("user(displayName,emailAddress,photoLink)"), "GET")).optJSONObject("user") ?: return null
        return DriveProfile(u.optString("displayName"), u.optString("emailAddress"), u.optString("photoLink").takeIf { it.startsWith("https://") })
    }

    fun read(id: String): String = send(base + "/drive/v3/files/" + enc(id) + "?alt=media", "GET")

    companion object {
        /** Downloads a small public picture, such as the profile photo. Returns null on any failure. */
        fun download(url: String): ByteArray? = try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 10000; c.readTimeout = 15000
            try { if (c.responseCode == 200) c.inputStream.use { it.readBytes() }.takeIf { it.size < 2_000_000 } else null } finally { c.disconnect() }
        } catch (_: Exception) { null }
    }
}
