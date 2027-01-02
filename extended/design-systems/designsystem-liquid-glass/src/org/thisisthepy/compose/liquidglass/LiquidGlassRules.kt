package org.thisisthepy.compose.liquidglass

import androidx.compose.animation.core.LinearOutSlowInEasing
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

/**
 * Liquid Glass rules: the language macOS 26 and iOS 26 draw.
 *
 * Reference: the screens in `docs/references/design-systems/liquidglass/`, read against
 * Apple's "Liquid Glass" announcement and the Human Interface Guidelines materials and
 * buttons chapters, 2026 revision, which is the revision the generated token table cites.
 *
 * This sits beside the flat Apple language rather than replacing it. Four things separate
 * it, and all four are drawn here rather than described:
 *
 *  - Surfaces are a translucent tint over whatever the application drew behind them.
 *  - Their edges are lit along the top and shaded along the bottom, so they have depth.
 *  - Corners are continuous rather than circular, and an inner corner is cut concentric
 *    with the container it sits in.
 *  - Depth comes from layers overlapping instead of from a stack of shadows.
 *
 * What is not drawn, and is not claimed: the material does not sample the desktop behind
 * the window. That needs a platform compositing view outside the Compose surface.
 *
 * Where the glass goes depends on the window. The desktop screens put it on chrome, the
 * sidebar and the toolbar and the title bar area, over document content that stays
 * opaque; the phone screens carry it onto floating control surfaces too. A window that is
 * glass from edge to edge is wrong at both sizes, so the size class decides, and [isGlass]
 * is where that decision lives.
 */
object LiquidGlassRules : ComponentRules {
    /** The same circular key as Apple's Calculator under the earlier material. */
    override fun actionKeyShape(theme: DesignTheme): Shape = theme.shape(ShapeRole.Full)

    /**
     * Which container roles are glass in a window of this class.
     *
     * Compact is a phone: the floating control surfaces are glass as well as the chrome.
     * Medium and Expanded are a desktop window, where a card or a plain surface is the
     * document being read and has to stay opaque behind its text.
     */
    private fun isGlass(role: ContainerRole, theme: DesignTheme): Boolean = when (role) {
        // Chrome, at every size. The class is not asked, so chrome does not follow it.
        ContainerRole.TopAppBar, ContainerRole.Menu, ContainerRole.Dialog, ContainerRole.Tooltip -> true
        // Content, glass only where the screen is small enough that there is no separate
        // chrome to speak of.
        ContainerRole.Card, ContainerRole.Surface -> theme.widthClass == WidthClass.Compact
    }

    /**
     * The material for one container role: glass where this window puts glass, and a flat
     * fill everywhere else.
     *
     * [container] is what the surface expects to sit over, which is what decides how the
     * translucent tint will actually read once composited. [content] is the colour that
     * will be drawn on top, and is what the opaque fallback has to stay legible against.
     */
    private fun material(
        role: ContainerRole,
        container: Color,
        content: Color,
        theme: DesignTheme,
    ): SurfaceMaterial = if (isGlass(role, theme)) {
        LiquidGlass.material(
            dark = theme.dark,
            // Regular throughout. Every container role here carries text or controls,
            // and that is exactly what Regular is for: the clear recipe is meant for a
            // surface floating over media where the content underneath is the point, and
            // none of these are that. Using it for bars and cards made them invisible.
            prominence = GlassProminence.Regular,
            backdrop = container,
            content = content,
        )
    } else {
        SurfaceMaterial.Opaque(container)
    }

    /**
     * The page, which Apple specifies twice.
     *
     * In dark mode the grouped page is pure black, and on a phone that is right: the
     * screen is almost all content and the black is what the panels sit on. A desktop
     * window has never been black. Painting one black leaves a 0x1c1c1e panel two levels
     * away from the page it sits on, so the panels stop reading as panels and the window
     * reads as a video player rather than as a document. The desktop page is the darkest
     * of the system greys instead, which is what the panels are meant to be a well in.
     *
     * Light needs no such choice: the page is already the reading surface at either size.
     */
    override fun color(role: ColorRole, dark: Boolean, widthClass: () -> WidthClass): Color? = when {
        // First, so the class is asked for the dark page and for nothing else.
        role != ColorRole.Background || !dark -> null
        widthClass() == WidthClass.Compact -> null
        else -> DESKTOP_PAGE_DARK
    }

