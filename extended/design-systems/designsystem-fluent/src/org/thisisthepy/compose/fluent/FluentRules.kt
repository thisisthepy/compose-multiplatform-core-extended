package org.thisisthepy.compose.fluent

import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.thisisthepy.compose.designsystem.BadgePlacement
import org.thisisthepy.compose.designsystem.BadgeStyle
import org.thisisthepy.compose.designsystem.ButtonStyle
import org.thisisthepy.compose.designsystem.ButtonVariant
import org.thisisthepy.compose.designsystem.CaptionSide
import org.thisisthepy.compose.designsystem.CaptionStyle
import org.thisisthepy.compose.designsystem.CaptionTitleAlignment
import org.thisisthepy.compose.designsystem.ChipStyle
import org.thisisthepy.compose.designsystem.ChoicePresentation
import org.thisisthepy.compose.designsystem.CodeEditorStyle
import org.thisisthepy.compose.designsystem.ColorRole
import org.thisisthepy.compose.designsystem.ComponentRules
import org.thisisthepy.compose.designsystem.ContainerRole
import org.thisisthepy.compose.designsystem.ContainerStyle
import org.thisisthepy.compose.designsystem.ControlsStyle
import org.thisisthepy.compose.designsystem.DatePresentation
import org.thisisthepy.compose.designsystem.DesignTheme
import org.thisisthepy.compose.designsystem.DividerStyle
import org.thisisthepy.compose.designsystem.FieldStyle
import org.thisisthepy.compose.designsystem.FieldUnderline
import org.thisisthepy.compose.designsystem.FloatingActionForm
import org.thisisthepy.compose.designsystem.FloatingActionPlacement
import org.thisisthepy.compose.designsystem.FloatingActionStyle
import org.thisisthepy.compose.designsystem.IconRole
import org.thisisthepy.compose.designsystem.IconStyle
import org.thisisthepy.compose.designsystem.MaterialRole
import org.thisisthepy.compose.designsystem.MessagePlacement
import org.thisisthepy.compose.designsystem.MessageStyle
import org.thisisthepy.compose.designsystem.Motion
import org.thisisthepy.compose.designsystem.NavigationIndicator
import org.thisisthepy.compose.designsystem.NavigationPresentation
import org.thisisthepy.compose.designsystem.NavigationStyle
import org.thisisthepy.compose.designsystem.PLAIN_CAPTION
import org.thisisthepy.compose.designsystem.PickerRules
import org.thisisthepy.compose.designsystem.ProgressStyle
import org.thisisthepy.compose.designsystem.ShapeRole
import org.thisisthepy.compose.designsystem.SheetEdge
import org.thisisthepy.compose.designsystem.SheetStyle
import org.thisisthepy.compose.designsystem.SliderStyle
import org.thisisthepy.compose.designsystem.SpaceRole
import org.thisisthepy.compose.designsystem.SplitPaneStyle
import org.thisisthepy.compose.designsystem.SurfaceMaterial
import org.thisisthepy.compose.designsystem.TALL_CAPTION
import org.thisisthepy.compose.designsystem.TabsStyle
import org.thisisthepy.compose.designsystem.TimePresentation
import org.thisisthepy.compose.designsystem.TitleBar
import org.thisisthepy.compose.designsystem.ToggleStyle
import org.thisisthepy.compose.designsystem.TypeRole
import org.thisisthepy.compose.designsystem.WidthClass
import org.thisisthepy.compose.designsystem.defaultCodeEditorStyle
import org.thisisthepy.compose.designsystem.opaqueMaterial

/**
 * WinUI / Fluent 2 rules: elevation, button variants and motion.
 *
 * Reference: fluent2.microsoft.design, "Elevation", "Button" and "Motion duration", 2024.
 *
 * Elevation is a layer shadow with a hairline stroke, buttons are 4 dp rounded with a
 * lighter top edge, and the press is an immediate tone change with no travel.
 */
