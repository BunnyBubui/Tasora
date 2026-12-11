package th.ogay.tasora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupsTest {
    private val day = 24L * 3600_000L

    @Test fun autoBackupWaitsAboutADayAndNeedsWifi() {
        val now = 10 * day
        assertTrue(Backups.due(now, now - 21 * 3600_000L, true, true))
        assertFalse(Backups.due(now, now - 3 * 3600_000L, true, true))
        assertFalse(Backups.due(now, 0L, false, true))
        assertFalse(Backups.due(now, 0L, true, false))
        assertTrue(Backups.due(now, 0L, true, true))
    }

    @Test fun hashIsStableAndChangesWithContent() {
        assertEquals(Backups.hash("abc"), Backups.hash("abc"))
        assertNotEquals(Backups.hash("abc"), Backups.hash("abd"))
        assertEquals(64, Backups.hash("งาน").length)
    }

    @Test fun aBackupFileIsCheckedBeforeItCanReplaceAnything() {
        val ok = """{"schema":1,"tasks":[{"id":1},{"id":2},{"id":3}]}"""
        assertEquals(3, Backups.check(ok).tasks)
        assertEquals(ok.toByteArray(Charsets.UTF_8).size, Backups.check(ok).bytes)
        assertEquals(0, Backups.check("""{"tasks":[]}""").tasks)
        for (bad in listOf("", "not json", "[]", """{"schema":1}""", """{"tasks":"x"}""")) {
            try { Backups.check(bad); fail("accepted: $bad") } catch (e: BackupError) { assertEquals("ไฟล์สำรองใช้ไม่ได้", e.reason) }
        }
    }

    @Test fun anOversizedFileIsRefused() {
        val big = """{"tasks":[],"pad":"""" + "x".repeat(Backups.MAX_BYTES) + """"}"""
        try { Backups.check(big); fail("accepted") } catch (e: BackupError) { assertEquals("ไฟล์สำรองใหญ่เกินไป", e.reason) }
    }

    @Test fun multipartHasMetadataFirstThenContent() {
        val text = String(Backups.multipart("B", """{"name":"x"}""", """{"tasks":[]}"""), Charsets.UTF_8)
        assertTrue(text.startsWith("--B\r\n"))
        assertTrue(text.endsWith("\r\n--B--"))
        assertTrue(text.indexOf("""{"name":"x"}""") < text.indexOf("""{"tasks":[]}"""))
        assertEquals(2, Regex("Content-Type: application/json").findAll(text).count())
    }

    @Test fun multipartKeepsThaiTextIntact() {
        val body = Backups.multipart("B", "{}", """{"title":"ส่งงานพรุ่งนี้"}""")
        assertTrue(String(body, Charsets.UTF_8).contains("ส่งงานพรุ่งนี้"))
    }

    @Test fun fileListGivesTheNewestFile() {
        val f = Backups.parseFile("""{"files":[{"id":"abc123","modifiedTime":"2026-12-11T09:41:00.000Z","size":"46012"},{"id":"old"}]}""")!!
        assertEquals("abc123", f.id)
        assertEquals(46012L, f.size)
        assertEquals(java.time.Instant.parse("2026-12-11T09:41:00Z").toEpochMilli(), f.modified)
    }

    @Test fun anEmptyOrBrokenFileListMeansNoBackupYet() {
        assertNull(Backups.parseFile("""{"files":[]}"""))
        assertNull(Backups.parseFile("{}"))
        assertNull(Backups.parseFile("oops"))
        assertNull(Backups.parseFile("""{"files":[{"modifiedTime":"2026-01-01T00:00:00Z"}]}"""))
    }

    @Test fun aFileWithoutTimeOrSizeStillParses() {
        val f = Backups.parseFile("""{"files":[{"id":"z"}]}""")!!
        assertEquals(0L, f.modified)
        assertEquals(0L, f.size)
    }

    @Test fun googleStatusCodesBecomeReadableReasons() {
        assertEquals("ต้องอนุญาตอีกครั้ง", Backups.failure(401, "").reason)
        assertTrue(Backups.failure(403, """{"error":{"errors":[{"reason":"accessNotConfigured"}]}}""").reason.contains("Drive API"))
        assertTrue(Backups.failure(403, "{}").reason.contains("403"))
        assertEquals("ไม่พบไฟล์สำรอง", Backups.failure(404, "").reason)
        assertTrue(Backups.failure(503, "").reason.contains("ไม่ว่าง"))
        assertTrue(Backups.failure(429, "").reason.contains("ไม่ว่าง"))
        assertTrue(Backups.failure(418, "").reason.contains("418"))
    }

    @Test fun playServicesCodesBecomeReadableReasons() {
        assertTrue(Backups.explain(10).contains("Google Cloud"))
        assertEquals("ไม่มีอินเทอร์เน็ต", Backups.explain(7))
        assertEquals("ยกเลิกการอนุญาต", Backups.explain(16))
        assertEquals("ยกเลิกการอนุญาต", Backups.explain(12501))
        assertTrue(Backups.explain(17).contains("Play Services"))
        assertTrue(Backups.explain(99).contains("99"))
    }

    @Test fun anExportedBackupPassesTheCheck() {
        val json = TaskExtras.export(emptyList())
        assertEquals(0, Backups.check(json).tasks)
    }
}
