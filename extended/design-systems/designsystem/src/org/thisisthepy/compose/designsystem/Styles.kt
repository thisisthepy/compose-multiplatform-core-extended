package org.thisisthepy.compose.designsystem

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

/** The grip a system draws on a split pane's divider, where it draws one. */
@Immutable
data class SplitHandle(
    /** Across the divider. */
    val thickness: Dp,
    /** Along the divider. */
    val length: Dp,
    val color: Color,
    val shape: Shape,
)

/** Everything a split pane needs from the design system, answered in one call. */
@Immutable
data class SplitPaneStyle(
    val presentation: SplitPanePresentation,
    /** The side pane's width where the application did not say one. */
    val defaultWidth: Dp,
    /** The narrowest and widest the side pane may be dragged where the application did not say. */
    val minWidth: Dp,
    val maxWidth: Dp,
    /**
     * The narrowest the body may become beside the side pane. Below it, two columns are
     * not an answer in any system, and the side pane is laid over the body instead.
     */
    val bodyMinWidth: Dp,
    /** How far past its minimum the side pane has to be dragged before it folds. */
    val collapseDistance: Dp,
    /** How far one arrow key moves the divider. */
    val keyStep: Dp,
    /** The visible line between the panes. Zero for none. */
    val lineWidth: Dp,
    val lineColor: Color,
    /** A grip on the divider, or null where the line alone is the divider. */
    val handle: SplitHandle?,
    /** How wide the strip that takes a drag is. Usually wider than what is drawn. */
    val grabWidth: Dp,
    /** Whether the pointer shows the left and right resize shape over the divider. */
    val resizeCursor: Boolean,
    /** What the side pane is filled with. Transparent leaves it the page. */
    val sideBackground: Color,
    /** What is laid over the body behind a side pane drawn over it. */
    val scrim: Color,
    /** Whether the body shown on its own carries a back button this system draws. */
    val backButton: Boolean,
    /** Whether a swipe in from the leading edge of the body goes back. */
    val edgeSwipeBack: Boolean,
    /** The ring around the divider when the keyboard has it. */
    val focusRing: Color,
)

/** Everything a badge needs from the design system, answered in one call. */
@Immutable
data class BadgeStyle(
    val placement: BadgePlacement,
    /**
     * The largest count written out in full. Above it the mark reads as this number and a
     * plus. Null where this system writes every count out.
     */
    val maxCount: Int?,
    /** The height of a mark that carries a count or a word. It is never narrower. */
    val height: Dp,
    /** The diameter of a mark that carries neither. */
    val dotSize: Dp,
    val horizontalPadding: Dp,
    val shape: Shape,
    val labelSize: TextUnit,
    val labelWeight: FontWeight,
    /**
     * How far an overlapping mark is moved from being centred on the corner. Negative x
     * moves it in towards the start, positive y moves it down onto the child.
     */
    val offsetX: Dp,
    val offsetY: Dp,
    /** A ring around the mark that separates it from what it overlaps. Zero for none. */
    val ringWidth: Dp,
    val ring: Color,
    /** The room between the thing and a trailing mark. */
    val gap: Dp,
) {
    /** What a count reads as here: written out, or cut at this system's ceiling. */
    fun label(count: Long): String {
        val ceiling = maxCount ?: return count.toString()
        return if (count > ceiling) "$ceiling+" else count.toString()
    }
}

/** Which end of the caption the window buttons sit at. */
enum class CaptionSide { Start, End }

/** Where the window's title sits along the caption. */
enum class CaptionTitleAlignment { Start, Center }

/**
 * How the window's own caption is drawn: the three buttons, and where the title sits.
 *
 * All seven systems are described by one shape, because the differences between them are
 * differences of value rather than of kind: a disc at the leading edge that shows its
 * glyph only under the pointer, a wide rectangle at the trailing edge that turns red when
 * the pointer is on close, a grey circle, a bare glyph. What none of them disagree about
 * is that there are three buttons and what each one does.
 *
 * None of it is the application's to set. A window button's shape is the platform's and its
 * colours the design system's, and an application that could recolour one would be
 * deciding for whichever platform it ended up on.
 */
