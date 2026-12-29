// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.galker.direct

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AgentTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun titleOfThePage() {
        assertEquals(3, Rules.unread("(3) \u05e7\u05e9\u05e8 \u05d9\u05e9\u05d9\u05e8"))
        assertEquals(0, Rules.unread("\u05e7\u05e9\u05e8 \u05d9\u05e9\u05d9\u05e8")); assertEquals(0, Rules.unread(null)); assertEquals(0, Rules.unread("a (3) b"))
    }

    @Test fun answerOfThePage() {
        assertEquals(1 to 2, Rules.probe("\"1,2\"")); assertNull(Rules.probe("\"x\"")); assertNull(Rules.probe("null")); assertNull(Rules.probe(null))
    }

    @Test fun opensOnlyForANewMessageThatIsNotSeen() {
        assertTrue(Rules.opens(0, 1, false)); assertTrue(Rules.opens(1, 2, false))
        assertFalse(Rules.opens(0, 1, true)); assertFalse(Rules.opens(1, 1, false)); assertFalse(Rules.opens(2, 0, false))
    }

    @Test fun addresses() {
        assertTrue(Rules.isPage("https", "www.galker.com", "/software/direct.html"))
        assertFalse(Rules.isPage("http", "www.galker.com", "/software/direct.html"))
        assertFalse(Rules.isPage("https", "www.galker.com:8443", "/software/direct.html"))
        assertFalse(Rules.isPage("https", "x@www.galker.com", "/software/direct.html"))
        assertFalse(Rules.isPage("https", "www.galker.com", "/software/other.html"))
        assertTrue(Rules.isInvitation("https", "www.galker.com", "/software/direct.html", "p=room"))
        assertFalse(Rules.isInvitation("https", "www.galker.com", "/software/direct.html", "agent=abc"))
        assertFalse(Rules.isInvitation("https", "www.galker.com", "/software/direct.html", "p=1&Agent=abc"))
        assertTrue(Rules.isKeptFile("blob:https://www.galker.com/01234567-89ab-cdef-0123-456789abcdef"))
        assertFalse(Rules.isKeptFile("blob:https://www.galker.com/\");alert(1)//")); assertFalse(Rules.isKeptFile("https://www.galker.com/x"))
    }

    @Test fun roomSlot() {
        assertEquals(1, Rules.slot(Page.URL)); assertEquals(1, Rules.slot(null)); assertEquals(3, Rules.slot(Page.URL + "?s=3"))
        assertEquals(1, Rules.slot(Page.URL + "?s=9")); assertEquals(1, Rules.slot(Page.URL + "#x?s=2")); assertEquals(1, Rules.slot(Page.URL + "?s=22"))
    }

    @Test fun fileNames() {
        assertEquals("abc.txt", Rules.fileName("../a\u202eb:c.txt".replace("../", ".")))
        assertEquals("file", Rules.fileName("../..//")); assertEquals("\u05d3\u05d5\u05d7 1.pdf", Rules.fileName("\u05d3\u05d5\u05d7 1.pdf"))
    }

    @Test fun versions() {
        val h = "0123456789abcdef".repeat(4)
        assertEquals(RemoteVersion(7, "0.2.7", h), RemoteVersion.parse("{\"versionCode\": 7, \"versionName\": \"0.2.7\", \"sha256\": \"$h\"}\n"))
        assertNull(RemoteVersion.parse("{\"versionCode\": 7, \"versionName\": \"0.2.7\", \"sha256\": \"abc\"}")); assertNull(RemoteVersion.parse("<html>"))
        assertTrue(VersionSchedule.due(5, 0, false, 1000, true)); assertFalse(VersionSchedule.due(5, 0, false, 1000, false))
        assertFalse(VersionSchedule.due(61_000, 1, false, VersionSchedule.BACKGROUND_MS, true)); assertTrue(VersionSchedule.due(61_000, 1, true, VersionSchedule.BACKGROUND_MS, true))
    }

    @Test fun soakCountsBreaksSleepAndRestarts() {
        val f = File(tmp.newFolder(), "soak")
        val s = SoakLog(f)
        s.tick(0, 0, true, true)
        assertEquals(0, s.state.elapsed)
        s.start(1_000_000)
        for (i in 0..60) s.tick(i * 5000L, 1_000_000 + i * 5000L, true, true)
        assertEquals(300_000, s.state.elapsed); assertEquals(300_000, s.state.hostMs)
        for (i in 61..72) s.tick(i * 5000L, 1_000_000 + i * 5000L, true, false)
        assertEquals(1, s.state.drops); assertEquals(60_000, s.state.longestNoHost); assertEquals(0, s.state.longestNoPage)
        s.tick(1_360_000, 2_360_000, true, true)      // a hole of 1000 seconds
        assertEquals(1_000_000, s.state.longestStall); assertEquals(1_060_000, s.state.longestNoHost); assertEquals(360_000, s.state.pageMs)
        s.save()
        val t = SoakLog(f)
        t.tick(5, 2_360_000 + 600_000, true, true)      // the phone was restarted: ten minutes without the app
        assertEquals(1, t.state.restarts); assertEquals(1_960_000, t.state.elapsed); assertEquals(1_000_000, t.state.longestNoPage); assertEquals(0, t.state.noPage)
    }
}
