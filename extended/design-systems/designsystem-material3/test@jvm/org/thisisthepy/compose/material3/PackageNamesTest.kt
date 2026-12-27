package org.thisisthepy.compose.material3

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.ui.Modifier
import org.thisisthepy.compose.designsystem.ButtonVariant
import java.io.File
import java.lang.reflect.Modifier as JavaModifier
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What the Python binding of this package relies on.
 *
 * Python sees this package and `androidx.compose.material3` as one, and looks here first. A
 * name that both have would hide the androidx one, and [Material3DesignSystem],
 * [materialDesignSystem] and [MaterialButton] are called with the signatures they have now.
 */
class PackageNamesTest {

    @Test
    fun fr14_no_name_of_this_package_hides_one_of_androidx_material3() {
        val ours = namesBeside(Material3DesignSystem::class.java)
        val androidx = namesBeside(ColorScheme::class.java)
        // Both lists were read: without this an empty one would pass.
        for (name in listOf("Material3DesignSystem", "materialDesignSystem", "MaterialButton")) {
            assertTrue(name in ours, "$name is not in $ours")
        }
        for (name in listOf("ColorScheme", "Button", "Slider", "MaterialTheme", "lightColorScheme")) {
            assertTrue(name in androidx, "$name was not found in androidx.compose.material3")
        }
        assertEquals(emptySet<String>(), ours intersect androidx, "these names hide androidx.compose.material3's in Python")
    }

    @Test
    fun fr14_the_three_names_keep_their_parameters() {
        assertEquals(
            listOf(
                listOf(ColorScheme::class.java, Typography::class.java, Shapes::class.java, Boolean::class.java),
            ),
            Material3DesignSystem::class.java.constructors.filterNot { it.isSynthetic }.map { it.parameterTypes.toList() },
        )
        // The compiler adds the composer and the change bits after a composable's own parameters.
        assertEquals(
            listOf(listOf(Boolean::class.java)),
            ownParameters("Material3DesignSystemKt", "materialDesignSystem"),
        )
        assertEquals(
            listOf(
                listOf(
                    ButtonVariant::class.java,
                    Function0::class.java,
                    Modifier::class.java,
                    Boolean::class.java,
                    Function3::class.java,
                ),
            ),
            ownParameters("MaterialButtonKt", "MaterialButton"),
        )
    }

    /** Compiles only while the parameter names, the defaults and the results are these. */
    @Test
    fun fr14_the_three_names_are_called_by_name_and_with_their_defaults() {
        val make: (ColorScheme, Typography, Shapes, Boolean) -> Material3DesignSystem = { colors, type, shapes, dark ->
            Material3DesignSystem(colorScheme = colors, typography = type, shapes = shapes, isDark = dark)
        }
        val current: @Composable (Boolean) -> Material3DesignSystem = { materialDesignSystem(isDark = it) }
        val button: @Composable (ButtonVariant, () -> Unit, @Composable RowScope.() -> Unit) -> Unit = { variant, click, content ->
            MaterialButton(variant = variant, onClick = click, content = content)
            MaterialButton(variant = variant, onClick = click, modifier = Modifier, enabled = false, content = content)
        }
        assertEquals(3, listOf<Any>(make, current, button).size)
        val schemes: List<Material3DesignSystem> = listOf(Material3DesignSystem.Light, Material3DesignSystem.Dark)
        assertEquals(listOf(false, true), schemes.map { it.isDark })
    }

    private fun ownParameters(file: String, function: String): List<List<Class<*>>> =
        Class.forName("$PACKAGE.$file").declaredMethods
            .filter { it.name == function && !it.isSynthetic }
            .map { method -> method.parameterTypes.takeWhile { it != Composer::class.java } }

    /**
     * The top level names in the package of [known]: its classes, and the functions and
     * properties of its files. Read from the folder or jar [known] was loaded from. Internal
     * names are public in bytecode, so they count too, which errs on the safe side.
     */
    private fun namesBeside(known: Class<*>): Set<String> {
        val folder = known.packageName.replace('.', '/')
        val source = File(known.protectionDomain.codeSource.location.toURI())
        val files = if (source.isDirectory) {
            File(source, folder).list().orEmpty().toList()
        } else {
            ZipFile(source).use { jar ->
                jar.entries().asSequence().map { it.name }.toList()
                    .filter { it.substringBeforeLast('/', "") == folder }
                    .map { it.substringAfterLast('/') }
            }
        }
        return files
            .filter { it.endsWith(".class") && '$' !in it }
            .map { it.removeSuffix(".class") }
            .flatMap { name ->
                if (name.endsWith("Kt")) functionsOf("${known.packageName}.$name", known) else listOf(name)
            }
            .toSet()
    }

    private fun functionsOf(file: String, known: Class<*>): List<String> =
        Class.forName(file, false, known.classLoader).declaredMethods
            .filter { JavaModifier.isPublic(it.modifiers) && JavaModifier.isStatic(it.modifiers) && !it.isSynthetic }
            // `Name-hash` is how a function with an inline class in its parameters is compiled.
            .map { it.name.substringBefore('-') }
            .filter { '$' !in it }
            .map { if (PROPERTY.matches(it)) it.drop(3).replaceFirstChar(Char::lowercase) else it }

    private companion object {
        const val PACKAGE = "org.thisisthepy.compose.material3"
        val PROPERTY = Regex("get[A-Z].*")
    }
}