@Immutable
data class CaptionStyle(
    val side: CaptionSide,
    /** Wider than it is tall on the systems that give a button a hover zone. */
    val buttonWidth: Dp,
    val buttonHeight: Dp,
    val shape: Shape,
    /** What each button is filled with when the pointer is elsewhere. */
    val minimiseContainer: Color,
    val maximiseContainer: Color,
    val closeContainer: Color,
    val hover: Color,
    /** Close is the button most of these systems colour differently under the pointer. */
    val closeHover: Color,
    val glyph: Color,
    val closeHoverGlyph: Color,
    val glyphStroke: Dp,
    /**
     * Whether the glyph is drawn when the pointer is elsewhere.
     *
     * False on the one system whose buttons are coloured discs: their colour is what says
     * which is which, and the marks inside appear only when the pointer is over the set.
     */
    val glyphAtRest: Boolean,
    val spacing: Dp,
    val edgePadding: Dp,
    val titleAlignment: CaptionTitleAlignment,
    /**
     * How tall the caption is where the application draws it.
     *
     * Windows and Linux. Zero means the design system has nothing to say and the caption
     * is whatever it was, which is what every system answered before the two title bar
     * modes existed.
     */
    val height: Dp = 0.dp,
    /**
     * The fill under a button while it is held. Transparent means the system has no
     * pressed fill of its own and the hover fill stays.
     */
    val pressed: Color = Color.Transparent,
    /** The fill under close while it is held, where the system reddens close on hover. */
    val closePressed: Color = Color.Transparent,
    /**
     * Whether the buttons sit at the top of a caption taller than they are, rather than in the
     * middle of it. Windows keeps its own there, so the corner of a maximised window closes it.
     */
    val buttonsAtTop: Boolean = false,
)

/**
 * What marks the selected destination.
 *
 * The three systems disagree, visibly: Material puts a filled pill behind the icon, Fluent
 * draws a short bar along the leading edge of the row, and a Cupertino tab bar marks the
 * selection with colour alone. A widget that only knew "selected" could not produce any of
 * the three on purpose.
 */
enum class NavigationIndicator { Pill, LeadingEdgeBar, None }

/**
 * How much of a destination the mark covers.
 *
 * Material's pill sits behind the icon and the label hangs below it, outside the fill.
 * A Plasma sidebar row, a Deepin lozenge and an Adwaita view switcher button all cover
 * the whole destination and write the label on the fill. The two are not interchangeable:
 * a label coloured to read on the mark, drawn beside a mark that does not reach it, comes
 * out white on white.
 */
enum class NavigationExtent { Icon, Destination }

/** Which of its three shapes a set of destinations has taken. */
enum class NavigationPresentation {
    /** A bar across the bottom of the window, destinations side by side. */
    Bar,

    /** A narrow column down the leading edge. */
    Rail,

    /** A wide column down the leading edge, labels beside their icons. */
    Drawer,

    /**
     * Not on the screen, with a button that brings it back over the page.
     *
     * What every macOS sidebar does when there is no room for it, and the only one of
     * these four where the page has the whole window. The button belongs with the window's
     * own buttons where the platform hands its caption over.
     */
    PutAway,

    /**
     * Not on the screen, and nothing to bring it back.
     *
     * No design system answers this. It is what an application gets in a compact window
     * when it chose to draw its own way to the destinations, the way the task list's
     * reference does with a back button floating over the page.
     */
    Hidden,
}

/**
 * How one presentation of a set of destinations is drawn.
 *
 * All three presentations are described by one style, because they are one concept: what
 * changes between them is where the strip sits and how much room a destination gets, not
 * what a destination is.
 */
