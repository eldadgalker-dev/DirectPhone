// Copyright (c) 1986-2026 Eldad Galker, eldad@galker.com, https://www.galker.com/software/
package il.galker.direct

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

internal fun writeAtomically(file: File, bytes: ByteArray) {
    val tmp = File(file.path + ".tmp")
    FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
    if (!tmp.renameTo(file)) {
        if (!(file.delete() && tmp.renameTo(file))) { tmp.delete(); throw IOException("cannot replace " + file.name) }      // Windows, in the tests
    }
}

/**
 * A measurement of the stability of the connection: how long the page answered and a participant was connected, and the longest breaks.
 * Times come from a clock that keeps counting while the phone sleeps. No address, name or content is written.
 */
class SoakLog(private val file: File) {
    data class State(
        val startedAt: Long = 0, val elapsed: Long = 0, val pageMs: Long = 0, val hostMs: Long = 0, val longestNoPage: Long = 0, val longestNoHost: Long = 0,
        val drops: Long = 0, val longestStall: Long = 0, val restarts: Long = 0, val noPage: Long = 0, val noHost: Long = 0,
    )

    var state = load()
        private set
    private var last = -1L
    private var saved = 0L
    private var wasHost = false

    init {
        if (state.startedAt != 0L) state = state.copy(restarts = state.restarts + 1)
    }

    fun start(wall: Long) {
        state = State(startedAt = wall)
        last = -1
        wasHost = false
        save()
    }

    /** wall: the time of day, used only for the hole that a stopped app or a restart of the phone leaves */
    fun tick(clock: Long, wall: Long, page: Boolean, host: Boolean) {
        val s = state
        if (s.startedAt == 0L) return
        val step = if (last < 0) maxOf(0L, wall - s.startedAt - s.elapsed) else clock - last
        val hole = last < 0 || step > STALL_MS
        last = clock
        // a step without a tick is not counted as time in which anything worked
        val p = page && !hole
        val h = host && !hole
        val noPage = if (p) 0 else s.noPage + step
        val noHost = if (h) 0 else s.noHost + step
        state = s.copy(
            elapsed = s.elapsed + step, pageMs = s.pageMs + if (p) step else 0, hostMs = s.hostMs + if (h) step else 0,
            noPage = if (page) 0 else noPage, noHost = if (host) 0 else noHost, longestNoPage = maxOf(s.longestNoPage, noPage), longestNoHost = maxOf(s.longestNoHost, noHost),
            drops = s.drops + if (wasHost && !host) 1 else 0, longestStall = maxOf(s.longestStall, if (hole) step else 0),
        )
        wasHost = host
        if (clock - saved >= SAVE_MS || clock < saved) { saved = clock; save() }
    }

    fun save() {
        val s = state
        try {
            writeAtomically(file, listOf(s.startedAt, s.elapsed, s.pageMs, s.hostMs, s.longestNoPage, s.longestNoHost, s.drops, s.longestStall, s.restarts,
                s.noPage, s.noHost).joinToString(" ").toByteArray())
        } catch (e: IOException) { }
    }

    private fun load(): State = try {
        val v = file.readText().split(" ").map { it.toLong() }
        State(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8], v[9], v[10])
    } catch (e: Exception) {
        State()
    }

    companion object {
        const val STALL_MS = 120_000L
        const val SAVE_MS = 60_000L
    }
}
