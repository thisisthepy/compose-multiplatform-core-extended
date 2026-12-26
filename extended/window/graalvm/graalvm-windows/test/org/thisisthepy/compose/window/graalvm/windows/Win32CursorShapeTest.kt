package org.thisisthepy.compose.window.graalvm.windows

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The GraalVM Windows window's pointer by CSS cursor keyword (#283).
 * [Win32GraalWindow.setCursorShape] hands over [org.thisisthepy.compose.window.CursorShape.win32Idc],
 * common's one Windows table, through `dxc_native_set_cursor_id` in windows-shared's
 * win32_window.c, the call the Kotlin/Native window makes; windows-shared's C test sets every
 * `IDC_*` the table names and the hidden pointer against a real window.
 */
class Win32CursorShapeTest {
    /** extended/window, found from wherever the test runs. */
    private fun windowRoot(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            listOf(File(dir, "extended/window"), dir)
                .firstOrNull { File(it, "windows-shared/cinterop/include/win32_window.h").isFile }
                ?.let { return it }
            dir = dir.parentFile
        }
        error("extended/window not found above ${System.getProperty("user.dir")}")
    }

    private fun kotlinSources(): String =
        File(windowRoot(), "graalvm/graalvm-windows/src").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .joinToString("\n") { it.readText() }

    @Test
    fun the_keyword_setter_binds_the_cursor_id_call() {
        assertTrue(
            "@CFunction(\"dxc_native_set_cursor_id\")" in kotlinSources(),
            "Win32GraalWindow binds dxc_native_set_cursor_id",
        )
    }

    @Test
    fun every_bound_c_function_is_declared_by_the_shared_header() {
        val header = File(windowRoot(), "windows-shared/cinterop/include/win32_window.h").readText()
        val bound = Regex("""@CFunction\("(\w+)"\)""").findAll(kotlinSources()).map { it.groupValues[1] }.toSortedSet()
        val missing = bound.filterNot { name -> Regex("""(?m)^\w[\w ]*\b$name\(""").containsMatchIn(header) }
        assertEquals(emptyList(), missing, "bound with @CFunction and declared by no header the C exports")
    }
}