@Immutable
data class NavigationStyle(
    val presentation: NavigationPresentation,
    val container: Color,
    val content: Color,
    val selectedContent: Color,
    /** What is drawn behind or beside the selected destination. */
    val indicator: Color,
    val indicatorShape: Shape,
    val indicatorKind: NavigationIndicator,
    /** Whether that mark covers the icon alone or the whole destination. */
    val indicatorExtent: NavigationExtent = NavigationExtent.Icon,
    /**
     * The ink a group's heading is set in, or null to take a quieter shade of the rows'.
     *
     * Named where the rows are set in the reading ink, because then there is a role for
     * this and a fraction of black is not it.
     */
    val headingContent: Color? = null,
    /**
     * The ink a destination's count is set in at the end of a sidebar row: the platform's
     * secondary ink, quieter than the label it follows. A bar and a rail badge the icon
     * instead, in the design system's badge.
     */
    val countContent: Color,
    /**
     * The same count on the selected row, chosen to read on whatever marks that row: the
     * secondary ink where the mark is faint or beside the row, the ink made for the accent
     * where the row is filled with it.
     */
    val selectedCountContent: Color,
    /** The hairline between the destinations and the screen, null where there is none. */
    val separator: Color?,
    val barHeight: Dp,
    val railWidth: Dp,
    val drawerWidth: Dp,
    val itemSpacing: Dp,
    val itemPadding: Dp,
    /** Whether a rail, which is narrow, still writes the label under the icon. */
    val labelInRail: Boolean,
    val typeRole: TypeRole,
    /**
     * The weight a drawer's rows are set in, or null to take the rung's own.
     *
     * Named where the rung a sidebar row borrows is heavier than a row should be. The
     * rungs that label something are set heavier in the systems that draw on glass,
     * because a label on a translucent surface competes with whatever shows through it,
     * and that reasoning is about the label on a button, a segment or a section head. A
     * sidebar row is not labelling a control; it is a line in a list you read.
     */
    val destinationWeight: FontWeight? = null,
    /** Optional page gradient behind both the destinations and their content. */
    val pageGradientStart: Color? = null,
    val pageGradientEnd: Color? = null,
    /**
     * What the strip is made of when it floats, or null for a strip painted [container]
     * straight onto the window's edge.
     */
    val stripMaterial: SurfaceMaterial? = null,
    /** The outline of a floating strip. A strip on the window's edge has none. */
    val stripShape: Shape = RectangleShape,
    /**
     * The exponent of a floating strip's corner when it is cut concentric with the
     * window's, or null for a strip whose outline is [stripShape] alone.
     *
     * The window's radius is the system's and is only known once the window is open, so
     * the rules say how the corner is cut and the strip takes the radius from the window.
     * [stripShape] stands where the window reports no radius.
     */
    val stripCornerExponent: Double? = null,
    /**
     * How far a floating strip stands off the edges of the window it is laid along.
     *
     * Zero is a strip attached to the edge, which is what every system but one draws. A
     * bar keeps this much room at its sides and under it; a rail or a drawer at its
     * leading edge, top and bottom.
     */
    val floatingInset: Dp = 0.dp,
    /**
     * Whether a rail or a drawer runs to the top of the window and carries the window
     * buttons on its own surface.
     *
     * Where it does, the strip is the top of the window on its side, the caption is laid
     * out inside it, and the page beside it starts its own content clear of the caption
     * without a band of page colour across the top of the whole window.
     */
    val carriesCaption: Boolean = false,
    /**
     * Whether the page gradient runs behind a rail or a drawer as well as behind the page.
     *
     * True where the strip is translucent over the page, so it takes the page's colour.
     * False where the strip sits straight on the window's own backdrop instead, and the
     * page is painted only beside it.
     */
    val pageBehindStrip: Boolean = true,
    /**
     * How far down the page the gradient's first colour holds before it starts to turn,
     * as a fraction of the page's height. Zero is an even gradient from top to bottom.
     */
    val pageGradientHold: Float = 0f,
    /**
     * The gap between one destination and the next down a rail or a drawer, or null to
     * use [itemSpacing]. Separate because [itemSpacing] is also the gap between an icon
     * and its label, and a drawer wants the rows closer together than that.
     */
    val destinationGap: Dp? = null,
    /**
     * The room the strip keeps around its destinations, or null to use [itemPadding].
     *
     * Separate because the two are measured against different things. The strip's own
     * inset is what sets how far the selected row's mark stops short of the panel's edge,
     * and the room inside a row is what sets where the icon column falls; a sidebar that
     * uses one number for both puts its icons wherever its mark happens to want to stop.
     */
    val stripPadding: Dp? = null,
    /**
     * The colour that rises from the window's two bottom corners, or null for a page whose
     * wash is level all the way across.
     *
     * A wash that turns at the same height at every horizontal position is a band, and a
     * band reads as a fill rather than as light. Measured across the reference, the height
     * its wash begins at runs from six hundred and forty two under the middle of the window
     * to four hundred and ninety six at the trailing edge: two glows anchored in the bottom
     * corners, arcing up over a level ramp.
     */
    val pageCornerGlow: Color? = null,
    /**
     * The room inside one drawer row, from the row's edge to its icon, or null to use
     * [itemPadding].
     */
    val destinationInset: Dp? = null,
    /**
     * How tall one drawer row is, or null to let what it holds decide.
     *
     * A row with an icon and a row with only a name are not the same height when nothing
     * says they are, and a list whose rows are two heights has no rhythm.
     */
    val destinationHeight: Dp? = null,
    /**
     * Whether the bar floats over the page rather than standing under it: a capsule held
     * off the window's edges by [floatingInset], with the page running on beneath it. Set
     * where the application chose a floating bar for a compact window, never by a design
     * system's own answer.
     */
    val floating: Boolean = false,
)