object FluentRules : ComponentRules {
    /**
     * The Windows 11 Calculator's keys are rectangles at the control corner, 4 dp, set
     * almost edge to edge. A capsule would be someone else's calculator.
     */
    override fun actionKeyShape(theme: DesignTheme): Shape = theme.shape(ShapeRole.Medium)

    override fun elevation(modifier: Modifier, elevation: Dp, shape: Shape, theme: DesignTheme, tinted: Boolean): Modifier {
        if (elevation.value <= 0f) return modifier
        // Fluent pairs every layer shadow with a thin stroke so the layer edge stays crisp.
        return modifier
            .shadow(elevation, shape, clip = false)
            .border(1.dp, theme.color(ColorRole.OutlineVariant), shape)
    }

    override fun button(variant: ButtonVariant, theme: DesignTheme): ButtonStyle {
        val outline = theme.color(ColorRole.Outline)
        val base = ButtonStyle(
            container = theme.color(ColorRole.Surface),
            pressedContainer = theme.color(ColorRole.SurfaceVariant),
            content = theme.color(ColorRole.OnSurface),
            pressedContentAlpha = 1f,
            borderWidth = 1.dp,
            borderColor = outline,
            pressedBorderColor = theme.color(ColorRole.OutlineVariant),
            // The lighter top edge every Fluent control carries.
            topHighlight = Color.White.copy(alpha = if (theme.dark) 0.08f else 0.6f),
            // Fluent corners are 4 dp, which is ShapeRole.Medium in the Fluent table.
            shape = theme.shape(ShapeRole.Medium),
            horizontalPadding = theme.space(SpaceRole.Lg),
            verticalPadding = theme.space(SpaceRole.Sm),
            minHeight = 32.dp,
            typeRole = TypeRole.BodyStrong,
            restElevation = 0.dp,
            pressedElevation = 0.dp,
            disabledAlpha = DISABLED_ALPHA,
        )
        return when (variant) {
            // Accent button.
            ButtonVariant.Filled -> base.copy(
                container = theme.color(ColorRole.Primary),
                pressedContainer = lerp(theme.color(ColorRole.Primary), Color.Black, PRESS_SHADE),
                content = theme.color(ColorRole.OnPrimary),
                borderColor = theme.color(ColorRole.Primary),
                pressedBorderColor = Color.Transparent,
                topHighlight = Color.White.copy(alpha = 0.18f),
            )

            // Standard button.
            ButtonVariant.Tonal, ButtonVariant.Operator -> base

            // Standard button with a stronger stroke.
            ButtonVariant.Outlined -> base.copy(
                container = Color.Transparent,
                borderColor = outline,
                topHighlight = null,
            )

            // Subtle button: no container until it is pressed.
            ButtonVariant.Text -> base.copy(
                container = Color.Transparent,
                borderWidth = 0.dp,
                borderColor = Color.Transparent,
                pressedBorderColor = Color.Transparent,
                topHighlight = null,
            )

            // The calculator's digit: a standard button whose fill is a step brighter than
            // the standard fill, so the digits stand out from the function keys beside
            // them. Where the standard fill is already white, it has no brighter step, and
            // the function key takes the step instead (see below).
            ButtonVariant.Neutral -> base.copy(
                container = if (theme.dark) {
                    lerp(theme.color(ColorRole.Surface), Color.White, NEUTRAL_LIFT)
                } else {
                    theme.color(ColorRole.Surface)
                },
            )

            // The calculator's function key: the standard fill, quieter than a digit. In
            // light, where a digit cannot be brighter than a white standard fill, this one
            // settles a step towards the page instead, which is the secondary control fill
            // the Windows 11 calculator uses there.
            ButtonVariant.NeutralSecondary -> base.copy(
                container = if (theme.dark) {
                    theme.color(ColorRole.Surface)
                } else {
                    lerp(theme.color(ColorRole.Surface), theme.color(ColorRole.Background), NEUTRAL_SETTLE)
                },
            )
        }
    }

