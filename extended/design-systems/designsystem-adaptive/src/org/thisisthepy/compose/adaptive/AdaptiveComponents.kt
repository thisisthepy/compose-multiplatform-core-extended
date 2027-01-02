package org.thisisthepy.compose.adaptive

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.thisisthepy.compose.designsystem.ButtonVariant
import org.thisisthepy.compose.designsystem.ColorRole
import org.thisisthepy.compose.designsystem.LocalDesignTheme
import org.thisisthepy.compose.designsystem.ShapeRole
import org.thisisthepy.compose.designsystem.TypeRole
import org.thisisthepy.compose.material3.Material3Rules
import org.thisisthepy.compose.material3.MaterialButton

/**
 * Neutral button that delegates to the active Layer 1 design system installed by [AdaptiveTheme].
 */
@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ButtonVariant = ButtonVariant.Filled,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val theme = LocalDesignTheme.current
    if (theme.rules === Material3Rules) {
        MaterialButton(
            variant = variant,
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            content = content,
        )
        return
    }
    val style = theme.rules.button(variant, theme)
    val outline = if (style.borderWidth > 0.dp) {
        Modifier.border(BorderStroke(style.borderWidth, style.borderColor), style.shape)
    } else {
        Modifier
    }
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else style.disabledAlpha)
            .clip(style.shape)
            .background(style.container, style.shape)
            .then(outline)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = style.minHeight)
            .padding(horizontal = style.horizontalPadding, vertical = style.verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** Neutral text styled by the active Layer 1 design system's [TypeRole] and [ColorRole]. */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    typeRole: TypeRole = TypeRole.Body,
    colorRole: ColorRole = ColorRole.OnSurface,
) {
    val theme = LocalDesignTheme.current
    val style = theme.textStyle(typeRole).copy(color = theme.color(colorRole))
    BasicText(text = text, modifier = modifier, style = style)
}

/** Neutral surface painted with the active Layer 1 design system's colour and shape roles. */
@Composable
fun Surface(
    modifier: Modifier = Modifier,
    colorRole: ColorRole = ColorRole.Surface,
    shapeRole: ShapeRole = ShapeRole.Medium,
    content: @Composable BoxScope.() -> Unit,
) {
    val theme = LocalDesignTheme.current
    val shape = theme.shape(shapeRole)
    Box(
        modifier = modifier
            .clip(shape)
            .background(theme.color(colorRole), shape),
        content = content,
    )
}

/** Neutral line across a column, using the active Layer 1 design system's thickness and outline colour. */
@Composable
fun HorizontalDivider(
    modifier: Modifier = Modifier,
    thickness: Dp? = null,
    color: Color? = null,
) {
    val style = dividerStyle()
    Box(modifier.fillMaxWidth().height(thickness ?: style.thickness).background(color ?: style.color))
}

/** Neutral line down a row, using the active Layer 1 design system's thickness and outline colour. */
@Composable
fun VerticalDivider(
    modifier: Modifier = Modifier,
    thickness: Dp? = null,
    color: Color? = null,
) {
    val style = dividerStyle()
    Box(modifier.fillMaxHeight().width(thickness ?: style.thickness).background(color ?: style.color))
}

@Composable
private fun dividerStyle() = with(LocalDesignTheme.current) { rules.controls(this).divider }