/** The edge a sheet comes in from. */
enum class SheetEdge { Bottom, End }

/**
 * How a sheet is drawn, and where it comes from.
 *
 * Nothing here is sent by the application, including the edge: the toolkit measured the window,
 * so the toolkit decides.
 */
@Immutable
data class SheetStyle(
    val edge: SheetEdge,
    val container: Color,
    val content: Color,
    val shape: Shape,
    val elevation: Dp,
    val scrim: Color,
    /** The grab handle a sheet draws along its dragging edge, null where none is drawn. */
    val handle: Color?,
    /** How much of the window a sheet entering from the side takes. */
    val widthFraction: Float,
    /** How much of the window a sheet entering from the bottom takes. */
    val heightFraction: Float,
    val padding: Dp,
    val borderWidth: Dp,
    val borderColor: Color,
    /**
     * The space kept above and below the handle, where the system's own sheet specifies one.
     * Null means the sheet's [padding]: a handle sits in the padding the content would have
     * had, and the content starts that far below it.
     */
    val handleGap: Dp? = null,
    /**
     * How far below the top safe area a bottom sheet stops when it is opened out to its
     * large resting height, so a strip of the page stays in sight above it.
     */
    val largeDetentMargin: Dp = SHEET_LARGE_DETENT_MARGIN,
)

/** The room a sheet at its large resting height leaves above itself where a system names none. */
val SHEET_LARGE_DETENT_MARGIN: Dp = 16.dp

/**
 * Where a transient message appears.
 *
 * Four rather than one, because this is a place the systems genuinely disagree: Material
 * puts a snackbar low and to the leading side, GNOME centres a toast along the bottom
 * edge, Windows and Apple slide a banner in from the top corner, and Deepin drops a
 * lozenge in at the top middle. A widget that could only be told "show a message" would
 * have to pick one of the four for everybody.
 */
enum class MessagePlacement { BottomStart, BottomCenter, TopCenter, TopEnd;

    /** True where the message sits along the window's top edge. */
    val atTop: Boolean get() = this == TopCenter || this == TopEnd
}

/**
 * How a transient message is drawn and how long it stays.
 *
 * The durations are part of this because they are part of the design language, and because
 * the alternative is the application holding a timer for an animation it cannot see.
 */
@Immutable
data class MessageStyle(
    val container: Color,
    val content: Color,
    val actionContent: Color,
    val shape: Shape,
    val elevation: Dp,
    val placement: MessagePlacement,
    val horizontalPadding: Dp,
    val verticalPadding: Dp,
    /** How far the message sits from the window's edges. */
    val inset: Dp,
    val shortMillis: Int,
    val longMillis: Int,
    val borderWidth: Dp,
    val borderColor: Color,
    val typeRole: TypeRole,
)

