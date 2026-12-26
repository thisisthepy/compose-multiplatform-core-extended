package org.thisisthepy.compose.window.macos

import kotlin.concurrent.AtomicInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import platform.Foundation.NSThread
import platform.posix.usleep

/**
 * The program's file is asked for before its code runs, once and off the main thread
 * (compose-rust#1250). What it saves is not judged here: the test's own file has been read by the
 * time a test runs, so only a first start on a machine shows it.
 */
class ProgramReadAheadTest {
    @Test
    fun the_file_this_code_is_in_is_found_and_asked_for_whole() {
        val path = assertNotNull(ProgramReadAhead.programFile())
        assertTrue(ProgramReadAhead.readAhead(path) > 0, "nothing was asked for of $path")
    }

    @Test
    fun a_file_that_is_not_there_asks_for_nothing() {
        assertEquals(0L, ProgramReadAhead.readAhead("/no/such/program"))
    }

    @Test
    fun it_starts_at_most_once_and_never_on_the_main_thread() {
        val onMain = AtomicInt(-1)
        // A window another test opened in this process may have started it already.
        if (ProgramReadAhead.start { onMain.value = if (NSThread.isMainThread) 1 else 0 }) {
            var waited = 0
            while (onMain.value == -1 && waited++ < 5000) usleep(1000u)
            assertEquals(0, onMain.value, "-1: it never ran, 1: it ran on the main thread")
        }
        assertFalse(ProgramReadAhead.start { }, "a second start ran again")
    }
}
