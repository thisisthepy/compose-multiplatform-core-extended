@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package org.thisisthepy.compose.window.macos

import kotlin.concurrent.AtomicInt
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import platform.darwin.DISPATCH_QUEUE_PRIORITY_HIGH
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.posix.Dl_info
import platform.posix.F_RDADVISE
import platform.posix.O_RDONLY
import platform.posix.close
import platform.posix.dladdr
import platform.posix.fcntl
import platform.posix.fstat
import platform.posix.open
import platform.posix.radvisory
import platform.posix.stat

/** The most one request names: the length of a request is an int, and a short one is served sooner. */
private const val READ_AHEAD_STEP = 16L * 1024 * 1024

/**
 * Asks the system for the file this code is linked into (the program, or the library that holds
 * the renderer) before the code in it runs (compose-rust#1250).
 *
 * The first window of a process runs Compose, Skia and AppKit code nobody has run yet, and where
 * the file is not in memory each page of it is read as it is reached, one after the other, on the
 * main thread. Asked for as a whole the file is read in one go, while the window is being made.
 * Where the file is in memory already there is nothing to read.
 */
internal object ProgramReadAhead {
    private val started = AtomicInt(0)

    /**
     * Asks once per process, from a worker: the request itself takes tens of milliseconds for a
     * large file. [read] is what the worker runs. True when this call started it.
     */
    fun start(read: () -> Unit = { programFile()?.let(::readAhead) }): Boolean {
        if (!started.compareAndSet(0, 1)) return false
        dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_HIGH.toLong(), 0u)) { read() }
        return true
    }

    /** The path of the file this code was loaded from, or null where the loader does not say. */
    fun programFile(): String? = memScoped {
        val info = alloc<Dl_info>()
        val here: CPointer<*> = staticCFunction(::codeOfThisFile)
        if (dladdr(here, info.ptr) == 0) null else info.dli_fname?.toKString()
    }

    /**
     * Asks for the whole of [path] and returns how many bytes were asked for, 0 when it cannot be
     * opened. It is advice: a request the system refuses costs nothing but the time it would save.
     */
    fun readAhead(path: String): Long {
        val file = open(path, O_RDONLY)
        if (file < 0) return 0
        try {
            return memScoped {
                val status = alloc<stat>()
                if (fstat(file, status.ptr) != 0) return@memScoped 0L
                val length = status.st_size
                var asked = 0L
                while (asked < length) {
                    val step = minOf(READ_AHEAD_STEP, length - asked)
                    val request = alloc<radvisory>()
                    request.ra_offset = asked
                    request.ra_count = step.toInt()
                    if (fcntl(file, F_RDADVISE, request.ptr) == -1) break
                    asked += step
                }
                asked
            }
        } finally {
            close(file)
        }
    }
}

/** A function whose address is in this file's code, for [ProgramReadAhead.programFile]. */
private fun codeOfThisFile() {}