/**
 * The design system's state transition timing.
 *
 * The four named lengths are what a node's declared importance resolves to. A screen says
 * how much a change matters and never how many milliseconds it takes, because Material's
 * emphasized curve and Cupertino's softer, shorter one are different answers to the same
 * question and the screen is not the place to settle it.
 */
@Immutable
data class Motion(
    val pressMillis: Int,
    val releaseMillis: Int,
    val easing: Easing,
    /** How long a pointer rests on something before its explanation appears. */
    val tooltipDelayMillis: Int = 500,
    val quickMillis: Int = pressMillis,
    val standardMillis: Int = releaseMillis,
    val slowMillis: Int = releaseMillis * 2,
    val emphasizedMillis: Int = releaseMillis * 3 / 2,
    /** The curve for the one role that is allowed its own, and the same curve otherwise. */
    val emphasizedEasing: Easing = easing,
) {

    /** How long a change of this importance runs for. Instant is a change with no run. */
    fun millis(role: MotionRole): Int = when (role) {
        MotionRole.Instant -> 0
        MotionRole.Quick -> quickMillis
        MotionRole.Standard -> standardMillis
        MotionRole.Slow -> slowMillis
        MotionRole.Emphasized -> emphasizedMillis
    }

    fun easing(role: MotionRole): Easing =
        if (role == MotionRole.Emphasized) emphasizedEasing else easing

    /**
     * The spec a change of this importance runs on.
     *
     * A zero length tween finishes inside the frame it starts in, which is what a system
     * asked to reduce motion gets for every role, and what `Instant` means anyway.
     */
    fun <T> spec(role: MotionRole): FiniteAnimationSpec<T> =
        tween(millis(role), easing = easing(role))
}

/**
 * A line along a field's bottom edge, which is what Material and Fluent thicken when the
 * caret goes in.
 *
 * Null on the systems that mark focus with the box instead. Separate from the box because
 * Fluent draws both: a grey rectangle that stays grey, and a bottom line that goes accent.
 */
@Immutable
data class FieldUnderline(
    val color: Color,
    val focusedColor: Color,
    val width: Dp,
    val focusedWidth: Dp,
)

@Immutable
data class FieldStyle(
    val container: Color,
    val containerFocused: Color,
    /** The box around the field. A zero width is no box, not a hairline. */
    val border: Color,
    val borderFocused: Color,
    val borderWidth: Dp,
    val borderWidthFocused: Dp,
    val underline: FieldUnderline?,
    val shape: Shape,
    val horizontalPadding: Dp,
    val verticalPadding: Dp,
    val cursor: Color,
    /** How tall an empty single line field is before anything is typed into it. */
    val minHeight: Dp,
    /**
     * The fill a field takes when it sits on a glass surface, or null to keep [container].
     *
     * A field inside a glass bar is part of the bar in the systems that draw glass: the
     * composer at the foot of a chat is one capsule with the text in it, not a capsule
     * holding a second, greyer capsule.
     */
    val containerOnGlass: Color? = null,
)

/**
 * The kinds of container the core vocabulary has. A widget emits the role; which colour,
 * corner and height that role means belongs to the design system.
 */
enum class ContainerRole { Card, Surface, TopAppBar, Dialog, Menu, Tooltip }

/**
 * How one container role is drawn.
 *
 * `scrim` is what covers what is behind a modal, and is transparent for the roles that
 * cover nothing. `separator` is the hairline a bar draws under itself, null where the
 * system draws none.
 */