    override fun elevation(modifier: Modifier, elevation: Dp, shape: Shape, theme: DesignTheme, tinted: Boolean): Modifier {
        if (elevation.value <= 0f) return modifier
        // Glass gets its depth from layers tinting each other rather than from a stack of
        // shadows, so what remains is one wide, faint shadow whose job is to lift the
        // layer off the page and nothing more.
        return modifier.shadow(
            elevation = elevation * SPREAD,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = AMBIENT_ALPHA),
            spotColor = Color.Black.copy(alpha = SPOT_ALPHA),
        )
    }

    /**
     * A menu row, which is not a capsule and not a control with room round it.
     *
     * The menus this language draws are lists: each row runs the full width of the menu,
     * is cut shallow so the highlight is a band rather than a pill, and sits on the tight
     * rhythm a list of names is read at. Left as buttons they came out as a stack of
     * capsules with air between them, which is the sheet of actions a phone slides up and
     * not the menu a desktop drops down.
     */
    override fun menuEntry(base: ButtonStyle, theme: DesignTheme): ButtonStyle = base.copy(
        shape = theme.shape(ShapeRole.ExtraSmall),
        horizontalPadding = theme.space(SpaceRole.Sm),
        verticalPadding = MENU_ROW_PADDING,
        minHeight = MENU_ROW_HEIGHT,
        typeRole = TypeRole.Body,
    )

    /**
     * Every button is a capsule, at every size.
     *
     * That is the single loudest difference from the flat language beside it, where a
     * button is a rounded rectangle that only becomes a capsule when it happens to be
     * short. Every button in the reference screens is a capsule: the alert pair, the
     * playback buttons, the formatting chips, the composer's send key.
     */
    override fun button(variant: ButtonVariant, theme: DesignTheme): ButtonStyle {
        val base = ButtonStyle(
            container = Color.Transparent,
            pressedContainer = Color.Transparent,
            content = theme.color(ColorRole.Primary),
            // A press dims the whole control rather than layering a colour on it.
            pressedContentAlpha = PRESSED_ALPHA,
            borderWidth = 0.dp,
            borderColor = Color.Transparent,
            pressedBorderColor = Color.Transparent,
            topHighlight = null,
            shape = theme.shape(ShapeRole.Full),
            horizontalPadding = theme.space(SpaceRole.Md),
            verticalPadding = theme.space(SpaceRole.Sm),
            // Taller than the flat button, because a capsule that is not tall enough for
            // its own end caps reads as a lozenge rather than as a pill.
            minHeight = 40.dp,
            typeRole = TypeRole.BodyStrong,
            // These buttons never cast a shadow, pressed or not.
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

            // A tinted button: the accent at low opacity, carrying the accent. A pale
            // blue capsule with blue in it, which is what this language's tinted style is
            // and what the reference's composer puts at its trailing end.
            //
            // Translucent rather than a stored colour, for the reason a stored grey could
            // not be used either: the secondary fill and the tint of a bar are
            // neighbours, so a fill chosen once comes out the colour of whatever it lands
            // on. What changed is the hue it is translucent in. Black or white at low
            // opacity over a white surface is grey, and grey is what every other neutral
            // fill on the screen already is, so the one control meant to say "this is the
            // action" read as a disabled one.
            ButtonVariant.Tonal -> base.copy(
                container = theme.color(ColorRole.Primary).copy(alpha = TONAL_ALPHA),
                pressedContainer = theme.color(ColorRole.Primary)
                    .copy(alpha = TONAL_PRESSED_ALPHA),
                content = theme.color(ColorRole.Primary),
            )

            ButtonVariant.Outlined -> base.copy(
                pressedContainer = tintedFill(theme.dark, TONAL_ALPHA),
                borderWidth = 1.dp,
                borderColor = theme.color(ColorRole.Outline),
                pressedBorderColor = theme.color(ColorRole.Outline),
            )

            // A plain button: content colour only, no container even when pressed.
            ButtonVariant.Text -> base

            // Calculator keys: the translucent neutral fill the tinted button gave up, with
            // body ink and no accent anywhere. Translucent for the reason above: a stored
            // grey takes the colour of whatever it lands on, while black or white at low
            // opacity stays a step off the page, a panel and a bar alike. The second tier
            // is the same fill a step deeper, lighter than a digit in dark and darker in
            // light, as the platform's calculator draws its function keys.
            ButtonVariant.Neutral -> base.copy(
                container = tintedFill(theme.dark, NEUTRAL_ALPHA),
                pressedContainer = tintedFill(theme.dark, NEUTRAL_PRESSED_ALPHA),
                content = theme.color(ColorRole.OnSurface),
            )

            ButtonVariant.NeutralSecondary -> base.copy(
                container = tintedFill(theme.dark, NEUTRAL_SECONDARY_ALPHA),
                pressedContainer = tintedFill(theme.dark, NEUTRAL_SECONDARY_PRESSED_ALPHA),
                content = theme.color(ColorRole.OnSurface),
            )
        }
    }

    /**
     * The containers: chrome is glass, content is a surface with a continuous corner, and
     * nothing is divided by a hairline that a layer edge already divides.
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
        val styled = when (role) {
            // A floating panel, with the deepest corner in the ladder.
            ContainerRole.Card -> base.copy(
                container = theme.color(ColorRole.SurfaceContainer),
                shape = theme.shape(ShapeRole.Large),
            )

            // A `Surface` is a panel: a layer raised off the page, holding the page's own
            // reading ink. That is `SurfaceContainer`, not `Surface`. Here the page is
            // white in light mode, so a panel painted with `Surface` would be drawn full
            // size, in the right colour, and could not be seen at all.
            ContainerRole.Surface -> base.copy(container = theme.color(ColorRole.SurfaceContainer))

            // A toolbar. Glass at every size, because this is the piece the desktop
            // screens make glass over opaque content. No hairline under it: the lit edge
            // of the glass is the division, and a rule under a lit edge is one line too
            // many.
            //
            // And not a strip. The toolbars in the reference screens paint nothing across
            // the window: the title sits on the page and the actions float in capsules of
            // glass, one capsule to a group, at every size.
            ContainerRole.TopAppBar -> base.copy(
                shape = theme.shape(ShapeRole.Full),
                verticalPadding = theme.space(SpaceRole.Sm),
                typeRole = TypeRole.BodyStrong,
                floats = true,
                // The same eight the sidebar stands off the window at the other corner.
                // At the ladder's own steps the capsule sat ten in from the trailing edge
                // and four down from the top while the panel opposite it sat eight from
                // both, which is three measurements in one window where there is one thing
                // being measured.
                floatingInset = SIDEBAR_INSET,
            )

            // An alert: centred, capsule buttons inside, over a dimmed screen.
            ContainerRole.Dialog -> base.copy(
                shape = theme.shape(ShapeRole.Large),
                horizontalPadding = theme.space(SpaceRole.Lg),
                verticalPadding = theme.space(SpaceRole.Lg),
                scrim = Color.Black.copy(alpha = SCRIM_ALPHA),
            )

            ContainerRole.Menu -> base.copy(
                shape = theme.shape(ShapeRole.Medium),
                elevation = 2.dp,
                horizontalPadding = 0.dp,
                verticalPadding = theme.space(SpaceRole.Xs),
            )

            // A help tag: a light chip, not an inverted one.
            ContainerRole.Tooltip -> base.copy(
                shape = theme.shape(ShapeRole.Small),
                horizontalPadding = theme.space(SpaceRole.Sm),
                verticalPadding = theme.space(SpaceRole.Xs),
                typeRole = TypeRole.Caption,
            )
        }
        return styled.copy(material = material(role, styled.container, styled.content, theme))
    }

    /**
     * A segmented control: a capsule track with the selected segment floating inside it.
     *
     * The selected segment's corner is cut concentric with the track's, so the gap
     * between the two outlines is the same all the way round instead of pinching at the
     * corners. This is the smallest place the concentric rule shows, and the easiest to
     * see once you know to look. Both are capsules in the reference screens, which is
     * what the concentric rule reduces to when the outer radius is larger than the
     * height.
     */
    override fun tabs(theme: DesignTheme): TabsStyle {
        val inset = theme.space(SpaceRole.Xs)
        return TabsStyle(
            container = theme.color(ColorRole.SurfaceVariant),
            shape = theme.shape(ShapeRole.Full),
            selectedContent = theme.color(ColorRole.OnSurface),
            unselectedContent = theme.color(ColorRole.OnSurfaceVariant),
            selectedContainer = theme.color(ColorRole.Surface),
            selectedShape = theme.shape(ShapeRole.Full),
            indicator = Color.Transparent,
            indicatorHeight = 0.dp,
            indicatorShape = theme.shape(ShapeRole.None),
            indicatorFillsTab = true,
            horizontalPadding = theme.space(SpaceRole.Md),
            verticalPadding = inset,
            typeRole = TypeRole.Label,
        )
    }

    /**
     * The controls: a circular checkmark, a capsule switch that is green rather than
     * accent coloured, and a slider whose thumb sits over the track rather than in it.
     *
     * The green is not a substitution for the accent. Every switch in the reference
     * screens is green whatever else on that screen is tinted, because on this platform a
     * switch means on rather than means selected, and colouring it with the accent would
     * make a screen full of switches look like a screen full of selections.
     */
    override fun controls(theme: DesignTheme): ControlsStyle {
        val primary = theme.color(ColorRole.Primary)
        val surface = theme.color(ColorRole.Surface)
        return ControlsStyle(
            // A circle, not a box, which is the clearest difference from Material here.
            checkbox = ToggleStyle(
                size = 24.dp,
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
                size = 24.dp,
                container = Color.Transparent,
                containerChecked = primary,
                mark = theme.color(ColorRole.OnPrimary),
                markUnchecked = Color.Transparent,
                border = theme.color(ColorRole.Outline),
                borderWidth = 1.5.dp,
                shape = theme.shape(ShapeRole.Full),
                thumbSize = 9.dp,
                trackWidth = 0.dp,
                trackHeight = 0.dp,
                disabledAlpha = DISABLED_ALPHA,
            ),
            // 54 by 32, a shade larger than the flat switch beside it, with a thumb that
            // all but fills the track. The reference switches read as one solid capsule
            // with a disc pushed to one end rather than as a dot in a groove, and that
            // only happens when the thumb is within a few dp of the track's height.
            switch = ToggleStyle(
                size = 32.dp,
                container = theme.color(ColorRole.SurfaceVariant),
                containerChecked = SWITCH_ON,
                mark = Color.White,
                markUnchecked = Color.White,
                border = Color.Transparent,
                borderWidth = 0.dp,
                shape = theme.shape(ShapeRole.Full),
                thumbSize = 28.dp,
                trackWidth = 54.dp,
                trackHeight = 32.dp,
                disabledAlpha = DISABLED_ALPHA,
            ),
            slider = SliderStyle(
                trackHeight = 5.dp,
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
                thickness = 4.dp,
                track = theme.color(ColorRole.OutlineVariant),
                indicator = primary,
                diameter = 22.dp,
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
     * A capsule with no box around it.
     *
     * Every field in the reference screens is a filled capsule: the sidebar search, the
     * composer at the foot of the window, the search bar over a list. The frame is the
     * fill, so the resting state has no line at all and focus is marked by the accent
     * being laid around it.
     */
    override fun field(theme: DesignTheme): FieldStyle = FieldStyle(
        container = theme.color(ColorRole.SurfaceVariant),
        containerFocused = theme.color(ColorRole.SurfaceVariant),
        border = Color.Transparent,
        borderFocused = theme.color(ColorRole.Primary),
        borderWidth = 0.dp,
        borderWidthFocused = 2.dp,
        underline = null,
        shape = theme.shape(ShapeRole.Full),
        horizontalPadding = theme.space(SpaceRole.Md),
        verticalPadding = theme.space(SpaceRole.Sm),
        cursor = theme.color(ColorRole.Primary),
        minHeight = 40.dp,
        // On glass the field is the glass. The composer in the reference is one capsule
        // with the text in it, not a capsule holding a second, greyer one.
        containerOnGlass = Color.Transparent,
    )

    /**
     * SF Symbols metrics on a 22 dp grid, with rounded ends and joins, and a heavier
     * stroke than the flat language uses.
     *
     * The weight is the difference that matters. A glyph sitting on a translucent surface
     * competes with whatever shows through it, and every toolbar glyph in the reference
     * screens is drawn at a semibold weight for that reason. The rounded terminal is what
     * reads most as Apple's icon set, and it is shared with the flat language because it
     * is the same icon set.
     */
    // Twenty at a point and a quarter. At twenty two and two the same glyphs came out
    // heavier than everything around them and made a sidebar of them read darker than the
    // list it belongs to; at a point and a half they were still a third heavier than the
    // reference's, counted in inked pixels per glyph, because a stroke that wide reaches
    // full ink in the middle and the reference's hairline never does.
    override fun icon(role: IconRole, theme: DesignTheme): IconStyle = IconStyle(
        size = 20.dp,
        strokeWidth = 1.25.dp,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
        corner = ICON_CORNER,
    )

    /**
     * Wheels throughout: a date, a time and a list are all spun to the value.
     *
     * The rows are taller than the flat language's, which is the same decision as the
     * roomier spacing ladder: a value on a wheel is a control, and the controls here have
     * more room around them.
     */
    override val pickers: PickerRules = PickerRules(
        date = DatePresentation.Wheel,
        time = TimePresentation.Wheel,
        choice = ChoicePresentation.Wheel,
        wheelRowHeight = 36.dp,
    )

    /**
     * Glass at every thickness, which is what this system is for. Thickness is how much
     * of the backdrop survives, and the chrome role is the one that has to carry controls
     * over anything at all.
     */
    override fun material(role: MaterialRole, theme: DesignTheme): SurfaceMaterial {
        // Chrome over a window the platform has backed is the window's own material with
        // a rim on it. Drawn with the ordinary recipe it would cover most of the desktop
        // the platform was asked to show, which is exactly how every window drawn in this
        // system came out grey.
        if (role == MaterialRole.Chrome && theme.windowBackdrop) {
            return LiquidGlass.windowMaterial(
                dark = theme.dark,
                backdrop = theme.color(ColorRole.Background),
                content = theme.color(ColorRole.OnSurface),
            )
        }
        val glass = LiquidGlass.material(
            dark = theme.dark,
            prominence = if (role == MaterialRole.Thin) {
                GlassProminence.Clear
            } else {
                GlassProminence.Regular
            },
            backdrop = theme.color(ColorRole.Surface),
            content = theme.color(ColorRole.OnSurface),
        )
        return glass.copy(
            blurRadius = when (role) {
                MaterialRole.Thin -> 18.dp
                MaterialRole.Regular -> 30.dp
                MaterialRole.Thick -> 44.dp
                MaterialRole.Chrome -> 52.dp
            },
        )
    }

    override val motion: Motion = Motion(
        pressMillis = 80,
        releaseMillis = 220,
        easing = LinearOutSlowInEasing,
        // A help tag waits until the pointer has clearly stopped.
        tooltipDelayMillis = 1000,
        // Glass moves a little longer than Cupertino does, because the material itself
        // is what is being seen to move and it is given time to be read.
        quickMillis = 140,
        standardMillis = 280,
        slowMillis = 460,
        emphasizedMillis = 430,
    )

    /**
     * A floating tab bar on a phone, a floating rail on a tablet, a floating sidebar on a
     * desktop.
     *
     * Floating is the whole of it. None of the three is a strip attached to the window's
     * edge: the bar is a capsule held off the bottom and the sides, and the rail and the
     * sidebar are panels held off the leading edge, the top and the bottom, with a corner
     * concentric with the window's. The sidebar runs to the top of the window and the
     * window buttons sit on it, which is what macOS 26 does and why there is no bar
     * across the top of such a window.
     *
     * The bar marks its selection with a filled capsule behind the destination rather
     * than with colour alone, and it is separated from the content by its own lit edge
     * rather than by a hairline.
     *
     * Where the platform has put its own material behind the window, the rail and the
     * sidebar sit straight on it, drawn mostly as rim so the desktop shows through them,
     * and the page is painted only beside them. Everywhere else they are clear glass over
     * the page, so they take its colour.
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
        val onWindow = theme.windowBackdrop && !bar
        val content = theme.color(ColorRole.OnSurface)
        val strip = when {
            onWindow -> LiquidGlass.windowMaterial(
                dark = theme.dark,
                backdrop = theme.color(ColorRole.Background),
                content = content,
            )
            bar -> LiquidGlass.material(
                dark = theme.dark,
                prominence = GlassProminence.Regular,
                backdrop = theme.color(ColorRole.Background),
                content = content,
            )
            else -> LiquidGlass.material(
                dark = theme.dark,
                prominence = GlassProminence.Clear,
                backdrop = theme.color(ColorRole.PrimaryContainer),
                content = content,
            )
        }
        val inset = if (bar) theme.space(SpaceRole.Md) else SIDEBAR_INSET
        // Over the window's own material the page gives some of its opacity up, so the
        // desktop reaches the page as well as the sidebar, only less of it.
        val start = theme.color(ColorRole.Background)
        // The container role on its own is the palest tint of the accent, which is what a
        // filled chip is made of. The foot of a glass page is a good deal deeper than that:
        // measured against the reference, the container alone came out at 0xD1E1FF where
        // the reference's foot is 0x92CCFF, so the tint is carried back towards the accent
        // it is a tint of.
        //
        // Not as far as looked right at first. This platform's accent is a bluer blue than
        // the reference's wash, so carrying the tint towards it takes the green down as
        // well as the red: at a third of the way the foot came out 0x8DB9FF against the
        // reference's 0x92CCFF, right in the red and nineteen low in the green, which is
        // the difference between a wash that reads as sky and one that reads as violet.
        val tinted = lerp(
            theme.color(ColorRole.PrimaryContainer),
            theme.color(ColorRole.Primary),
            PAGE_FOOT_TOWARDS_ACCENT,
        )
        // Both of the colours that were mixed have the blue channel at the top of its
        // range, so the mix does too, and measured the wash arrived there a third of the
        // way down the window and stayed: from that line to the foot the ramp had two
        // channels to move in instead of three, which flattens it and turns it violet as
        // it goes. The foot keeps a little of the channel back so the ramp has somewhere
        // to run.
        val end = tinted.copy(blue = tinted.blue * FOOT_KEEPS_BACK)
        return NavigationStyle(
            presentation = presentation,
            container = theme.color(ColorRole.SurfaceContainer).copy(alpha = NAVIGATION_ALPHA),
            // A sidebar's rows are read, so they take the reading ink; a bar's are glanced
            // at under a thumb, so they take the quieter one and the accent marks the tab
            // you are on. Both of Apple's sidebars set their rows in the label colour and
            // keep the secondary one for the headings over them, which is what tells a
            // heading from a row when neither is marked.
            content = if (bar) {
                theme.color(ColorRole.OnSurfaceVariant)
            } else {
                theme.color(ColorRole.OnSurface)
            },
            // A tab bar tints the tab you are on and draws no fill; a strip down the side
            // fills the row and leaves its words alone. Blue words with no fill under them
            // is what a link looks like, and a sidebar of links reads as a list of places
            // to go rather than as the one you are in.
            selectedContent = if (bar) {
                theme.color(ColorRole.Primary)
            } else {
                theme.color(ColorRole.OnSurface)
            },
            headingContent = theme.color(ColorRole.OnSurfaceVariant),
            destinationWeight = if (presentation == NavigationPresentation.Drawer) {
                FontWeight.Normal
            } else {
                null
            },
            indicator = if (bar) Color.Transparent else tintedFill(theme.dark, SELECTED_ROW_ALPHA),
            indicatorShape = theme.shape(ShapeRole.Full),
            indicatorKind = NavigationIndicator.Pill,
            indicatorExtent = NavigationExtent.Destination,
            separator = null,
            // A sidebar's trailing count is the secondary label colour, which the faint
            // fill of the selected row leaves readable.
            countContent = theme.color(ColorRole.OnSurfaceVariant),
            selectedCountContent = theme.color(ColorRole.OnSurfaceVariant),
            barHeight = 56.dp,
            railWidth = 76.dp,
            // Measured off the application this is drawn from rather than rounded to a
            // comfortable number: its sidebar is 230 wide and its rows are 32 apart, and
            // at 260 by 40 the same list read as a generic application menu instead of
            // that product's dense one.
            drawerWidth = SIDEBAR_WIDTH,
            itemSpacing = if (presentation == NavigationPresentation.Drawer) {
                DRAWER_ICON_GAP
            } else {
                theme.space(SpaceRole.Xs)
            },
            itemPadding = if (presentation == NavigationPresentation.Drawer) {
                DRAWER_ROW_PADDING
            } else {
                theme.space(SpaceRole.Xs)
            },
            stripPadding = if (presentation == NavigationPresentation.Drawer) {
                DRAWER_STRIP_PADDING
            } else {
                null
            },
            destinationInset = if (presentation == NavigationPresentation.Drawer) {
                DRAWER_ROW_INSET
            } else {
                null
            },
            labelInRail = true,
            // A sidebar row is a line of text beside its icon, and it is set smaller than
            // the window's body text rather than at the same size: the reference sets its
            // rows at a rung below the page, which is what keeps a list of twenty of them
            // readable as a list. The small label is for a bar and a rail, where it sits
            // under the icon in a column a finger wide.
            typeRole = if (presentation == NavigationPresentation.Drawer) {
                TypeRole.Label
            } else {
                TypeRole.Caption
            },
            pageGradientStart = if (theme.windowBackdrop) start.copy(alpha = PAGE_OVER_WINDOW_TOP) else start,
            pageGradientEnd = if (theme.windowBackdrop) end.copy(alpha = PAGE_OVER_WINDOW_FOOT) else end,
            stripMaterial = strip,
            stripShape = if (bar) {
                theme.shape(ShapeRole.Full)
            } else {
                ContinuousCornerShape(
                    concentricRadius(WINDOW_CORNER, inset),
                    exponent = SIDEBAR_CORNER_EXPONENT,
                )
            },
            stripCornerExponent = if (bar) null else SIDEBAR_CORNER_EXPONENT,
            floatingInset = inset,
            carriesCaption = !bar,
            pageBehindStrip = !onWindow,
            pageGradientHold = PAGE_GRADIENT_HOLD,
            pageCornerGlow = end,
            destinationGap = if (presentation == NavigationPresentation.Drawer) 0.dp else null,
            destinationHeight = if (presentation == NavigationPresentation.Drawer) {
                DRAWER_ROW_HEIGHT
            } else {
                null
            },
        )
    }

    /**
     * A sheet pulled up over a dimmed screen, with the deepest corner in the ladder.
     *
     * It takes less of the window than the flat language's sheet does. The formatting
     * sheet in the reference sits low over a note that stays visible above it, which is
     * the point of a glass sheet: what it covers still shows through and still reads, so
     * covering more of the screen would be covering it for no reason.
     */
    override fun sheet(widthClass: WidthClass, theme: DesignTheme): SheetStyle = SheetStyle(
        edge = if (widthClass == WidthClass.Compact) SheetEdge.Bottom else SheetEdge.End,
        container = theme.color(ColorRole.SurfaceContainer),
        content = theme.color(ColorRole.OnSurface),
        shape = theme.shape(ShapeRole.Large),
        // Sheets here are not raised by a shadow, they cover.
        elevation = 0.dp,
        scrim = Color.Black.copy(alpha = SCRIM_ALPHA),
        handle = theme.color(ColorRole.Outline),
        widthFraction = 0.34f,
        heightFraction = 0.45f,
        padding = theme.space(SpaceRole.Lg),
        borderWidth = 0.dp,
        borderColor = Color.Transparent,
    )

    /**
     * A capsule that drops in at the top of the window, centred.
     *
     * Not a snackbar and not a bordered banner: the cards that arrive at the top of these
     * screens are capsules with a lit edge and no line, and they are centred over the
     * window rather than tucked into a corner.
     */
    /**
     * Apple's count as it sits over glass: the same full number on the same corner as
     * Cupertino, with a ring of the page colour so the red reads as a separate mark over a
     * translucent bar rather than bleeding into what shows through it.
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
        ringWidth = 2.dp,
        ring = theme.color(ColorRole.Background),
        gap = theme.space(SpaceRole.Sm),
    )

    /**
     * The sidebar of macOS 26 and iPadOS 26 floats as its own glass panel, so there is no
     * line between it and the content: the gap is the divider, and a strip of it takes the
     * drag. A swipe in from the leading edge goes back when one pane shows at a time.
     */
    override fun splitPane(widthClass: WidthClass, theme: DesignTheme): SplitPaneStyle =
        super.splitPane(widthClass, theme).copy(
            defaultWidth = 260.dp,
            minWidth = 180.dp,
            maxWidth = 400.dp,
            collapseDistance = 60.dp,
            keyStep = 10.dp,
            lineWidth = 0.dp,
            lineColor = Color.Transparent,
            grabWidth = 12.dp,
            edgeSwipeBack = true,
        )

    /**
     * Xcode as macOS 26 draws it: the same quiet numbers, wash and straight underline as
     * Cupertino, on the page rather than a panel, because the text a reader works in is
     * content and the glass is for what floats over it.
     */
    override fun codeEditor(theme: DesignTheme): CodeEditorStyle =
        appleCodeEditorStyle(theme)

    override fun message(theme: DesignTheme): MessageStyle = MessageStyle(
        container = theme.color(ColorRole.SurfaceContainer),
        content = theme.color(ColorRole.OnSurface),
        actionContent = theme.color(ColorRole.Primary),
        shape = theme.shape(ShapeRole.Full),
        elevation = 4.dp,
        placement = MessagePlacement.TopCenter,
        horizontalPadding = theme.space(SpaceRole.Lg),
        verticalPadding = theme.space(SpaceRole.Sm),
        inset = theme.space(SpaceRole.Md),
        shortMillis = 3_000,
        longMillis = 8_000,
        borderWidth = 0.dp,
        borderColor = Color.Transparent,
        typeRole = TypeRole.Body,
    )

    /**
     * A fill that lightens or darkens whatever it lands on, rather than replacing it.
     *
     * Light mode fills are translucent black and dark mode fills are translucent white,
     * which is how Apple defines them and the reason a control keeps its separation over
     * a page, over a panel and over a bar without any of the three being named here.
     */
    private fun tintedFill(dark: Boolean, alpha: Float): Color =
        if (dark) Color.White.copy(alpha = alpha) else Color.Black.copy(alpha = alpha)

    /**
     * systemGray6 in dark: the darkest of Apple's greys that is not black, and the tone a
     * desktop window is. Far enough from the 0x1c1c1e of a panel that the panel has an
     * edge.
     */
    private val DESKTOP_PAGE_DARK = Color(0xFF2C2C2E)

    /** systemGreen. A switch means on, so it is green and not the accent. */
    private val SWITCH_ON = Color(0xFF34C759)

    /** How far a tinted button moves what is under it, resting and pressed. */
    // The accent at a fifth is the reference's pale blue over white. At the 0.08 a neutral
    // tint used it was a hint of colour rather than a colour, and the control it is on is
    // the one the eye is meant to find.
    private const val TONAL_ALPHA = 0.20f
    private const val TONAL_PRESSED_ALPHA = 0.32f
    private const val NAVIGATION_ALPHA = 0.72f

    /**
     * The corner a sidebar is cut concentric with where the window reports none of its
     * own, which is any window but a macOS one. Where the window does report its radius,
     * the sidebar takes that instead.
     */
    private val WINDOW_CORNER = 34.dp

    /**
     * How far a rail or a sidebar stands off the window's leading edge, top and bottom.
     * Measured off the reference, where the sidebar's edge is eight points in from the
     * window's all the way round.
     */
    private val SIDEBAR_INSET = 8.dp

    /**
     * The room around a sidebar row's icon and label, which is what sets its height.
     *
     * Measured twice. At eight the rows came out forty apart against the reference's
     * thirty two, and at six they came out thirty six. A quarter looser across twenty
     * rows is the difference between that product's list and a generic application menu.
     */
    private val DRAWER_ROW_PADDING = 6.dp

    /**
     * How far the strip's own edge stands off the mark behind the selected row.
     *
     * The same eight the panel itself stands off the window, so the mark stops short of
     * the panel by exactly as much as the panel stops short of the window and the two
     * insets read as one measurement rather than two.
     */
    private val DRAWER_STRIP_PADDING = 8.dp

    /**
     * From a row's edge to its icon, which is what sets the icon column.
     *
     * Measured off the reference twice: its icon column is centred thirty three and a half
     * in from the window's edge, which is eight for the panel and eight for the mark behind
     * the selected row, then this, then half the box the glyph is drawn in.
     */
    private val DRAWER_ROW_INSET = 8.dp

    /**
     * How tall one row is, whatever it holds.
     *
     * Asked for rather than left to the content, because the content differs: a place in
     * the application carries an icon and a conversation carries only its name, and the two
     * came out thirty two and thirty apart in the same list. A list whose rows are two
     * different heights is a list with no rhythm.
     */
    private val DRAWER_ROW_HEIGHT = 32.dp

    /**
     * How square the sidebar's corners are, as a superellipse exponent.
     *
     * Traced off the reference along the panel's lit rim, row by row down from its top
     * edge: the rim comes in fifteen, eleven, seven, three and one points at one, two,
     * four, eight and twelve rows down. The panel's own radius drawn at 2.8 lands on every
     * one of those within a point. At the shape's default of 5 the same radius came in
     * seven, five, three, one and nothing, which is a corner half the size: the sidebar was
     * cut to twenty six and read as though it were cut to eleven.
     */
    private const val SIDEBAR_CORNER_EXPONENT = 2.8

    /** How tall one row of a menu is, and the room above and below what it says. */
    private val MENU_ROW_HEIGHT = 28.dp
    private val MENU_ROW_PADDING = 4.dp

    /**
     * How far back from a corner an icon's line starts to turn.
     *
     * Measured off the reference's set, whose frames turn through an arc two or three
     * points wide at this size: a picture and a film strip drawn with square corners read
     * as the placeholder a browser draws for an image it could not load.
     */
    private val ICON_CORNER = 2.5.dp

    /**
     * From a row's icon to its label.
     *
     * Wider than the space ladder's smallest step. At four the label crowded its icon into
     * one dark shape. The reference leaves twelve between the ink of one and the ink of the
     * other, and the glyph does not fill the box it is drawn in, so the box asks for less
     * than twelve to leave twelve.
     */
    private val DRAWER_ICON_GAP = 10.dp

    /**
     * The mark behind the selected sidebar row.
     *
     * Apple's quaternary fill, not the fill a tonal button takes. A fifth of black over a
     * white panel is a solid grey slab: measured, the row came out at 0xC5C5C5 against the
     * reference's 0xEAE7E7, which reads as a pressed button rather than as the row you are
     * on. Selection in a list is the quietest state in the system.
     */
    private const val SELECTED_ROW_ALPHA = 0.08f

    /**
     * How opaque the page is at its top and at its foot over a window that shows the
     * desktop. Enough that text on it reads as text on a page, little enough that the
     * wallpaper's colour carries across the whole window and not only the sidebar.
     */
    private const val PAGE_OVER_WINDOW_TOP = 0.62f
    private const val PAGE_OVER_WINDOW_FOOT = 0.82f

    /**
     * Where the page stops being its own colour and starts turning, as a fraction of its
     * height.
     *
     * Measured against the reference three times. At 0.45 the page was tinted halfway up;
     * at 0.58 the blue still crept a third of the way up the window where the reference
     * holds flat white to within a quarter of its foot. The wash belongs in the bottom
     * quarter, so a whole page of text is read on white.
     */
    private const val PAGE_GRADIENT_HOLD = 0.74f

    /**
     * How far the foot of the page is carried from the palest tint of the accent back
     * towards the accent itself.
     */
    private const val PAGE_FOOT_TOWARDS_ACCENT = 0.30f

    /** How much of the blue channel the foot of the page leaves itself to run into. */
    private const val FOOT_KEEPS_BACK = 0.965f

    /**
     * The glass caption. Three coloured discs at the leading edge, exactly as the flat
     * Apple system draws them, because they are the same three buttons: the glass window
     * in the reference screens carries the same traffic lights, sitting straight on the
     * translucent chrome with no strip of their own. As with the flat language, no
     * desktop window draws them: macOS has the system's, and Windows and Linux their own
     * (see [platformCaption]).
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
        glyphAtRest = false,
        spacing = 8.dp,
        // Further in than the flat language's, because the glass chrome the discs sit on
        // is inset from the window edge rather than flush with it.
        edgePadding = 22.dp,
        titleAlignment = CaptionTitleAlignment.Center,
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
     * A capsule with a hairline glass edge, which takes the accent when chosen, a little
     * taller than the older Apple pill, as every control in this system is.
     */
    override fun chip(theme: DesignTheme): ChipStyle = ChipStyle(
        container = theme.color(ColorRole.SurfaceContainer),
        selectedContainer = theme.color(ColorRole.Primary),
        content = theme.color(ColorRole.OnSurface),
        selectedContent = theme.color(ColorRole.OnPrimary),
        borderWidth = 1.dp,
        borderColor = theme.color(ColorRole.OutlineVariant).copy(alpha = 0.5f),
        selectedBorderColor = Color.Transparent,
        shape = theme.shape(ShapeRole.Full),
        height = 34.dp,
        horizontalPadding = theme.space(SpaceRole.Md),
        iconGap = 6.dp,
        typeRole = TypeRole.Label,
        leadingCheck = false,
        pressedAlpha = 0.7f,
        disabledAlpha = 0.4f,
    )

    /**
     * The prominent bar action: a round button tinted with the accent at the trailing end
     * of the bar, lifted a little off it. It is on the bar, not over the page.
     */
    override fun floatingAction(widthClass: WidthClass, theme: DesignTheme): FloatingActionStyle =
        FloatingActionStyle(
            placement = FloatingActionPlacement.BarEnd,
            form = FloatingActionForm.Disc,
            container = theme.color(ColorRole.Primary),
            content = theme.color(ColorRole.OnPrimary),
            shape = theme.shape(ShapeRole.Full),
            size = 44.dp,
            horizontalPadding = theme.space(SpaceRole.Sm),
            elevation = 2.dp,
            borderWidth = 0.dp,
            borderColor = Color.Transparent,
            typeRole = TypeRole.Label,
            inset = theme.space(SpaceRole.Sm),
            pressedAlpha = 0.7f,
        )
}

/**
 * How wide this language's sidebar is.
 *
 * Measured off the application the chat sample is drawn from. It was 260 here, and beside
 * the reference at 230 the extra thirty read as a generic application menu rather than
 * that product's dense one.
 */
private val SIDEBAR_WIDTH = 230.dp

/**
 * The three window button colours the Apple systems use, shared because they are the
 * same three buttons in both languages: the glass window in the reference screens carries
 * exactly the discs the flat one does.
 */
val TRAFFIC_RED = Color(0xFFFF5F57)
val TRAFFIC_AMBER = Color(0xFFFEBC2E)
val TRAFFIC_GREEN = Color(0xFF28C840)
