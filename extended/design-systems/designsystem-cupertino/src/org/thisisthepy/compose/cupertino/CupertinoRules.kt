package org.thisisthepy.compose.cupertino

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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
import org.thisisthepy.compose.designsystem.FloatingActionForm
import org.thisisthepy.compose.designsystem.FloatingActionPlacement
import org.thisisthepy.compose.designsystem.FloatingActionStyle
import org.thisisthepy.compose.designsystem.HostPlatform
import org.thisisthepy.compose.designsystem.IconRole
import org.thisisthepy.compose.designsystem.IconStyle
import org.thisisthepy.compose.designsystem.MaterialRole
import org.thisisthepy.compose.designsystem.MessagePlacement
import org.thisisthepy.compose.designsystem.MessageStyle
import org.thisisthepy.compose.designsystem.Motion
import org.thisisthepy.compose.designsystem.NavigationExtent
import org.thisisthepy.compose.designsystem.NavigationIndicator
import org.thisisthepy.compose.designsystem.NavigationPresentation
import org.thisisthepy.compose.designsystem.NavigationStyle
import org.thisisthepy.compose.designsystem.PickerRules
import org.thisisthepy.compose.designsystem.ProgressStyle
import org.thisisthepy.compose.designsystem.ShapeRole
import org.thisisthepy.compose.designsystem.SheetEdge
import org.thisisthepy.compose.designsystem.SheetStyle
import org.thisisthepy.compose.designsystem.SliderStyle
import org.thisisthepy.compose.designsystem.SpaceRole
import org.thisisthepy.compose.designsystem.SplitPaneStyle
import org.thisisthepy.compose.designsystem.SurfaceMaterial
import org.thisisthepy.compose.designsystem.TabsStyle
import org.thisisthepy.compose.designsystem.TimePresentation
import org.thisisthepy.compose.designsystem.TitleBar
import org.thisisthepy.compose.designsystem.ToggleStyle
import org.thisisthepy.compose.designsystem.TypeRole
import org.thisisthepy.compose.designsystem.WidthClass
import org.thisisthepy.compose.liquidglass.GlassProminence
import org.thisisthepy.compose.liquidglass.LiquidGlass
import org.thisisthepy.compose.liquidglass.TRAFFIC_AMBER
import org.thisisthepy.compose.liquidglass.TRAFFIC_GREEN
import org.thisisthepy.compose.liquidglass.TRAFFIC_RED
import org.thisisthepy.compose.liquidglass.appleCodeEditorStyle

/**
 * Cupertino rules: elevation, button variants and motion.
 *
 * Reference: Apple Human Interface Guidelines, "Materials", "Buttons" and "Motion", 2024.
 *
 * Shadows are wide and faint rather than layered, the emphasised button is flat with no
 * shadow at all, and the press feedback is a dim, not a ripple.
 */
object CupertinoRules : ComponentRules {
    /**
     * Apple's Calculator keys are circles, half the short side in radius, rather than the
     * continuous rounded rectangle a button on a page is.
     */
    override fun actionKeyShape(theme: DesignTheme): Shape = theme.shape(ShapeRole.Full)