@Immutable
data class ContainerStyle(
    val container: Color,
    val content: Color,
    val shape: Shape,
    val elevation: Dp,
    val borderWidth: Dp,
    val borderColor: Color,
    val horizontalPadding: Dp,
    val verticalPadding: Dp,
    val separator: Color?,
    val scrim: Color,
    val typeRole: TypeRole,
    /**
     * What the container is made of, when the design system has an opinion beyond a flat
     * colour.
     *
     * Null means [container] is painted straight on, which is what Material 3, Fluent and
     * the Linux systems mean by a surface. Liquid Glass answers with glass for the roles
     * that are glass in the window it is drawing into, and with [SurfaceMaterial.Opaque]
     * for the rest; a role that is glass here draws the translucent tint and the lit edge
     * instead of [container], and falls back to the stored opaque colour when the reader
     * has asked for reduced transparency.
     */
    val material: SurfaceMaterial? = null,
    /**
     * Whether this container is drawn as floating pieces rather than as a strip.
     *
     * Only a top app bar asks the question. Where it is true the bar paints nothing
     * across the window: its title sits on the page as it is, and each run of plain
     * actions in it is gathered into a capsule of [material] floating over the page,
     * which is how a toolbar looks in the systems that draw glass.
     */
    val floats: Boolean = false,
    /**
     * How far the floating pieces of a bar stand off the edges of the window, or null to
     * take the space ladder's own step.
     *
     * Named where a window already holds something else off its edge, so that the capsule
     * at one corner and the panel at the other are held off by one measurement rather than
     * by two that happen to be close.
     */
    val floatingInset: Dp? = null,
)

/**
 * How a tab strip is drawn.
 *
 * The three systems disagree about what marks the selection: Material underlines the tab,
 * Cupertino fills the selected segment, Fluent draws a short bar under the label. All three
 * are expressed here, so the widget only has to know which tab is selected.
 */
@Immutable
data class TabsStyle(
    val container: Color,
    val shape: Shape,
    val selectedContent: Color,
    val unselectedContent: Color,
    val selectedContainer: Color,
    val selectedShape: Shape,
    val indicator: Color,
    val indicatorHeight: Dp,
    val indicatorShape: Shape,
    /** True where the mark spans the whole tab, false where it is a short centred bar. */
    val indicatorFillsTab: Boolean,
    val horizontalPadding: Dp,
    val verticalPadding: Dp,
    val typeRole: TypeRole,
)

/**
 * The metrics one icon is drawn to.
 *
 * The geometry of each role is shared, because `Back` means the same thing everywhere. What
 * differs is how it is drawn: Material's heavier stem with flat ends, Cupertino's thin
 * stroke with rounded ends, Fluent's lighter stroke with square ends, each at its own
 * optical size.
 */
@Immutable
data class IconStyle(
    val size: Dp,
    val strokeWidth: Dp,
    val cap: StrokeCap,
    val join: StrokeJoin,
    /**
     * How far back from each corner the line starts to turn, or zero for a corner that is
     * met rather than turned.
     *
     * A join says what happens where two strokes meet at a point; this says that they do
     * not meet at a point at all. The rounded sets draw a frame as a square with its
     * corners cut into arcs a good deal wider than the stroke, and a join cannot say that
     * however round it is.
     */
    val corner: Dp = 0.dp,
)

/** Which of the three toggles is being drawn. */
enum class ToggleRole { Checkbox, RadioButton, Switch }

/**
 * How one toggle is drawn, in both of the states it holds.
 *
 * The unchecked and checked colours are separate fields rather than a second call so the
 * transition between them can be interpolated.
 */
@Immutable
data class ToggleStyle(
    /** The control's own footprint, before anything placed beside it. */
    val size: Dp,
    /** The box, circle or track that holds the state. */
    val container: Color,
    val containerChecked: Color,
    /** The tick, the dot or the thumb that shows it. */
    val mark: Color,
    val markUnchecked: Color,
    val border: Color,
    val borderWidth: Dp,
    val shape: Shape,
    /** A switch's travelling thumb. The other two roles leave it at zero. */
    val thumbSize: Dp,
    val trackWidth: Dp,
    val trackHeight: Dp,
    val disabledAlpha: Float,
)

/**
 * How a slider's track, its filled part and its thumb are drawn.
 *
 * `tick` is null where the system marks no discrete stops, which is the difference
 * between a Material slider and a Cupertino one at a glance.
 */
@Immutable
data class SliderStyle(
    val trackHeight: Dp,
    val track: Color,
    val activeTrack: Color,
    val thumbSize: Dp,
    val thumb: Color,
    val thumbBorder: Color,
    val thumbBorderWidth: Dp,
    val tick: Color?,
)