    /**
     * Fluent containers: a layer is a surface with a hairline stroke, and anything that
     * floats over the page carries both the stroke and a layer shadow.
     */
    override fun container(role: ContainerRole, theme: DesignTheme): ContainerStyle {
        val stroke = theme.color(ColorRole.OutlineVariant)
        val base = ContainerStyle(
            container = theme.color(ColorRole.Surface),
            content = theme.color(ColorRole.OnSurface),
            shape = theme.shape(ShapeRole.Medium),
            elevation = 0.dp,
            borderWidth = 0.dp,
            borderColor = Color.Transparent,
            horizontalPadding = theme.space(SpaceRole.Md),
            verticalPadding = theme.space(SpaceRole.Md),
            separator = null,
            scrim = Color.Transparent,
            typeRole = TypeRole.Body,
        )
        return when (role) {
            ContainerRole.Card -> base.copy(
                elevation = 2.dp,
                borderWidth = 1.dp,
                borderColor = stroke,
            )

            // A `Surface` is a panel: a layer raised off the page, holding the page's own
            // reading ink. That is `SurfaceContainer`, not `Surface`. `Surface` is the base
            // reading colour, and Material 3 gives it the same value as `Background` on
            // purpose, so a panel painted with it was drawn full size, in the right colour,
            // and could not be seen against the page it sat on.
            ContainerRole.Surface -> base.copy(container = theme.color(ColorRole.SurfaceContainer))

            // A command bar: flat, tight, and ruled off from the content below it.
            ContainerRole.TopAppBar -> base.copy(
                shape = theme.shape(ShapeRole.None),
                verticalPadding = theme.space(SpaceRole.Xs),
                separator = stroke,
                typeRole = TypeRole.BodyStrong,
            )

            ContainerRole.Dialog -> base.copy(
                elevation = 8.dp,
                borderWidth = 1.dp,
                borderColor = stroke,
                horizontalPadding = theme.space(SpaceRole.Lg),
                verticalPadding = theme.space(SpaceRole.Lg),
                scrim = Color.Black.copy(alpha = SCRIM_ALPHA),
            )

            // A flyout.
            ContainerRole.Menu -> base.copy(
                elevation = 8.dp,
                borderWidth = 1.dp,
                borderColor = stroke,
                horizontalPadding = 0.dp,
                verticalPadding = theme.space(SpaceRole.Xs),
            )

            ContainerRole.Tooltip -> base.copy(
                container = theme.color(ColorRole.SurfaceVariant),
                content = theme.color(ColorRole.OnSurfaceVariant),
                shape = theme.shape(ShapeRole.Small),
                borderWidth = 1.dp,
                borderColor = stroke,
                horizontalPadding = theme.space(SpaceRole.Sm),
                verticalPadding = theme.space(SpaceRole.Xs),
                elevation = 4.dp,
                typeRole = TypeRole.Caption,
            )
        }
    }

    /** A pivot: a short rounded bar centred under the selected header. */
    override fun tabs(theme: DesignTheme): TabsStyle = TabsStyle(
        container = theme.color(ColorRole.Surface),
        shape = theme.shape(ShapeRole.None),
        selectedContent = theme.color(ColorRole.OnSurface),
        unselectedContent = theme.color(ColorRole.OnSurfaceVariant),
        selectedContainer = Color.Transparent,
        selectedShape = theme.shape(ShapeRole.None),
        indicator = theme.color(ColorRole.Primary),
        indicatorHeight = 3.dp,
        indicatorShape = theme.shape(ShapeRole.Full),
        indicatorFillsTab = false,
        horizontalPadding = theme.space(SpaceRole.Md),
        verticalPadding = theme.space(SpaceRole.Sm),
        typeRole = TypeRole.Subtitle,
    )