    override fun elevation(modifier: Modifier, elevation: Dp, shape: Shape, theme: DesignTheme, tinted: Boolean): Modifier {
        if (elevation.value <= 0f) return modifier
        // One soft shadow spread over roughly twice the requested height, at a low alpha.
        return modifier.shadow(
            elevation = elevation * SPREAD,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = AMBIENT_ALPHA),
            spotColor = Color.Black.copy(alpha = SPOT_ALPHA),
        )
    }

    override fun button(variant: ButtonVariant, theme: DesignTheme): ButtonStyle {
        val base = ButtonStyle(
            container = Color.Transparent,
            pressedContainer = Color.Transparent,
            content = theme.color(ColorRole.Primary),
            // HIG presses dim the whole control instead of layering a colour on it.
            pressedContentAlpha = PRESSED_ALPHA,
            borderWidth = 0.dp,
            borderColor = Color.Transparent,
            pressedBorderColor = Color.Transparent,
            topHighlight = null,
            shape = theme.shape(ShapeRole.Medium),
            horizontalPadding = theme.space(SpaceRole.Md),
            verticalPadding = theme.space(SpaceRole.Sm),
            minHeight = 34.dp,
            typeRole = TypeRole.BodyStrong,
            // Apple's buttons never cast a shadow, pressed or not.
            restElevation = 0.dp,
            pressedElevation = 0.dp,
            disabledAlpha = DISABLED_ALPHA,
        )
        return when (variant) {
            ButtonVariant.Filled, ButtonVariant.Operator -> base.copy(
                container = theme.color(ColorRole.Primary),
                pressedContainer = theme.color(ColorRole.Primary).copy(alpha = PRESSED_ALPHA),
                content = theme.color(ColorRole.OnPrimary),
            )

            ButtonVariant.Tonal -> base.copy(
                container = theme.color(ColorRole.SurfaceVariant),
                pressedContainer = theme.color(ColorRole.OutlineVariant),
                content = theme.color(ColorRole.Primary),
            )

            ButtonVariant.Outlined -> base.copy(
                pressedContainer = theme.color(ColorRole.SurfaceVariant),
                borderWidth = 1.dp,
                borderColor = theme.color(ColorRole.Outline),
                pressedBorderColor = theme.color(ColorRole.Outline),
            )

            // A plain button: content colour only, no container even when pressed.
            ButtonVariant.Text -> base

            // Calculator keys: grey without a trace of the accent. The fill is black or
            // white at low opacity, the way the system's own fill colours are, so the key
            // stays a step off whatever it sits on. The second tier is the same fill one
            // step deeper, which is lighter than a digit in dark and darker in light.
            ButtonVariant.Neutral -> base.copy(
                container = neutralFill(theme.dark, NEUTRAL_ALPHA),
                pressedContainer = neutralFill(theme.dark, NEUTRAL_PRESSED_ALPHA),
                content = theme.color(ColorRole.OnSurface),
            )

            ButtonVariant.NeutralSecondary -> base.copy(
                container = neutralFill(theme.dark, NEUTRAL_SECONDARY_ALPHA),
                pressedContainer = neutralFill(theme.dark, NEUTRAL_SECONDARY_PRESSED_ALPHA),
                content = theme.color(ColorRole.OnSurface),
            )
        }
    }

    /** Black at [alpha] in light, white at [alpha] in dark. */
    private fun neutralFill(dark: Boolean, alpha: Float): Color =
        if (dark) Color.White.copy(alpha = alpha) else Color.Black.copy(alpha = alpha)

    /**
     * HIG containers: grouped content sits on a slightly different surface rather than
     * casting a shadow, bars are separated by a hairline, and only what floats over the
     * screen is raised at all.
     */
    override fun container(role: ContainerRole, theme: DesignTheme): ContainerStyle {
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
            // A grouped box: no shadow, just a different surface and a generous corner.
            ContainerRole.Card -> base.copy(
                container = theme.color(ColorRole.SurfaceVariant),
                shape = theme.shape(ShapeRole.Large),
            )

            // A `Surface` is a panel: a layer raised off the page, holding the page's own
            // reading ink. That is `SurfaceContainer`, not `Surface`. `Surface` is the base
            // reading colour, and Material 3 gives it the same value as `Background` on
            // purpose, so a panel painted with it was drawn full size, in the right colour,
            // and could not be seen against the page it sat on.
            ContainerRole.Surface -> base.copy(container = theme.color(ColorRole.SurfaceContainer))

            // A navigation bar is flush with the content and divided by a hairline.
            ContainerRole.TopAppBar -> base.copy(
                shape = theme.shape(ShapeRole.None),
                verticalPadding = theme.space(SpaceRole.Sm),
                separator = theme.color(ColorRole.OutlineVariant),
                typeRole = TypeRole.BodyStrong,
            )

            // An alert: centred, heavily rounded, over a dimmed screen.
            ContainerRole.Dialog -> base.copy(
                shape = theme.shape(ShapeRole.Large),
                horizontalPadding = theme.space(SpaceRole.Lg),
                verticalPadding = theme.space(SpaceRole.Lg),
                scrim = Color.Black.copy(alpha = SCRIM_ALPHA),
            )

            ContainerRole.Menu -> base.copy(
                elevation = 2.dp,
                horizontalPadding = 0.dp,
                verticalPadding = theme.space(SpaceRole.Xs),
                borderWidth = 1.dp,
                borderColor = theme.color(ColorRole.OutlineVariant),
            )

            // A help tag: a light chip with a hairline, not an inverted one.
            ContainerRole.Tooltip -> base.copy(
                shape = theme.shape(ShapeRole.Small),
                borderWidth = 1.dp,
                borderColor = theme.color(ColorRole.OutlineVariant),
                horizontalPadding = theme.space(SpaceRole.Sm),
                verticalPadding = theme.space(SpaceRole.Xs),
                typeRole = TypeRole.Caption,
            )
        }
    }

    /** A segmented control: the selection is a filled segment inside a track. */
    override fun tabs(theme: DesignTheme): TabsStyle = TabsStyle(
        container = theme.color(ColorRole.SurfaceVariant),
        shape = theme.shape(ShapeRole.Medium),
        selectedContent = theme.color(ColorRole.OnSurface),
        unselectedContent = theme.color(ColorRole.OnSurfaceVariant),
        selectedContainer = theme.color(ColorRole.Surface),
        selectedShape = theme.shape(ShapeRole.Small),
        indicator = Color.Transparent,
        indicatorHeight = 0.dp,
        indicatorShape = theme.shape(ShapeRole.None),
        indicatorFillsTab = true,
        horizontalPadding = theme.space(SpaceRole.Md),
        verticalPadding = theme.space(SpaceRole.Xs),
        typeRole = TypeRole.Body,
    )

    /**
     * HIG controls: the checkmark sits in a filled circle rather than a square, the
     * switch is a tall capsule with a pale thumb that nearly fills it, and a slider shows
     * no tick marks, because a stepped iOS slider still reads as continuous.
     */
    override fun controls(theme: DesignTheme): ControlsStyle {
        val primary = theme.color(ColorRole.Primary)
        val surface = theme.color(ColorRole.Surface)
        return ControlsStyle(
            // A circle, not a box, which is the clearest difference from Material here.
            checkbox = ToggleStyle(
                size = 22.dp,
                container = Color.Transparent,
                containerChecked = primary,
                mark = theme.color(ColorRole.OnPrimary),
                markUnchecked = Color.Transparent,
                border = theme.color(ColorRole.Outline),
                borderWidth = 1.5.dp,
                shape = theme.shape(ShapeRole.Full),
                thumbSize = 0.dp,
                trackWidth = 0.dp,
                trackHeight = 0.dp,
                disabledAlpha = DISABLED_ALPHA,
            ),
            radioButton = ToggleStyle(
                size = 22.dp,
                container = Color.Transparent,
                containerChecked = primary,
                mark = theme.color(ColorRole.OnPrimary),
                markUnchecked = Color.Transparent,
                border = theme.color(ColorRole.Outline),
                borderWidth = 1.5.dp,
                shape = theme.shape(ShapeRole.Full),
                thumbSize = 8.dp,
                trackWidth = 0.dp,
                trackHeight = 0.dp,
                disabledAlpha = DISABLED_ALPHA,
            ),
            // 51 by 31, the proportions Apple's switch has always had.
            switch = ToggleStyle(
                size = 31.dp,
                container = theme.color(ColorRole.SurfaceVariant),
                containerChecked = primary,
                mark = surface,
                markUnchecked = surface,
                border = Color.Transparent,
                borderWidth = 0.dp,
                shape = theme.shape(ShapeRole.Full),
                thumbSize = 27.dp,
                trackWidth = 51.dp,
                trackHeight = 31.dp,
                disabledAlpha = DISABLED_ALPHA,
            ),
            slider = SliderStyle(
                trackHeight = 4.dp,
                track = theme.color(ColorRole.OutlineVariant),
                activeTrack = primary,
                // A large pale thumb that sits over the track rather than in it.
                thumbSize = 28.dp,
                thumb = surface,
                thumbBorder = theme.color(ColorRole.OutlineVariant),
                thumbBorderWidth = 0.5.dp,
                tick = null,
            ),
            progress = ProgressStyle(
                thickness = 3.dp,
                track = theme.color(ColorRole.OutlineVariant),
                indicator = primary,
                diameter = 20.dp,
                rounded = true,
                periodMillis = 1_000,
            ),
            // A hairline held back from the leading edge, the way a grouped list rules
            // between its rows.
            divider = DividerStyle(
                thickness = 0.5.dp,
                color = theme.color(ColorRole.OutlineVariant),
                inset = 16.dp,
            ),
        )
    }

    /**
     * A rounded box with a hairline, and the focus ring macOS puts around whatever the
     * caret is in.
     *
     * The ring is the accent at three times the resting width rather than a recoloured
     * hairline, because on Apple's desktop it reads as something laid around the field
     * rather than as the field's own edge changing colour. Short: a HIG field is the
     * least tall of the six.
     */
    override fun field(theme: DesignTheme): FieldStyle = FieldStyle(
        container = theme.color(ColorRole.Surface),
        containerFocused = theme.color(ColorRole.Surface),
        border = theme.color(ColorRole.Outline),
        borderFocused = theme.color(ColorRole.Primary),
        borderWidth = 1.dp,
        borderWidthFocused = 3.dp,
        underline = null,
        shape = theme.shape(ShapeRole.Small),
        horizontalPadding = theme.space(SpaceRole.Sm),
        verticalPadding = theme.space(SpaceRole.Xs),
        cursor = theme.color(ColorRole.Primary),
        minHeight = 30.dp,
    )

    /**
     * SF Symbols metrics: a lighter stroke on a 22 dp grid, with rounded ends and joins.
     * The rounded terminal is the single thing that reads most as Apple's icon set.
     */
    override fun icon(role: IconRole, theme: DesignTheme): IconStyle = IconStyle(
        size = 22.dp,
        strokeWidth = 1.75.dp,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )

    /** Wheels throughout: a date, a time and a list are all spun to the value. */
    override val pickers: PickerRules = PickerRules(
        date = DatePresentation.Wheel,
        time = TimePresentation.Wheel,
        choice = ChoicePresentation.Wheel,
    )

    /**
     * The blur materials iOS had before glass. Thin and regular let a good deal of the
     * backdrop through; a chrome bar has to win against whatever is scrolling under it.
     */
    override fun material(role: MaterialRole, theme: DesignTheme): SurfaceMaterial {
        val prominence = when (role) {
            MaterialRole.Thin, MaterialRole.Regular -> GlassProminence.Clear
            MaterialRole.Thick, MaterialRole.Chrome -> GlassProminence.Regular
        }
        val glass = LiquidGlass.material(
            dark = theme.dark,
            prominence = prominence,
            backdrop = theme.color(ColorRole.Surface),
            content = theme.color(ColorRole.OnSurface),
        )
        // Shorter radii than the glass system uses. A pre-26 blur is a frosted pane, not
        // a lens, and it does not bend what is behind it.
        return glass.copy(
            blurRadius = when (role) {
                MaterialRole.Thin -> 8.dp
                MaterialRole.Regular -> 14.dp
                MaterialRole.Thick -> 20.dp
                MaterialRole.Chrome -> 24.dp
            },
        )
    }

    override val motion: Motion = Motion(
        pressMillis = 80,
        releaseMillis = 180,
        easing = LinearOutSlowInEasing,
        // A help tag waits until the pointer has clearly stopped.
        tooltipDelayMillis = 1000,
        // Shorter than Material throughout. An iOS transition settles rather than
        // arrives, and a long one reads as sluggish next to the system's own.
        quickMillis = 120,
        standardMillis = 250,
        slowMillis = 400,
        emphasizedMillis = 350,
    )


    /**
     * A tab bar at the bottom of a phone, a sidebar once the window is wide enough.
     *
     * The tab bar marks its selection with colour alone, which is what Apple does; the
     * sidebar marks it with a rounded fill, which is also what Apple does. One style
     * expresses both because the size class is what it is answering about.
     */
    override fun navigation(widthClass: WidthClass, theme: DesignTheme): NavigationStyle {
        val presentation = when (widthClass) {
            // Two platforms draw this language and they answer a narrow window
            // differently. A phone has its own tab bar and the destinations are handed to
            // it, so the presentation there stays the bar the shell is offered.
            // A narrow window on a desktop has no tab bar to hand them to, and that
            // platform's answer for a list with no room is to take it off the screen and
            // leave the button that brings it back.
            WidthClass.Compact -> if (theme.platform == HostPlatform.Ios ||
                theme.platform == HostPlatform.Android
            ) {
                NavigationPresentation.Bar
            } else {
                NavigationPresentation.PutAway
            }
            // No rail. A column of icons with the words taken off is Material's answer to
            // a medium window and it is not this language's: Notes, Mail and Finder keep a
            // sidebar with its labels at every width a window can be dragged to, and the
            // one thing they do when there is truly no room is put the whole thing away.
            // None of them shows icons without their words.
            WidthClass.Medium -> NavigationPresentation.Drawer
            WidthClass.Expanded -> NavigationPresentation.Drawer
        }
        val bar = presentation == NavigationPresentation.Bar
        return NavigationStyle(
            presentation = presentation,
            container = theme.color(ColorRole.SurfaceContainer),
            content = theme.color(ColorRole.OnSurfaceVariant),
            // The same split as the glass system: the bar tints, the sidebar fills.
            selectedContent = if (bar) {
                theme.color(ColorRole.Primary)
            } else {
                theme.color(ColorRole.OnSurfaceVariant)
            },
            indicator = if (bar) Color.Transparent else theme.color(ColorRole.SurfaceVariant),
            indicatorShape = theme.shape(ShapeRole.Medium),
            indicatorKind = if (bar) NavigationIndicator.None else NavigationIndicator.Pill,
            // An Apple sidebar fills the whole row it marks, label included. A tab bar
            // marks nothing, so this says nothing about the bar.
            indicatorExtent = NavigationExtent.Destination,
            // A tab bar and a sidebar are both divided from the content by a hairline.
            separator = theme.color(ColorRole.OutlineVariant),
            // A sidebar's trailing count is the secondary label colour, on the grey row
            // fill as much as off it.
            countContent = theme.color(ColorRole.OnSurfaceVariant),
            selectedCountContent = theme.color(ColorRole.OnSurfaceVariant),
            barHeight = 50.dp,
            railWidth = 76.dp,
            drawerWidth = 260.dp,
            itemSpacing = theme.space(SpaceRole.Xs),
            itemPadding = theme.space(SpaceRole.Xs),
            labelInRail = true,
            typeRole = TypeRole.Caption,
        )
    }

    /**
     * Three coloured discs at the leading edge, close then minimise then zoom.
     *
     * No desktop window draws these. On macOS the system owns these buttons and imitating
     * them would be the most visible way to fail at looking native, and a Linux or Windows
     * window running the Apple language draws that operating system's buttons instead
     * (see [platformCaption]), because the buttons belong to the window's platform rather
     * than to the language. This is the answer for a surface that has no platform of its
     * own to ask.
     *
     * The discs carry no glyphs until the pointer is over the set, which is the behaviour
     * that makes them read as Apple's rather than as three coloured dots.
     */
    override fun caption(theme: DesignTheme, titleBar: TitleBar): CaptionStyle = CaptionStyle(
        side = CaptionSide.Start,
        buttonWidth = 12.dp,
        buttonHeight = 12.dp,
        shape = theme.shape(ShapeRole.Full),
        minimiseContainer = TRAFFIC_AMBER,
        maximiseContainer = TRAFFIC_GREEN,
        closeContainer = TRAFFIC_RED,
        hover = Color.Transparent,
        closeHover = Color.Transparent,
        glyph = Color.Black.copy(alpha = 0.55f),
        closeHoverGlyph = Color.Black.copy(alpha = 0.55f),
        glyphStroke = 1.dp,
        // The colour says which is which; the marks appear under the pointer.
        glyphAtRest = false,
        spacing = 8.dp,
        edgePadding = 20.dp,
        titleAlignment = CaptionTitleAlignment.Center,
    )

    /** A card sheet pulled up over a dimmed screen, with the grabber along its top edge. */
    override fun sheet(widthClass: WidthClass, theme: DesignTheme): SheetStyle = SheetStyle(
        edge = if (widthClass == WidthClass.Compact) SheetEdge.Bottom else SheetEdge.End,
        container = theme.color(ColorRole.SurfaceContainer),
        content = theme.color(ColorRole.OnSurface),
        shape = theme.shape(ShapeRole.Large),
        // Apple's sheets are not raised by a shadow, they cover.
        elevation = 0.dp,
        scrim = Color.Black.copy(alpha = SCRIM_ALPHA),
        handle = theme.color(ColorRole.Outline),
        widthFraction = 0.38f,
        heightFraction = 0.55f,
        padding = theme.space(SpaceRole.Lg),
        borderWidth = 0.dp,
        borderColor = Color.Transparent,
    )

    /**
     * A banner rather than a snackbar: a light capsule at the top, with a hairline and no
     * inverted surface. Apple has no snackbar, and drawing one here would be the Material
     * answer wearing Apple's colours.
     */
    /**
     * The red count Apple puts on a tab bar item and an app icon: a capsule centred on the
     * top trailing corner, written out in full however large it gets, because the system
     * shows the real number rather than a ceiling. The dot is the larger one Apple draws
     * for "something new", not Material's pinprick.
     */
    override fun badge(theme: DesignTheme): BadgeStyle = BadgeStyle(
        placement = BadgePlacement.Overlap,
        maxCount = null,
        height = 18.dp,
        dotSize = 10.dp,
        horizontalPadding = 5.dp,
        shape = theme.shape(ShapeRole.Full),
        labelSize = 13.sp,
        labelWeight = FontWeight.Normal,
        offsetX = (-2).dp,
        offsetY = 2.dp,
        ringWidth = 0.dp,
        ring = Color.Transparent,
        gap = theme.space(SpaceRole.Sm),
    )

    /**
     * `NSSplitView` and the iPad split view controller: a hairline in the separator colour,
     * a grip a few points wide either side of it, and a sidebar that folds when dragged well
     * past its minimum. On a phone the body comes in over the list and a swipe in from the
     * leading edge goes back.
     */
    override fun splitPane(widthClass: WidthClass, theme: DesignTheme): SplitPaneStyle =
        super.splitPane(widthClass, theme).copy(
            defaultWidth = 260.dp,
            minWidth = 180.dp,
            maxWidth = 400.dp,
            collapseDistance = 60.dp,
            keyStep = 10.dp,
            lineWidth = 1.dp,
            lineColor = theme.color(ColorRole.Outline),
            grabWidth = 9.dp,
            sideBackground = theme.color(ColorRole.Background),
            edgeSwipeBack = true,
        )

    /** Xcode's editor, which both of Apple's languages use. */
    override fun codeEditor(theme: DesignTheme): CodeEditorStyle = appleCodeEditorStyle(theme)

    override fun message(theme: DesignTheme): MessageStyle = MessageStyle(
        container = theme.color(ColorRole.SurfaceContainer),
        content = theme.color(ColorRole.OnSurface),
        actionContent = theme.color(ColorRole.Primary),
        shape = theme.shape(ShapeRole.Large),
        elevation = 2.dp,
        placement = MessagePlacement.TopEnd,
        horizontalPadding = theme.space(SpaceRole.Md),
        verticalPadding = theme.space(SpaceRole.Sm),
        inset = theme.space(SpaceRole.Md),
        shortMillis = 3_000,
        longMillis = 8_000,
        borderWidth = 1.dp,
        borderColor = theme.color(ColorRole.OutlineVariant),
        typeRole = TypeRole.Body,
    )

    private const val SCRIM_ALPHA = 0.4f
    private const val DISABLED_ALPHA = 0.38f
    private const val PRESSED_ALPHA = 0.6f
    private const val AMBIENT_ALPHA = 0.08f
    private const val SPOT_ALPHA = 0.12f
    private const val SPREAD = 2f

    /**
     * The neutral key fills: a digit, and the function key one step deeper beside it. The
     * steps are far enough apart to read as two greys on the calculator and both are far
     * enough off the page that a key never disappears into it.
     */
    private const val NEUTRAL_ALPHA = 0.10f
    private const val NEUTRAL_PRESSED_ALPHA = 0.18f
    private const val NEUTRAL_SECONDARY_ALPHA = 0.22f
    private const val NEUTRAL_SECONDARY_PRESSED_ALPHA = 0.30f

    /**
     * A filter pill: a capsule on the quiet system fill, which takes the accent when
     * chosen. No line and no tick: the fill is the whole of the difference, and pressing
     * dims it rather than rippling.
     */
    override fun chip(theme: DesignTheme): ChipStyle = ChipStyle(
        container = theme.color(ColorRole.SurfaceVariant),
        selectedContainer = theme.color(ColorRole.Primary),
        content = theme.color(ColorRole.OnSurface),
        selectedContent = theme.color(ColorRole.OnPrimary),
        borderWidth = 0.dp,
        borderColor = Color.Transparent,
        selectedBorderColor = Color.Transparent,
        shape = theme.shape(ShapeRole.Full),
        height = 28.dp,
        horizontalPadding = theme.space(SpaceRole.Sm) + 4.dp,
        iconGap = 4.dp,
        typeRole = TypeRole.Label,
        leadingCheck = false,
        pressedAlpha = 0.6f,
        disabledAlpha = 0.4f,
    )

    /**
     * A plus at the top right: the glyph alone in the accent, as a bar button is, with a
     * full touch target and no container. Apple has no floating button, and nothing here
     * floats.
     */
    override fun floatingAction(widthClass: WidthClass, theme: DesignTheme): FloatingActionStyle =
        FloatingActionStyle(
            placement = FloatingActionPlacement.BarEnd,
            form = FloatingActionForm.Glyph,
            container = Color.Transparent,
            content = theme.color(ColorRole.Primary),
            shape = theme.shape(ShapeRole.Full),
            size = 44.dp,
            horizontalPadding = theme.space(SpaceRole.Sm),
            elevation = 0.dp,
            borderWidth = 0.dp,
            borderColor = Color.Transparent,
            typeRole = TypeRole.Body,
            inset = theme.space(SpaceRole.Sm),
            pressedAlpha = 0.4f,
        )
}