/** How progress is shown, as a bar or as a ring. */
@Immutable
data class ProgressStyle(
    val thickness: Dp,
    val track: Color,
    val indicator: Color,
    /** Diameter when circular. */
    val diameter: Dp,
    val rounded: Boolean,
    /** One full sweep of the indeterminate animation. */
    val periodMillis: Int,
)

/** How a scroll container draws its scrollbar. */
@Immutable
data class ScrollStyle(
    /** A bar that is always there, rather than one that shows only while scrolling. */
    val persistentScrollbar: Boolean,
    val scrollbarThickness: Dp,
    val scrollbarColor: Color,
)

/** A rule between two things: thin and full width in some systems, inset in others. */
@Immutable
data class DividerStyle(
    val thickness: Dp,
    val color: Color,
    /** How far it is held back from the leading edge. */
    val inset: Dp,
)

/** Everything the selection controls and the indicators need, answered in one call. */
@Immutable
data class ControlsStyle(
    val checkbox: ToggleStyle,
    val radioButton: ToggleStyle,
    val switch: ToggleStyle,
    val slider: SliderStyle,
    val progress: ProgressStyle,
    val divider: DividerStyle,
) {
    fun toggle(role: ToggleRole): ToggleStyle = when (role) {
        ToggleRole.Checkbox -> checkbox
        ToggleRole.RadioButton -> radioButton
        ToggleRole.Switch -> switch
    }
}

/** The way a date is picked. */
enum class DatePresentation {
    /** A month laid out as a grid of days. */
    CalendarGrid,

    /** Scrolling wheels, one per field. */
    Wheel,

    /** A field that opens a calendar over the page. */
    CalendarFlyout,
}

/** The way a time of day is picked. */
enum class TimePresentation {
    /** A clock face the hand is dragged around. */
    Dial,

    /** Scrolling wheels for the hour and the minute. */
    Wheel,

    /** A field with the hour and the minute stepped up and down. */
    Stepper,
}

/** The way one item out of a list is picked. */
enum class ChoicePresentation {
    /** A field that drops a menu below itself. */
    ExposedMenu,

    /** A wheel of the options, with the chosen one in the middle. */
    Wheel,

    /** A field that opens a flyout list over the page. */
    ComboBox,
}

/**
 * Which of the ways of picking this design system uses.
 *
 * There is no application property that can override any of these. A widget that could ask for a
 * wheel would stop being a date and start being a piece of interface design, and the
 * system's own conventions would be the thing that loses.
 */
@Immutable
data class PickerRules(
    val date: DatePresentation,
    val time: TimePresentation,
    val choice: ChoicePresentation,
    /**
     * How tall one row of a wheel is.
     *
     * A wheel shows the chosen value between its neighbours, so this is what decides how
     * much of a window the control takes and how far a finger has to travel for one step.
     * It belongs to the design system for the same reason a button's minimum height does:
     * a roomy language spins a roomy wheel, and one number shared by every system means
     * two systems that both spin a wheel spin an identical one.
     */
    val wheelRowHeight: Dp = DEFAULT_WHEEL_ROW_HEIGHT,
)

/** The row height a system takes when it has no opinion about how roomy a wheel is. */
val DEFAULT_WHEEL_ROW_HEIGHT: Dp = 32.dp

/**
 * How one button variant is drawn. The pressed values are separate fields rather than a
 * second call, so the press animation can interpolate between the two.
 */
@Immutable
data class ButtonStyle(
    val container: Color,
    val pressedContainer: Color,
    val content: Color,
    val pressedContentAlpha: Float,
    val borderWidth: Dp,
    val borderColor: Color,
    val pressedBorderColor: Color,
    /** Fluent's lighter top edge; null where the system has no such stroke. */
    val topHighlight: Color?,
    val shape: Shape,
    val horizontalPadding: Dp,
    val verticalPadding: Dp,
    val minHeight: Dp,
    val typeRole: TypeRole,
    val restElevation: Dp,
    val pressedElevation: Dp,
    /**
     * How much of the button is left when it is disabled.
     *
     * One number for the whole control rather than a disabled colour per variant: four
     * more colours is four more answers every design system owes, and a seventh system
     * would owe them too. Fading the drawn button says the same thing in every system's
     * own palette, because it is that system's palette being faded.
     */
    val disabledAlpha: Float,
)

