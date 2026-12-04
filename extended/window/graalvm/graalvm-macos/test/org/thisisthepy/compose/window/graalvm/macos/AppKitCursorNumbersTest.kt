package org.thisisthepy.compose.window.graalvm.macos

import org.thisisthepy.compose.window.AppKitCursor
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The GraalVM AppKit window takes an [AppKitCursor] as its ordinal (#301, #283), so the C side's
 * numbers (`DxcAppKitCursor<Name> = <n>` in native/appkit_window.m) must be the enum's, in order.
 */
class AppKitCursorNumbersTest {
    private fun source(): String {
        val relative = "extended/window/graalvm/graalvm-macos/native/appkit_window.m"
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            listOf(File(dir, relative), File(dir, "native/appkit_window.m")).firstOrNull { it.isFile }
                ?.let { return it.readText() }
            dir = dir.parentFile
        }
        error("appkit_window.m not found above ${System.getProperty("user.dir")}")
    }

    @Test
    fun the_c_numbers_are_the_enum_ordinals() {
        val numbers = Regex("""DxcAppKitCursor(\w+) = (\d+)""").findAll(source())
            .associate { it.groupValues[1] to it.groupValues[2].toInt() }
        assertEquals(AppKitCursor.entries.associate { it.name to it.ordinal }, numbers)
    }
}
