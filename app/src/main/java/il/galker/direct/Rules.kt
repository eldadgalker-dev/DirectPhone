// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.galker.direct

/** The decisions of the agent, without Android, so that they are tested. */
object Rules {
    private val COUNT = Regex("^\\((\\d{1,6})\\) ")
    private val PROBED = Regex("^\"?(\\d{1,4}),(\\d{1,6})\"?$")
    private val SLOT = Regex("[?&]s=([2-5])(?:&|$)")
    private val KEPT = Regex("^blob:https://www\\.galker\\.com/[0-9a-fA-F-]{36}$")
    private val UNSAFE = Regex("[\\\\/:*?\"<>|\\p{Cntrl}\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]")

    /** the page writes its unread messages in its title: "(2) ..." */
    fun unread(title: String?): Int = COUNT.find(title ?: "")?.groupValues?.get(1)?.toInt() ?: 0

    /** (connected, unread) from the answer of [Page.PROBE], or null while the page is not up */
    fun probe(answer: String?): Pair<Int, Int>? = PROBED.matchEntire(answer ?: "")?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }

    /** a message for the user arrived and he is not looking at the page. Operational messages do not raise the count of the page. */
    fun opens(before: Int, now: Int, onScreen: Boolean) = now > before && !onScreen

    fun isPage(scheme: String?, authority: String?, path: String?) = scheme == "https" && authority == "www.galker.com" && path == "/software/direct.html"

    /** an invitation from outside; the mode of the page that is driven by a program is never opened from a link */
    fun isInvitation(scheme: String?, authority: String?, path: String?, fragment: String?) =
        isPage(scheme, authority, path) && !Regex("(^|[#&])agent", RegexOption.IGNORE_CASE).containsMatchIn(fragment ?: "")

    /** the room slot of the page (1 to 5), so that the agent comes back to the room the user chose */
    fun slot(url: String?): Int = SLOT.find((url ?: "").substringBefore('#'))?.groupValues?.get(1)?.toInt() ?: 1

    fun isKeptFile(url: String?) = url != null && KEPT.matches(url)

    fun fileName(name: String) = name.replace(UNSAFE, "").trim().trimStart('.').take(80).ifEmpty { "file" }
}

/** The contract of release.yml: the latest Release has [Updater.APK] and version.json {versionCode, versionName, sha256}. */
data class RemoteVersion(val code: Int, val name: String, val sha256: String) {
    companion object {
        private val JSON = Regex("\\s*\\{\\s*\"versionCode\"\\s*:\\s*(\\d{1,9})\\s*,\\s*\"versionName\"\\s*:\\s*\"([0-9.]{1,20})\"\\s*,\\s*\"sha256\"\\s*:\\s*\"([0-9a-f]{64})\"\\s*\\}\\s*")

        fun parse(text: String): RemoteVersion? = JSON.matchEntire(text)?.destructured?.let { (c, n, s) -> RemoteVersion(c.toInt(), n, s) }
    }
}

/** When the agent asks for a newer version of the app: the rule of the other apps. */
object VersionSchedule {
    const val SCREEN_MS = 2 * 60_000L
    const val BACKGROUND_MS = 30 * 60_000L
    const val RETRY_MS = 60_000L

    fun due(now: Long, lastAttempt: Long, lastFailed: Boolean, interval: Long, online: Boolean): Boolean {
        if (!online) return false
        if (lastAttempt == 0L) return true
        return now - lastAttempt >= if (lastFailed) minOf(RETRY_MS, interval) else interval
    }
}
