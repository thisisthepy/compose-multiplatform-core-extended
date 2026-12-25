package check

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.ColorAlphaType

/**
 * skia's types in code shared by the desktop and the native targets, through Compose alone.
 * They resolve only when every target's Compose modules name one skiko module (#436).
 */
fun isOpaque(image: ImageBitmap): Boolean = image.asSkiaBitmap().alphaType == ColorAlphaType.OPAQUE