    /**
     * Fluent controls: everything is stroked. A checkbox is a 20 dp box with a hairline,
     * a radio button is a ring the dot sits inside, the toggle is short and narrow, and
     * the slider's thumb is a ring rather than a disc.
     */
    override fun controls(theme: DesignTheme): ControlsStyle {
        val outline = theme.color(ColorRole.Outline)
        val primary = theme.color(ColorRole.Primary)
        val onPrimary = theme.color(ColorRole.OnPrimary)
        return ControlsStyle(
            checkbox = ToggleStyle(
                size = 20.dp,
                container = Color.Transparent,
                containerChecked = primary,
                mark = onPrimary,
                markUnchecked = Color.Transparent,
                border = outline,
                borderWidth = 1.dp,
                shape = theme.shape(ShapeRole.Small),
                thumbSize = 0.dp,
                trackWidth = 0.dp,
                trackHeight = 0.dp,
                disabledAlpha = DISABLED_ALPHA,
            ),
            radioButton = ToggleStyle(
                size = 20.dp,
                container = Color.Transparent,
                containerChecked = Color.Transparent,
                mark = primary,
                markUnchecked = Color.Transparent,
                border = outline,
                borderWidth = 1.dp,
                shape = theme.shape(ShapeRole.Full),
                thumbSize = 10.dp,
                trackWidth = 0.dp,
                trackHeight = 0.dp,
                disabledAlpha = DISABLED_ALPHA,
            ),
            // 40 by 20 with a small thumb: the shortest toggle of the three.
            switch = ToggleStyle(
                size = 20.dp,
                container = Color.Transparent,
                containerChecked = primary,
                mark = onPrimary,
                markUnchecked = theme.color(ColorRole.OnSurfaceVariant),
                border = outline,
                borderWidth = 1.dp,
                shape = theme.shape(ShapeRole.Full),
                thumbSize = 12.dp,
                trackWidth = 40.dp,
                trackHeight = 20.dp,
                disabledAlpha = DISABLED_ALPHA,
            ),
            slider = SliderStyle(
                trackHeight = 4.dp,
                track = theme.color(ColorRole.OutlineVariant),
                activeTrack = primary,
                // The ring: a surface-filled thumb with a thick accent stroke.
                thumbSize = 20.dp,
                thumb = theme.color(ColorRole.Surface),
                thumbBorder = primary,
                thumbBorderWidth = 4.dp,
                tick = null,
            ),
            progress = ProgressStyle(
                thickness = 3.dp,
                track = theme.color(ColorRole.OutlineVariant),
                indicator = primary,
                diameter = 32.dp,
                // Fluent's bars end square, which is part of why they read as crisper.
                rounded = false,
                periodMillis = 800,
            ),
            divider = DividerStyle(
                thickness = 1.dp,
                color = theme.color(ColorRole.OutlineVariant),
                inset = 0.dp,
            ),
        )
    }

    /**
     * A grey rectangle that stays grey, with a bottom line that goes accent.
     *
     * Both, which is the thing that makes a WinUI field a WinUI field: the box marks where
     * you may type and the line underneath marks that you are typing. A system with one
     * field colour for the two states would have to pick one of them.
     */
    override fun field(theme: DesignTheme): FieldStyle = FieldStyle(
        container = theme.color(ColorRole.Surface),
        containerFocused = theme.color(ColorRole.Surface),
        border = theme.color(ColorRole.Outline),
        borderFocused = theme.color(ColorRole.Outline),
        borderWidth = 1.dp,
        borderWidthFocused = 1.dp,
        underline = FieldUnderline(
            color = theme.color(ColorRole.Outline),
            focusedColor = theme.color(ColorRole.Primary),
            width = 1.dp,
            focusedWidth = 2.dp,
        ),
        shape = theme.shape(ShapeRole.Medium),
        horizontalPadding = theme.space(SpaceRole.Md),
        verticalPadding = theme.space(SpaceRole.Sm),
        cursor = theme.color(ColorRole.Primary),
        minHeight = 32.dp,
    )

    /**
     * Fluent icon metrics: a 20 dp grid, a 1.5 dp stroke and square ends, which is what
     * keeps a command bar's icons reading as one set with its text.
     */
    override fun icon(role: IconRole, theme: DesignTheme): IconStyle = IconStyle(
        size = 20.dp,
        strokeWidth = 1.5.dp,
        cap = StrokeCap.Square,
        join = StrokeJoin.Bevel,
    )

