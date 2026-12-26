package org.thisisthepy.compose.window.graalvm.linux

import org.thisisthepy.compose.window.CursorShape
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The GraalVM X11 window's pointer by CSS cursor keyword (#283). [X11Window.setCursorShape]
 * hands over [CursorShape.x11Font], common's one X11 table, through `dxc_native_set_cursor_font`
 * in c/x11_window.c; test/c/cursor_test.c sets every glyph against the server.
 */
class X11CursorShapeTest {
    /** The module's directory, found from wherever the test runs. */
    private fun module(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            listOf(File(dir, "extended/window/graalvm/graalvm-linux"), dir)
                .firstOrNull { File(it, "c/x11_window.c").isFile }
                ?.let { return it }
            dir = dir.parentFile
        }
        error("graalvm-linux not found above ${System.getProperty("user.dir")}")
    }

    private fun sources(root: File, extension: String): String =
        root.walkTopDown().filter { it.isFile && it.extension == extension }.joinToString("\n") { it.readText() }

    @Test
    fun the_keyword_setter_binds_the_glyph_call() {
        val kotlin = sources(File(module(), "src"), "kt")
        assertTrue(
            "@CFunction(\"dxc_native_set_cursor_font\")" in kotlin,
            "X11Natives binds dxc_native_set_cursor_font",
        )
    }

    @Test
    fun every_bound_c_function_is_defined_in_the_c() {
        val module = module()
        val kotlin = sources(File(module, "src"), "kt")
        val c = File(module, "c/x11_window.c").readText() + "\n" +
            sources(File(module, "../../linux-shared/c"), "c")
        val bound = Regex("""@CFunction\("(\w+)"\)""").findAll(kotlin).map { it.groupValues[1] }.toSortedSet()
        val missing = bound.filterNot { name -> Regex("""(?m)^\w[\w ]*\b$name\(""").containsMatchIn(c) }
        assertEquals(emptyList(), missing, "bound with @CFunction and defined by no C here")
    }

    @Test
    fun every_keyword_is_a_glyph_of_the_font_or_the_hidden_pointer() {
        // XC_num_glyphs in X11/cursorfont.h: the C keeps one cursor per glyph below it.
        for (shape in CursorShape.entries) {
            val glyph = shape.x11Font
            if (shape == CursorShape.None) {
                assertEquals(-1, glyph)
            } else {
                assertTrue(glyph in 0 until 154 && glyph % 2 == 0, "$shape is glyph $glyph, not one of the font's")
            }
        }
    }
}
