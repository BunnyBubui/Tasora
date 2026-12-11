package th.ogay.tasora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    private val sha = "a".repeat(64)
    private fun json(
        tag: String = "v0.17.0",
        name: String = "Tasora-v0.17.0.apk",
        url: String = "https://github.com/BunnyBubui/Tasora/releases/download/v0.17.0/Tasora-v0.17.0.apk",
        draft: Boolean = false
    ) = """{"tag_name":"$tag","draft":$draft,"body":"x","published_at":"2026-12-11T10:00:00Z","assets":[{"name":"$name","browser_download_url":"$url","size":1234,"digest":"sha256:$sha"}]}"""

    @Test fun readsTheApkAsset() {
        val r = Updates.parse(json())!!
        assertEquals("0.17.0", r.version)
        assertEquals(1234L, r.size)
        assertEquals(sha, r.sha256)
        assertEquals("2026-12-11", r.published)
    }

    @Test fun ignoresDraftsAndMissingApks() {
        assertNull(Updates.parse(json(draft = true)))
        assertNull(Updates.parse(json(name = "notes.txt")))
        assertNull(Updates.parse("not json"))
    }

    @Test fun refusesDownloadsFromOtherHosts() {
        assertNull(Updates.parse(json(url = "https://example.com/Tasora-v0.17.0.apk")))
    }

    @Test fun comparesVersionsPartByPart() {
        assertTrue(Updates.newer("0.17.0", "0.16.1"))
        assertTrue(Updates.newer("0.16.10", "0.16.9"))
        assertTrue(Updates.newer("1.0", "0.99.9"))
        assertFalse(Updates.newer("0.16.1", "0.16.1"))
        assertFalse(Updates.newer("0.16.0", "0.16.1"))
        assertFalse(Updates.newer("", "0.16.1"))
    }

    @Test fun releaseNotesLoseTheirMarkup() {
        val text = Updates.plain("## รุ่นใหม่\n\n- **โหล** เหรียญ\n- แก้ `บั๊ก`\r\n")
        assertEquals("รุ่นใหม่\nโหล เหรียญ\nแก้ บั๊ก", text)
    }
}