    /** A calendar flyout, a stepped field for the time, and a combo box for a list. */
    override val pickers: PickerRules = PickerRules(
        date = DatePresentation.CalendarFlyout,
        time = TimePresentation.Stepper,
        choice = ChoicePresentation.ComboBox,
    )

    /**
     * Acrylic, which is Fluent's own translucency and not a borrowed one.
     *
     * Windows has had this since Fluent 1 and it is nothing like Apple's: a lighter tint,
     * a shorter blur, and a single hairline along the top rather than a lit rim all the
     * way round. Answering with a flat fill here would have been the easy reading and the
     * wrong one, and it showed: it put Fluent on exactly the pixels GNOME paints.
     */
    override fun material(role: MaterialRole, theme: DesignTheme): SurfaceMaterial {
        val surface = theme.color(ColorRole.Surface)
        val alpha = when (role) {
            MaterialRole.Thin -> 0.60f
            MaterialRole.Regular -> 0.72f
            MaterialRole.Thick -> 0.84f
            MaterialRole.Chrome -> 0.92f
        }
        return SurfaceMaterial.Glass(
            tint = surface,
            tintAlpha = alpha,
            blurRadius = when (role) {
                MaterialRole.Thin -> 12.dp
                MaterialRole.Regular -> 20.dp
                MaterialRole.Thick -> 28.dp
                MaterialRole.Chrome -> 34.dp
            },
            // One hairline along the top edge. Acrylic is a sheet laid on the window, and
            // a sheet has a thickness you see at its edge and nowhere else.
            highlight = if (theme.dark) {
                Color.White.copy(alpha = 0.10f)
            } else {
                Color.White.copy(alpha = 0.55f)
            },
            shade = Color.Black.copy(alpha = if (theme.dark) 0.24f else 0.06f),
            fallback = opaqueMaterial(role, theme),
        )
    }

    override val motion: Motion = Motion(
        // Fluent's "ultra fast" duration: the press reads as instant.
        pressMillis = 50,
        releaseMillis = 100,
        easing = LinearEasing,
        tooltipDelayMillis = 300,
        // The shortest set here. Fluent's guidance is that a transition should be over
        // before it is noticed.
        quickMillis = 100,
        standardMillis = 200,
        slowMillis = 300,
        emphasizedMillis = 250,
    )


    /**
     * One `NavigationView`, in its three display modes: minimal at the bottom, compact as a
     * narrow rail, expanded as a pane of labelled rows.
     *
     * Fluent marks the selection with a short bar along the leading edge of the row rather
     * than a fill, and the pane is ruled off from the content.
     */
    override fun navigation(widthClass: WidthClass, theme: DesignTheme): NavigationStyle =
        NavigationStyle(
            presentation = when (widthClass) {
                WidthClass.Compact -> NavigationPresentation.Bar
                WidthClass.Medium -> NavigationPresentation.Rail
                WidthClass.Expanded -> NavigationPresentation.Drawer
            },
            container = theme.color(ColorRole.SurfaceContainer),
            content = theme.color(ColorRole.OnSurfaceVariant),
            selectedContent = theme.color(ColorRole.OnSurface),
            indicator = theme.color(ColorRole.Primary),
            indicatorShape = theme.shape(ShapeRole.Full),
            indicatorKind = NavigationIndicator.LeadingEdgeBar,
            separator = theme.color(ColorRole.OutlineVariant),
            // The selected row is marked by a bar at its edge rather than a fill, so its
            // count reads in the same secondary ink as any other row's.
            countContent = theme.color(ColorRole.OnSurfaceVariant),
            selectedCountContent = theme.color(ColorRole.OnSurfaceVariant),
            barHeight = 56.dp,
            railWidth = 48.dp,
            drawerWidth = 320.dp,
            itemSpacing = theme.space(SpaceRole.Xs),
            itemPadding = theme.space(SpaceRole.Sm),
            // A compact rail is icons only: Fluent puts the label in the flyout instead.
            labelInRail = false,
            typeRole = TypeRole.Body,
        )

