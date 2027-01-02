package org.thisisthepy.compose.adaptive

import org.thisisthepy.compose.designsystem.ColorRole
import androidx.compose.ui.unit.dp
import org.thisisthepy.compose.designsystem.DesignSystemId
import org.thisisthepy.compose.designsystem.HostPlatform
import org.thisisthepy.compose.designsystem.WidthClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AdaptiveDesignSystemTest {

    @Test
    fun fr14_11_5_the_table_has_a_name_in_every_cell() {
        val expectedCount = AdaptiveComponentTable.coreComponents.size * Layer1Library.entries.size
        assertEquals(expectedCount, AdaptiveComponentTable.cells.size)
        for (component in AdaptiveComponentTable.coreComponents) {
            for (library in Layer1Library.entries) {
                val cell = assertNotNull(
                    AdaptiveComponentTable.cell(component, library),
                    "missing cell for ($component, $library)",
                )
                assertTrue(cell.layer1Target.isNotBlank(), "blank Layer 1 target for ($component, $library)")
                assertTrue(cell.adaptiveSubstitute.isNotBlank(), "blank Layer 2 substitute for ($component, $library)")
            }
        }
    }

    @Test
    fun fr14_11_6_non_standard_cells_and_substitutes_are_complete() {
        val nonStandard = AdaptiveComponentTable.nonStandardCells()
        assertTrue(nonStandard.isNotEmpty(), "expected non-standard Layer 1 cells to be recorded")
        for (cell in nonStandard) {
            assertTrue(
                !cell.guidelineUrl.isNullOrBlank() && cell.guidelineUrl.startsWith("https://"),
                "non-standard cell (${cell.component}, ${cell.library}) must cite an official guideline URL",
            )
            assertTrue(
                cell.adaptiveSubstitute.isNotBlank() && cell.adaptiveSubstitute != cell.layer1Target,
                "non-standard cell (${cell.component}, ${cell.library}) must name a distinct platform substitute",
            )
        }
    }

    @Test
    fun fr14_11_5_adaptive_resolves_every_design_system_in_both_schemes() {
        val defaultSystem = platformDesignSystem(darkTheme = false)
        assertEquals(platformDefaultDesignSystemId(), defaultSystem.id)
        for (id in DesignSystemId.entries) {
            val light = id.resolve(darkTheme = false)
            val dark = id.resolve(darkTheme = true)
            assertEquals(id, light.id)
            assertEquals(id, dark.id)
            assertEquals(false, light.isDark)
            assertEquals(true, dark.isDark)
            assertTrue(light.color(ColorRole.Surface) != dark.color(ColorRole.Surface))
        }
    }

    @Test
    fun fr14_3_every_platform_gets_the_look_of_its_own_desktop() {
        val expected = mapOf(
            HostPlatform.MacOs to DesignSystemId.LiquidGlass,
            HostPlatform.Ios to DesignSystemId.LiquidGlass,
            HostPlatform.Windows to DesignSystemId.Fluent,
            HostPlatform.Web to DesignSystemId.Fluent,
            HostPlatform.Android to DesignSystemId.Material3,
            HostPlatform.LinuxGnome to DesignSystemId.Gnome,
            HostPlatform.LinuxKde to DesignSystemId.Breeze,
            HostPlatform.LinuxOther to DesignSystemId.Deepin,
            HostPlatform.Unknown to DesignSystemId.Material3,
        )
        assertEquals(HostPlatform.entries.toSet(), expected.keys, "a platform has no expected system")
        for ((platform, system) in expected) {
            assertEquals(system, platformDefaultDesignSystemId(platform), "$platform")
        }
    }

    @Test
    fun fr14_3_linux_desktop_comes_from_the_xdg_environment() {
        assertEquals(HostPlatform.LinuxGnome, linuxDesktop("ubuntu:GNOME", null))
        assertEquals(HostPlatform.LinuxKde, linuxDesktop("KDE", null))
        assertEquals(HostPlatform.LinuxKde, linuxDesktop("", "plasmakde"))
        assertEquals(HostPlatform.LinuxOther, linuxDesktop(null, null))
        assertEquals(HostPlatform.LinuxOther, linuxDesktop("XFCE", "gnome"), "the session name is only for an empty desktop")
    }

    @Test
    fun fr21_a_window_changes_its_class_at_600_and_840_dp() {
        assertEquals(WidthClass.Compact, widthClassOf(599.dp))
        assertEquals(WidthClass.Medium, widthClassOf(600.dp))
        assertEquals(WidthClass.Medium, widthClassOf(839.dp))
        assertEquals(WidthClass.Expanded, widthClassOf(840.dp))
    }
}
