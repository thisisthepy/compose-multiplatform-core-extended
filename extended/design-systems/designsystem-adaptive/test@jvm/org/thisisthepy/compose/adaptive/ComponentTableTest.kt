package org.thisisthepy.compose.adaptive

import java.io.File
import java.lang.reflect.Modifier
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.thisisthepy.compose.breeze.BreezeDesignSystem
import org.thisisthepy.compose.cupertino.CupertinoDesignSystem
import org.thisisthepy.compose.deepin.DeepinDesignSystem
import org.thisisthepy.compose.fluent.FluentDesignSystem
import org.thisisthepy.compose.gnome.GnomeDesignSystem
import org.thisisthepy.compose.liquidglass.LiquidGlassDesignSystem
import org.thisisthepy.compose.material3.Material3DesignSystem

/**
 * Looks up every function [AdaptiveComponentTable] names. A name in the table is only text, so a
 * table can be full while nothing draws the components it lists.
 *
 * What this cannot see is whether a Layer 2 component calls the function its cell names: that
 * needs the component drawn in each system.
 */
class ComponentTableTest {

    @Test
    fun fr14_11_5_every_cell_names_a_component_its_library_has() {
        val missing = AdaptiveComponentTable.cells.filterNot { cell ->
            val (library, function) = cell.layer1Target.split('.', limit = 2)
            function in componentsOf(library)
        }
        assertTrue(
            missing.isEmpty(),
            "${missing.size} of ${AdaptiveComponentTable.cells.size} cells name no composable function:\n" +
                missing.joinToString("\n") { "${it.component} in ${it.library}: ${it.layer1Target}" },
        )
    }

    @Test
    fun fr14_11_5_every_component_of_the_table_is_in_the_adaptive_library() {
        val present = componentsBeside(AdaptiveComponentTable::class.java)
        val missing = AdaptiveComponentTable.coreComponents.filterNot { "Adaptive$it" in present }
        assertTrue(
            missing.isEmpty(),
            "${missing.size} of ${AdaptiveComponentTable.coreComponents.size} components have no Adaptive function: $missing",
        )
    }

    /** The two tests above are only as good as the search, which could find nothing or too much. */
    @Test
    fun the_search_finds_composable_functions_and_no_others() {
        val material = componentsOf("material3")
        assertTrue("Button" in material, "a function of androidx material3, which the library re-exports")
        assertTrue("Text" in material, "a function whose compiled name carries a hash")
        assertTrue("HorizontalMultiBrowseCarousel" in material, "a function of a package below it")
        assertTrue("MaterialButton" in material, "a function of the library itself")
        assertTrue("lightColorScheme" !in material, "a function that is not composable")
        assertEquals(Layer1Library.entries.map { it.name.lowercase() }.toSet(), anchors.keys)
    }

    /** A class of each library, to find the others beside it. */
    private val anchors: Map<String, List<Class<*>>> = mapOf(
        // Androidx's own with an adapter beside it, so it has the functions of both.
        "material3" to listOf(
            Material3DesignSystem::class.java,
            Class.forName("androidx.compose.material3.ButtonKt"),
            Class.forName("androidx.compose.material3.carousel.CarouselKt"),
        ),
        "cupertino" to listOf(CupertinoDesignSystem::class.java),
        "fluent" to listOf(FluentDesignSystem::class.java),
        "gnome" to listOf(GnomeDesignSystem::class.java),
        "breeze" to listOf(BreezeDesignSystem::class.java),
        "deepin" to listOf(DeepinDesignSystem::class.java),
        "liquidglass" to listOf(LiquidGlassDesignSystem::class.java),
    )

    private val found = HashMap<Class<*>, Set<String>>()

    private fun componentsOf(library: String): Set<String> =
        anchors.getValue(library).flatMap { componentsBeside(it) }.toSet()

    /**
     * The names of the composable top level functions in the package of [anchor]. An internal one
     * is among them: compiled, it looks the same as a public one.
     */
    private fun componentsBeside(anchor: Class<*>): Set<String> = found.getOrPut(anchor) {
        classesBeside(anchor)
            // Top level functions are compiled into a class named after their file.
            .filter { it.endsWith("Kt") }
            .map { Class.forName(it, false, anchor.classLoader) }
            .filter { Modifier.isPublic(it.modifiers) }
            .flatMap { it.declaredMethods.asList() }
            .filter { method ->
                Modifier.isPublic(method.modifiers) && Modifier.isStatic(method.modifiers) &&
                    method.parameterTypes.any { it.name == "androidx.compose.runtime.Composer" }
            }
            .map { it.name }
            // A parameter of a value class, such as a Color, adds a hash after a hyphen.
            .map { it.substringBefore('-') }
            .toSet()
    }

    /**
     * The classes beside [anchor]: those of its package, not of the packages below it, in the jar
     * or the folder it was loaded from.
     */
    private fun classesBeside(anchor: Class<*>): List<String> {
        val inPackage = anchor.packageName
        val path = inPackage.replace('.', '/')
        val home = File(anchor.protectionDomain.codeSource.location.toURI())
        val files = if (home.isDirectory) {
            File(home, path).list().orEmpty().toList()
        } else {
            ZipFile(home).use { jar ->
                jar.entries().asSequence().map { it.name }
                    .filter { it.startsWith("$path/") }
                    .map { it.removePrefix("$path/") }
                    .toList()
            }
        }
        return files.filter { it.endsWith(".class") && '/' !in it }
            .map { "$inPackage.${it.removeSuffix(".class")}" }
    }
}