    /** A layer, so the sheet carries the stroke every Fluent layer carries. */
    override fun sheet(widthClass: WidthClass, theme: DesignTheme): SheetStyle = SheetStyle(
        edge = if (widthClass == WidthClass.Compact) SheetEdge.Bottom else SheetEdge.End,
        container = theme.color(ColorRole.SurfaceContainer),
        content = theme.color(ColorRole.OnSurface),
        shape = theme.shape(ShapeRole.Medium),
        elevation = 8.dp,
        scrim = Color.Black.copy(alpha = SCRIM_ALPHA),
        // Fluent's sheets are not dragged about, so there is no grabber to draw.
        handle = null,
        widthFraction = 0.36f,
        heightFraction = 0.5f,
        padding = theme.space(SpaceRole.Lg),
        borderWidth = 1.dp,
        borderColor = theme.color(ColorRole.OutlineVariant),
    )

    /** A teaching tip: a stroked layer in the corner the notifications come from. */
    /**
     * Fluent's `CounterBadge`: a round counter over the top end corner whose overflow count
     * is 99, so anything larger reads `99+`. It is larger than Material's and carries a
     * semibold figure.
     */
    override fun badge(theme: DesignTheme): BadgeStyle = BadgeStyle(
        placement = BadgePlacement.Overlap,
        maxCount = 99,
        height = 20.dp,
        dotSize = 8.dp,
        horizontalPadding = 6.dp,
        shape = theme.shape(ShapeRole.Full),
        labelSize = 12.sp,
        labelWeight = FontWeight.SemiBold,
        offsetX = (-4).dp,
        offsetY = 4.dp,
        ringWidth = 0.dp,
        ring = Color.Transparent,
        gap = theme.space(SpaceRole.Sm),
    )

    /**
     * WinUI's `SplitView` pane, which opens at 320: a one pixel stroke in the divider colour
     * and an eight pixel strip to take it by.
     */
    override fun splitPane(widthClass: WidthClass, theme: DesignTheme): SplitPaneStyle =
        super.splitPane(widthClass, theme).copy(
            defaultWidth = 320.dp,
            minWidth = 200.dp,
            maxWidth = 480.dp,
            lineColor = theme.color(ColorRole.OutlineVariant),
            sideBackground = theme.color(ColorRole.Background),
        )

    /**
     * The editor VS Code draws: no fill behind the current line but a thin frame round it,
     * the gutter the same surface as the text, a squiggle for every severity but a hint,
     * which is three dots, and a suggestion at half strength.
     */
    override fun codeEditor(theme: DesignTheme): CodeEditorStyle =
        defaultCodeEditorStyle(theme).copy(
            currentLine = Color.Transparent,
            currentLineBorder = theme.color(ColorRole.OutlineVariant),
            lineNumber = theme.color(ColorRole.OnSurfaceVariant).copy(alpha = 0.8f),
            gutterPadding = 16.dp,
            textInset = 12.dp,
        )

    override fun message(theme: DesignTheme): MessageStyle = MessageStyle(
        container = theme.color(ColorRole.SurfaceContainer),
        content = theme.color(ColorRole.OnSurface),
        actionContent = theme.color(ColorRole.Primary),
        shape = theme.shape(ShapeRole.Medium),
        elevation = 8.dp,
        placement = MessagePlacement.TopEnd,
        horizontalPadding = theme.space(SpaceRole.Md),
        verticalPadding = theme.space(SpaceRole.Sm),
        inset = theme.space(SpaceRole.Md),
        shortMillis = 4_000,
        longMillis = 9_000,
        borderWidth = 1.dp,
        borderColor = theme.color(ColorRole.OutlineVariant),
        typeRole = TypeRole.Body,
    )