/**
 * How a chip is drawn, chosen and not.
 *
 * Both states are fields of one style rather than two calls, so a chip that the application has
 * just chosen can move from one to the other without asking the rules again. The chip
 * never decides which of the two it is in: that arrives from the application.
 */
@Immutable
data class ChipStyle(
    val container: Color,
    val selectedContainer: Color,
    val content: Color,
    val selectedContent: Color,
    val borderWidth: Dp,
    val borderColor: Color,
    /** The edge of a chosen chip. Transparent where choosing one drops the line. */
    val selectedBorderColor: Color,
    val shape: Shape,
    val height: Dp,
    val horizontalPadding: Dp,
    /** The room between a glyph and the label. */
    val iconGap: Dp,
    val typeRole: TypeRole,
    /**
     * Whether a chosen chip leads with a tick.
     *
     * Material's filter chip does, which is how it tells a chosen chip from a merely
     * tinted one without colour alone. The pills of the other systems say it with the fill.
     */
    val leadingCheck: Boolean,
    /** How much of the chip is left while it is held down. */
    val pressedAlpha: Float,
    val disabledAlpha: Float,
)

/**
 * Where the one action a screen is about is put.
 *
 * Read by whatever frame the action is in, never by the action itself: a Scaffold and the
 * Box that holds a page both know where their corners and their bar are, and the action
 * does not.
 */
enum class FloatingActionPlacement {
    /** Over the page at its bottom trailing corner, taking none of it. Material's answer. */
    OverPageBottomEnd,

    /** At the trailing end of the top of the page, where a bar's actions are. Apple's plus. */
    BarEnd,

    /**
     * At the leading end of the top of the page, where a command bar or a header bar
     * starts. The Fluent primary command and the GNOME header button sit here.
     */
    BarStart,
}

/** What the action is drawn as. */
enum class FloatingActionForm {
    /** A raised disc, or a rounded square, holding the glyph alone. */
    Disc,

    /**
     * The glyph alone, as a bar button is: on no container at all, or on the quiet fill
     * the system gives a bar's buttons. Never raised.
     */
    Glyph,

    /** A button carrying the glyph and the label side by side. */
    Labelled,
}

/** How the one action a screen is about is drawn, and where its frame puts it. */
@Immutable
data class FloatingActionStyle(
    val placement: FloatingActionPlacement,
    val form: FloatingActionForm,
    val container: Color,
    val content: Color,
    val shape: Shape,
    /** The height, and for a [FloatingActionForm.Disc] the width as well. */
    val size: Dp,
    val horizontalPadding: Dp,
    val elevation: Dp,
    val borderWidth: Dp,
    val borderColor: Color,
    val typeRole: TypeRole,
    /** How far in from the edges of its frame the action is put. */
    val inset: Dp,
    val pressedAlpha: Float,
)

/**
 * The frame around a text field, resting and with the caret in it.
 *
 * Nothing here is sent by the application. A field is one of the places these six languages
 * diverge most visibly, and a screen that painted its own fill and line would be deciding
 * for whichever system it ended up under.
 *
 * The second half of every pair is what the field takes while it has the focus.
 */
/**
 * The shape a field of this height should actually wear.
 *
 * A capsule is a shape for something one line tall. Liquid Glass asks for one, which is
 * right for a search field and wrong for a page: a full corner on an editor that fills
 * the window puts a radius of half the window on it, and the notepad drew its document
 * as an enormous lozenge with the first line of text cut off by the curve.
 *
 * Only the fully round corner is capped, and only where the field takes more than a line.
 * Everything else a design system asked for is left exactly as it asked.
 */
fun FieldStyle.forHeight(multiline: Boolean, theme: DesignTheme): FieldStyle =
    if (multiline && shape == theme.shape(ShapeRole.Full)) {
        copy(shape = theme.shape(ShapeRole.Large))
    } else {
        this
    }