    /**
     * Windows 11's caption: three wide rectangles at the trailing edge, with the close
     * zone turning the platform's own red.
     *
     * 46 by 32 is the Windows caption button, and its width is the point: the hover zone
     * is half as wide again as it is tall, which is why a Windows caption reads as three
     * bands rather than three buttons. The red under close is the system value rather
     * than this palette's error colour, because it is the same red on every Windows
     * window whatever an application's accent is.
     */
    override fun caption(theme: DesignTheme, titleBar: TitleBar): CaptionStyle = CaptionStyle(
        side = CaptionSide.End,
        buttonWidth = 46.dp,
        buttonHeight = 32.dp,
        shape = theme.shape(ShapeRole.None),
        minimiseContainer = Color.Transparent,
        maximiseContainer = Color.Transparent,
        closeContainer = Color.Transparent,
        hover = theme.color(ColorRole.SurfaceVariant),
        closeHover = WINDOWS_CLOSE_RED,
        glyph = theme.color(ColorRole.OnSurface),
        closeHoverGlyph = Color.White,
        // Windows 11 darkens a held button a step past its hover, and draws a held close
        // in the same red at 90%. Taken from the surface colour so dark and light both work.
        pressed = theme.color(ColorRole.OnSurface).copy(alpha = PRESS_SHADE),
        closePressed = WINDOWS_CLOSE_RED.copy(alpha = 0.9f),
        glyphStroke = 1.dp,
        glyphAtRest = true,
        spacing = 0.dp,
        edgePadding = 0.dp,
        titleAlignment = CaptionTitleAlignment.Start,
        // The window's outline belongs to the compositor here and the buttons are drawn at
        // the end this platform puts them, so there is no corner to come in from. What the
        // mode chooses is how tall the caption is.
        buttonsAtTop = true,
        height = if (titleBar == TitleBar.Normal) TALL_CAPTION else PLAIN_CAPTION,
    )

    /** The red Windows puts under a close button, on every window and every accent. */
    private val WINDOWS_CLOSE_RED = Color(0xFFC42B1C)

    private const val SCRIM_ALPHA = 0.3f
    private const val DISABLED_ALPHA = 0.38f
    private const val PRESS_SHADE = 0.12f

    /** How far a digit key's fill is lifted towards white above the standard fill in dark. */
    private const val NEUTRAL_LIFT = 0.06f

    /** How far a function key's fill settles from a white standard fill towards the page. */
    private const val NEUTRAL_SETTLE = 0.5f

    /**
     * A tag button: a shallow 4dp corner with the control stroke, which fills with the
     * accent when chosen, as a Fluent toggle button does when it is checked.
     */
    override fun chip(theme: DesignTheme): ChipStyle = ChipStyle(
        container = theme.color(ColorRole.Surface),
        selectedContainer = theme.color(ColorRole.Primary),
        content = theme.color(ColorRole.OnSurface),
        selectedContent = theme.color(ColorRole.OnPrimary),
        borderWidth = 1.dp,
        borderColor = theme.color(ColorRole.OutlineVariant),
        selectedBorderColor = Color.Transparent,
        shape = theme.shape(ShapeRole.Small),
        height = 28.dp,
        horizontalPadding = theme.space(SpaceRole.Sm) + 4.dp,
        iconGap = 6.dp,
        typeRole = TypeRole.Label,
        leadingCheck = false,
        pressedAlpha = 0.8f,
        disabledAlpha = 0.36f,
    )

    /**
     * The primary command: an accent button carrying the glyph and the label, at the head
     * of the command bar. Fluent marks the one action with the accent, not with height.
     */
    override fun floatingAction(widthClass: WidthClass, theme: DesignTheme): FloatingActionStyle =
        FloatingActionStyle(
            placement = FloatingActionPlacement.BarStart,
            form = FloatingActionForm.Labelled,
            container = theme.color(ColorRole.Primary),
            content = theme.color(ColorRole.OnPrimary),
            shape = theme.shape(ShapeRole.Small),
            size = 32.dp,
            horizontalPadding = theme.space(SpaceRole.Md),
            elevation = 0.dp,
            borderWidth = 0.dp,
            borderColor = Color.Transparent,
            typeRole = TypeRole.Label,
            inset = theme.space(SpaceRole.Sm),
            pressedAlpha = 0.85f,
        )
}
