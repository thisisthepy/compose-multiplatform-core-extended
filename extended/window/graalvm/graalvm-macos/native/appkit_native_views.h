// Native view slots for the GraalVM window (#364): NSViews a caller made, each in a container
// above the Metal view in the window's slot root (DxcSlotRoot), placed, cut and hit tested here.
//
// Included by appkit_window.m after the slot root and dxc_scene_view, so the window's statics,
// its event queue and dxc_on_main are in scope. The process has one window, so no entry names
// one. Every entry runs its body on the main thread through dxc_on_main (inline when already
// there, as from a live-resize draw callback); the slot table is touched only there and needs no
// lock. No entry may be called while holding dxc_event_lock.
//
// The twin of the Kotlin/Native window's MacosNativeViews, which is the reference for every
// rule of placement, mask and pointer below. The slot logic over this (which slot exists, what
// changed, focus only to a shown slot, restoring focus when the window is key again) is common's
// NativeViewSlots on the Kotlin side; this only does what it is asked and answers where the
// first responder is (dxc_appkit_native_view_focus_answer).

#ifndef DXC_APPKIT_NATIVE_VIEWS_H
#define DXC_APPKIT_NATIVE_VIEWS_H

// Internal: the first responder or the window's key state may have changed. Never reaches a
// caller: the Kotlin side asks dxc_appkit_native_view_focus_answer and reports what common's slot
// logic makes of it (FOCUS_MAYBE_MOVED_EVENT).
#define DXC_EVENT_FOCUS_MAYBE_MOVED 1000
// The pointer came back to the scene from a slot, and left the scene for one. The same numbers
// as WindowEvent.POINTER_ENTER and POINTER_EXIT.
#define DXC_EVENT_POINTER_ENTER 21
#define DXC_EVENT_POINTER_EXIT 22

struct dxc_nv_rect {
    int32_t x, y, w, h;
};

static inline BOOL dxc_nv_rect_empty(struct dxc_nv_rect r) { return r.w <= 0 || r.h <= 0; }

static inline struct dxc_nv_rect dxc_nv_intersect(struct dxc_nv_rect a, struct dxc_nv_rect b) {
    int32_t left = a.x > b.x ? a.x : b.x;
    int32_t top = a.y > b.y ? a.y : b.y;
    int32_t right = (a.x + a.w) < (b.x + b.w) ? (a.x + a.w) : (b.x + b.w);
    int32_t bottom = (a.y + a.h) < (b.y + b.h) ? (a.y + a.h) : (b.y + b.h);
    struct dxc_nv_rect r = {left, top, right - left > 0 ? right - left : 0, bottom - top > 0 ? bottom - top : 0};
    return r;
}

static inline BOOL dxc_nv_rect_contains(struct dxc_nv_rect r, double px, double py) {
    return !dxc_nv_rect_empty(r) && px >= r.x && px < r.x + r.w && py >= r.y && py < r.y + r.h;
}

/** The radius drawn: never more than half the shorter side (PixelRoundRect.radius). */
static inline int32_t dxc_nv_radius(const int32_t *hole) {
    int32_t shorter = hole[2] < hole[3] ? hole[2] : hole[3];
    int32_t half = shorter / 2;
    int32_t r = hole[4];
    if (r < 0) r = 0;
    return r > half ? half : r;
}

/** Whether the rounded hole (x, y, w, h, radius) holds the pixel position (PixelRoundRect.contains). */
static BOOL dxc_nv_hole_contains(const int32_t *hole, double px, double py) {
    struct dxc_nv_rect rect = {hole[0], hole[1], hole[2], hole[3]};
    if (!dxc_nv_rect_contains(rect, px, py)) return NO;
    double r = dxc_nv_radius(hole);
    if (r <= 0) return YES;
    double cx, cy;
    if (px < rect.x + r) cx = rect.x + r;
    else if (px > rect.x + rect.w - r) cx = rect.x + rect.w - r;
    else return YES;
    if (py < rect.y + r) cy = rect.y + r;
    else if (py > rect.y + rect.h - r) cy = rect.y + rect.h - r;
    else return YES;
    double dx = px - cx, dy = py - cy;
    return dx * dx + dy * dy <= r * r;
}

/**
 * One slot: the caller's view inside, cut to the region's bounds (masksToBounds) and its holes
 * (a mask on the layer). The twin of the Kotlin/Native NativeViewContainer.
 */
@interface DxcSlotContainer : NSView {
@public
    int32_t _slotId;
    NSView *_child;
    // The region last asked for, in window pixels from the top left of the content.
    struct dxc_nv_rect _frame;
    BOOL _hasClip;
    struct dxc_nv_rect _clip;
    int32_t *_holes;
    int32_t _holeCount;
    BOOL _placed;
    // What the region was last placed at, so a scale or height change places it again.
    CGFloat _placedScale;
    CGFloat _placedHeight;
    // The cut the mask was made for, and the one before it with its mask (frame then region).
    NSData *_cut;
    CALayer *_mask;
    NSData *_lastCut;
    CALayer *_lastMask;
}
- (struct dxc_nv_rect)dxcBounds;
- (BOOL)dxcShowsPixelX:(double)px y:(double)py;
@end

/** The slots in the order they were attached, bottom first. Main thread only. */
static NSMutableArray<DxcSlotContainer *> *dxc_nv_slots;

/** The glass behind the window, when it has one, held still while a slot shows. */
static __weak NSVisualEffectView *dxc_nv_backdrop;

/** The window's slot root, or nil when no window is open. Main thread only. */
static __weak DxcSlotRoot *dxc_nv_root;

/** Whether the pointer last moved over a slot rather than the scene. */
static BOOL dxc_nv_pointer_in_slot;

/** Counted for the cost test: masks made, and frames set on a container or a view. */
static int64_t dxc_nv_masks_made;
static int64_t dxc_nv_frames_set;

static void dxc_nv_push(int32_t kind, float x, float y) {
    struct dxc_event record;
    memset(&record, 0, sizeof record);
    record.kind = kind;
    record.x = x;
    record.y = y;
    dxc_push_event(record);
}

/** The first responder or key state may have moved; the Kotlin side asks where it is. */
static void dxc_nv_focus_maybe_moved(void) { dxc_nv_push(DXC_EVENT_FOCUS_MAYBE_MOVED, 0, 0); }

static CGFloat dxc_nv_scale(NSView *view) {
    CGFloat scale = view.window.backingScaleFactor;
    return scale > 0 ? scale : 1;
}

/** Pixels from the top left of the root, for a point in the root's (unflipped) coordinates. */
static void dxc_nv_root_pixels(DxcSlotRoot *root, NSPoint point, double *px, double *py) {
    CGFloat scale = dxc_nv_scale(root);
    *px = point.x * scale;
    *py = (root.bounds.size.height - point.y) * scale;
}

static DxcSlotContainer *dxc_nv_slot(int32_t slot_id) {
    for (DxcSlotContainer *slot in dxc_nv_slots) {
        if (slot->_slotId == slot_id) return slot;
    }
    return nil;
}

/** The slot [responder] is inside, or nil for the scene or anything else. */
static DxcSlotContainer *dxc_nv_slot_of(NSResponder *responder) {
    if (![responder isKindOfClass:[NSView class]]) return nil;
    for (NSView *at = (NSView *)responder; at != nil; at = at.superview) {
        if ([at isKindOfClass:[DxcSlotContainer class]] && [dxc_nv_slots containsObject:(DxcSlotContainer *)at]) {
            return (DxcSlotContainer *)at;
        }
    }
    return nil;
}

static void dxc_nv_apply(DxcSlotContainer *slot, BOOL regionChanged);

@implementation DxcSlotContainer

- (void)dealloc { free(_holes); }

// The root changed size. AppKit's own autoresizing moves the slot by the difference from wherever
// it is, and the scene's view, resized first, may have drawn and placed the slot at the new height
// already: moved again, the slot was off by the whole change in height and stayed there. So it is
// placed from its region instead, which comes out the same however often it is done.
- (void)resizeWithOldSuperviewSize:(NSSize)oldSize {
    (void)oldSize;
    dxc_nv_apply(self, NO);
}

- (struct dxc_nv_rect)dxcBounds {
    return _hasClip ? dxc_nv_intersect(_frame, _clip) : _frame;
}

/** Whether the window pixel shows this slot's view: inside its bounds, outside every hole. */
- (BOOL)dxcShowsPixelX:(double)px y:(double)py {
    if (self.hidden || !_placed) return NO;
    if (!dxc_nv_rect_contains([self dxcBounds], px, py)) return NO;
    for (int32_t index = 0; index < _holeCount; index++) {
        if (dxc_nv_hole_contains(_holes + index * 5, px, py)) return NO;
    }
    return YES;
}

// A click outside the region or in a hole goes to what is beneath: the scene's Metal view.
- (NSView *)hitTest:(NSPoint)point {
    if (self.hidden || self.superview == nil) return nil;
    double px, py;
    DxcSlotRoot *root = (DxcSlotRoot *)self.superview;
    NSPoint inRoot = [root convertPoint:point fromView:self.superview];
    dxc_nv_root_pixels(root, inRoot, &px, &py);
    if (![self dxcShowsPixelX:px y:py]) return nil;
    return [super hitTest:point] ?: self;
}

// The click that brings the window forward reaches the view as well.
- (BOOL)acceptsFirstMouse:(NSEvent *)event { (void)event; return YES; }

// A mouse event the caller's view leaves unhandled stops here, rather than climbing to the
// window's first responder, which may be the scene's view.
- (void)mouseDown:(NSEvent *)event { (void)event; }
- (void)mouseUp:(NSEvent *)event { (void)event; }
- (void)mouseDragged:(NSEvent *)event { (void)event; }
- (void)mouseMoved:(NSEvent *)event { (void)event; }
- (void)rightMouseDown:(NSEvent *)event { (void)event; }
- (void)rightMouseUp:(NSEvent *)event { (void)event; }
- (void)rightMouseDragged:(NSEvent *)event { (void)event; }
- (void)otherMouseDown:(NSEvent *)event { (void)event; }
- (void)otherMouseUp:(NSEvent *)event { (void)event; }
- (void)otherMouseDragged:(NSEvent *)event { (void)event; }
- (void)scrollWheel:(NSEvent *)event { (void)event; }

@end

/**
 * Whether the root point [where] (unflipped, points) shows a shown slot. Asked by the scene's
 * view on every pointer move, so it is the same test as the containers' hitTest:.
 */
static BOOL dxc_nv_covers_point(DxcSlotRoot *root, NSPoint where) {
    if (dxc_nv_slots.count == 0 || root == nil) return NO;
    double px, py;
    dxc_nv_root_pixels(root, where, &px, &py);
    for (DxcSlotContainer *slot in dxc_nv_slots) {
        if ([slot dxcShowsPixelX:px y:py]) return YES;
    }
    return NO;
}

/**
 * What the scene's view does with a pointer move at [locationInWindow]: NO when the move is a
 * slot's and must not reach the scene. The first move onto a slot says the pointer left the
 * scene (POINTER_EXIT); the first move back says it came back (POINTER_ENTER) before the move.
 */
static BOOL dxc_nv_scene_hears_move(NSView *scene, NSPoint locationInWindow) {
    DxcSlotRoot *root = dxc_nv_root;
    if (root == nil || scene.superview != root) return YES;
    NSPoint where = [root convertPoint:locationInWindow fromView:nil];
    BOOL covered = dxc_nv_covers_point(root, where);
    CGFloat scale = dxc_nv_scale(root);
    float x = (float)(where.x * scale);
    float y = (float)((root.bounds.size.height - where.y) * scale);
    if (covered) {
        if (!dxc_nv_pointer_in_slot) {
            dxc_nv_pointer_in_slot = YES;
            dxc_nv_push(DXC_EVENT_POINTER_EXIT, x, y);
        }
        return NO;
    }
    if (dxc_nv_pointer_in_slot) {
        dxc_nv_pointer_in_slot = NO;
        dxc_nv_push(DXC_EVENT_POINTER_ENTER, x, y);
    }
    return YES;
}

/** Holds the backdrop's blur still while a slot shows (MacosNativeViews.backdropFollowsSlots). */
static void dxc_nv_backdrop_follows_slots(void) {
    NSVisualEffectView *effect = dxc_nv_backdrop;
    if (effect == nil) return;
    BOOL shown = NO;
    for (DxcSlotContainer *slot in dxc_nv_slots) {
        if (!slot.hidden) shown = YES;
    }
    NSVisualEffectState state = shown ? NSVisualEffectStateInactive : NSVisualEffectStateFollowsWindowActiveState;
    if (effect.state != state) effect.state = state;
}

/** Sets [view]'s frame through the cheapest call that changes what differs. */
static void dxc_nv_set_frame(NSView *view, NSRect frame) {
    NSRect now = view.frame;
    BOOL moved = !NSEqualPoints(now.origin, frame.origin);
    BOOL resized = !NSEqualSizes(now.size, frame.size);
    if (moved && resized) [view setFrame:frame];
    else if (moved) [view setFrameOrigin:frame.origin];
    else if (resized) [view setFrameSize:frame.size];
    if (moved || resized) dxc_nv_frames_set++;
}

/** Adds the hole (relative to a cut of [height] pixels) to [path] in layer points at [scale]. */
static void dxc_nv_add_hole(CGMutablePathRef path, const int32_t *hole, int32_t height, CGFloat scale) {
    CGFloat w = hole[2] / scale, h = hole[3] / scale;
    CGRect box = CGRectMake(hole[0] / scale, (height - (hole[1] + hole[3])) / scale, w, h);
    CGFloat radius = dxc_nv_radius(hole) / scale;
    CGFloat limit = (w < h ? w : h) / 2 - 1e-6;
    if (radius > limit) radius = limit;
    if (radius > 0) CGPathAddRoundedRect(path, NULL, box, radius, radius);
    else CGPathAddRect(path, NULL, box);
}

/**
 * The cut a region makes at [scale]: bounds size, holes inside the bounds relative to them, and
 * whether they are disjoint. Nil when no hole reaches inside the bounds (MacosNativeViews.cutOf).
 */
static NSData *dxc_nv_cut_of(DxcSlotContainer *slot, CGFloat scale) {
    struct dxc_nv_rect bounds = [slot dxcBounds];
    if (dxc_nv_rect_empty(bounds)) return nil;
    NSMutableData *cut = [NSMutableData data];
    int32_t head[3] = {bounds.w, bounds.h, 0};
    [cut appendBytes:head length:sizeof head];
    [cut appendBytes:&scale length:sizeof scale];
    int32_t inside = 0;
    for (int32_t index = 0; index < slot->_holeCount; index++) {
        const int32_t *hole = slot->_holes + index * 5;
        struct dxc_nv_rect rect = {hole[0], hole[1], hole[2], hole[3]};
        if (dxc_nv_rect_empty(dxc_nv_intersect(rect, bounds))) continue;
        int32_t relative[5] = {hole[0] - bounds.x, hole[1] - bounds.y, hole[2], hole[3], hole[4]};
        [cut appendBytes:relative length:sizeof relative];
        inside++;
    }
    if (inside == 0) return nil;
    // Disjoint when no two holes' rectangles meet (NativeViewRegion.holesAreDisjoint).
    const int32_t *holes = (const int32_t *)((const uint8_t *)cut.bytes + sizeof head + sizeof scale);
    int32_t disjoint = 1;
    for (int32_t i = 0; i < inside && disjoint; i++) {
        for (int32_t j = i + 1; j < inside; j++) {
            struct dxc_nv_rect a = {holes[i * 5], holes[i * 5 + 1], holes[i * 5 + 2], holes[i * 5 + 3]};
            struct dxc_nv_rect b = {holes[j * 5], holes[j * 5 + 1], holes[j * 5 + 2], holes[j * 5 + 3]};
            if (!dxc_nv_rect_empty(dxc_nv_intersect(a, b))) { disjoint = 0; break; }
        }
    }
    ((int32_t *)cut.mutableBytes)[2] = disjoint;
    return cut;
}

/**
 * The mask that makes [cut]: one path filled even-odd when the holes do not touch, an alpha-only
 * image with each hole cleared when they do (MacosNativeViews.mask).
 */
static CALayer *dxc_nv_mask(NSData *cut) {
    const int32_t *head = cut.bytes;
    int32_t width = head[0], height = head[1], disjoint = head[2];
    CGFloat scale;
    memcpy(&scale, (const uint8_t *)cut.bytes + 3 * sizeof(int32_t), sizeof scale);
    const int32_t *holes = (const int32_t *)((const uint8_t *)cut.bytes + 3 * sizeof(int32_t) + sizeof scale);
    int32_t count = (int32_t)((cut.length - 3 * sizeof(int32_t) - sizeof scale) / (5 * sizeof(int32_t)));
    CGRect layerFrame = CGRectMake(0, 0, width / scale, height / scale);
    dxc_nv_masks_made++;
    if (disjoint) {
        CGMutablePathRef path = CGPathCreateMutable();
        CGPathAddRect(path, NULL, layerFrame);
        for (int32_t index = 0; index < count; index++) dxc_nv_add_hole(path, holes + index * 5, height, scale);
        CAShapeLayer *shape = [CAShapeLayer layer];
        shape.frame = layerFrame;
        shape.path = path;
        shape.fillRule = kCAFillRuleEvenOdd;
        CGPathRelease(path);
        return shape;
    }
    // One byte of coverage per backing pixel, cleared under every hole: an overlap of two holes
    // is cleared twice and stays a hole.
    CGContextRef context = CGBitmapContextCreate(NULL, (size_t)width, (size_t)height, 8, (size_t)width, NULL,
                                                 (CGBitmapInfo)kCGImageAlphaOnly);
    if (context == NULL) return nil;
    CGContextSetGrayFillColor(context, 0, 1);
    CGContextFillRect(context, CGRectMake(0, 0, width, height));
    CGContextSetBlendMode(context, kCGBlendModeClear);
    for (int32_t index = 0; index < count; index++) {
        CGMutablePathRef path = CGPathCreateMutable();
        dxc_nv_add_hole(path, holes + index * 5, height, 1);
        CGContextAddPath(context, path);
        CGContextFillPath(context);
        CGPathRelease(path);
    }
    CGImageRef image = CGBitmapContextCreateImage(context);
    CGContextRelease(context);
    CALayer *layer = [CALayer layer];
    layer.frame = layerFrame;
    layer.contents = (__bridge_transfer id)image;
    return layer;
}

/**
 * Puts [slot] where its region says, at the window's scale and the root's height now. Skipped
 * when neither the region nor those changed since the last time (MacosNativeViews.place).
 */
static void dxc_nv_apply(DxcSlotContainer *slot, BOOL regionChanged) {
    DxcSlotRoot *root = dxc_nv_root;
    if (root == nil || !slot->_placed) return;
    CGFloat scale = dxc_nv_scale(root);
    CGFloat height = root.bounds.size.height;
    if (!regionChanged && scale == slot->_placedScale && height == slot->_placedHeight) return;
    slot->_placedScale = scale;
    slot->_placedHeight = height;
    struct dxc_nv_rect frame = slot->_frame;
    struct dxc_nv_rect bounds = [slot dxcBounds];
    dxc_nv_set_frame(slot, NSMakeRect(bounds.x / scale, height - (bounds.y + bounds.h) / scale,
                                      bounds.w / scale, bounds.h / scale));
    // The view keeps the slot's whole frame; the container cuts it to the clip. Both unflipped,
    // so the view's origin is its bottom left corner.
    dxc_nv_set_frame(slot->_child, NSMakeRect((frame.x - bounds.x) / scale,
                                              ((bounds.y + bounds.h) - (frame.y + frame.h)) / scale,
                                              frame.w / scale, frame.h / scale));
    NSData *cut = dxc_nv_cut_of(slot, scale);
    if (!(cut == slot->_cut || [cut isEqualToData:slot->_cut])) {
        CALayer *mask = nil;
        if (cut != nil && [cut isEqualToData:slot->_lastCut]) mask = slot->_lastMask;
        else if (cut != nil) mask = dxc_nv_mask(cut);
        slot->_lastCut = slot->_cut;
        slot->_lastMask = slot->_mask;
        slot->_cut = cut;
        slot->_mask = mask;
        slot.layer.mask = mask;
    }
}

/** Places every slot again after the root's size or the window's scale changed. */
static void dxc_nv_reflow(void) {
    if (dxc_nv_slots.count == 0) return;
    [CATransaction begin];
    [CATransaction setDisableActions:YES];
    for (DxcSlotContainer *slot in dxc_nv_slots) dxc_nv_apply(slot, NO);
    [CATransaction commit];
}

/** Gives the keyboard to the scene if [slot] has it. */
static void dxc_nv_release_focus(DxcSlotContainer *slot) {
    NSWindow *window = slot.window;
    if (window != nil && dxc_nv_slot_of(window.firstResponder) == slot) {
        [window makeFirstResponder:dxc_scene_view(window)];
    }
}

/** Takes [slot] out of the window: its view out of the container, hidden and not released. */
static void dxc_nv_remove(DxcSlotContainer *slot) {
    dxc_nv_release_focus(slot);
    NSView *child = slot->_child;
    child.hidden = YES;
    [child removeFromSuperview];
    slot->_child = nil;
    [slot removeFromSuperview];
    [dxc_nv_slots removeObject:slot];
    if (dxc_nv_slots.count == 0) dxc_nv_pointer_in_slot = NO;
    dxc_nv_backdrop_follows_slots();
}

/** Detaches every slot in attach order: the window is closing, perhaps under the caller. */
static void dxc_nv_detach_all(void) {
    for (DxcSlotContainer *slot in [dxc_nv_slots copy]) dxc_nv_remove(slot);
    dxc_nv_pointer_in_slot = NO;
}

/** The slot root a caller makes its view against, 0 when no window is open. */
int64_t dxc_appkit_native_view_parent_handle(void) {
    __block int64_t handle = 0;
    dxc_on_main(^{
        DxcSlotRoot *root = dxc_nv_root;
        if (root != nil && root.window != nil) handle = (int64_t)(intptr_t)(__bridge void *)root;
    });
    return handle;
}

/**
 * Puts the NSView [handle] into the window as slot [slot_id], hidden, above every slot attached
 * before it. 0 when no window is open, the id is taken, or the handle is no NSView, is the root
 * or the scene, or is already in a slot.
 */
int32_t dxc_appkit_native_view_attach(int32_t slot_id, int64_t handle) {
    __block int32_t attached = 0;
    dxc_on_main(^{
    @autoreleasepool {
        DxcSlotRoot *root = dxc_nv_root;
        if (root == nil || handle == 0 || dxc_nv_slot(slot_id) != nil) return;
        NSObject *object = (__bridge NSObject *)(void *)(intptr_t)handle;
        if (![object isKindOfClass:[NSView class]]) return;
        NSView *view = (NSView *)object;
        if (view == root || view == dxc_scene_view(root.window) || dxc_nv_slot_of(view) != nil) return;
        if (dxc_nv_slots == nil) dxc_nv_slots = [NSMutableArray array];
        DxcSlotContainer *slot = [[DxcSlotContainer alloc] initWithFrame:NSZeroRect];
        slot->_slotId = slot_id;
        slot->_child = view;
        slot.wantsLayer = YES;
        slot.layer.masksToBounds = YES;
        slot.hidden = YES;
        slot.autoresizingMask = NSViewMinYMargin;
        [view removeFromSuperview];
        view.autoresizingMask = 0;
        view.hidden = NO;
        [slot addSubview:view];
        [root addSubview:slot positioned:NSWindowAbove relativeTo:nil];
        [dxc_nv_slots addObject:slot];
        attached = 1;
    }
    });
    return attached;
}

static void dxc_nv_set_region(DxcSlotContainer *slot, BOOL hasFrame, int32_t x, int32_t y, int32_t w, int32_t h,
                              BOOL hasRegion, int32_t has_clip, int32_t cx, int32_t cy, int32_t cw, int32_t ch,
                              const int32_t *holes, int32_t count) {
    if (hasFrame) {
        struct dxc_nv_rect frame = {x, y, w > 0 ? w : 0, h > 0 ? h : 0};
        slot->_frame = frame;
    }
    if (hasRegion) {
        slot->_hasClip = has_clip != 0;
        struct dxc_nv_rect clip = {cx, cy, cw, ch};
        slot->_clip = clip;
        free(slot->_holes);
        slot->_holes = NULL;
        slot->_holeCount = 0;
        if (holes != NULL && count > 0) {
            slot->_holes = malloc((size_t)count * 5 * sizeof(int32_t));
            for (int32_t index = 0; index < count; index++) {
                const int32_t *hole = holes + index * 5;
                if (hole[2] <= 0 || hole[3] <= 0) continue;
                memcpy(slot->_holes + slot->_holeCount * 5, hole, 5 * sizeof(int32_t));
                slot->_holeCount++;
            }
        }
    }
    slot->_placed = YES;
    [CATransaction begin];
    [CATransaction setDisableActions:YES];
    dxc_nv_apply(slot, YES);
    [CATransaction commit];
}

/** Where slot [slot_id] is, in window pixels from the top left of the content. */
void dxc_appkit_native_view_set_frame(int32_t slot_id, int32_t x, int32_t y, int32_t w, int32_t h) {
    dxc_on_main(^{
        DxcSlotContainer *slot = dxc_nv_slot(slot_id);
        if (slot != nil) dxc_nv_set_region(slot, YES, x, y, w, h, NO, 0, 0, 0, 0, 0, NULL, 0);
    });
}

/** What of slot [slot_id] shows: inside the clip when [has_clip], outside the holes (five ints each). */
void dxc_appkit_native_view_set_visible_region(int32_t slot_id, int32_t has_clip, int32_t cx, int32_t cy, int32_t cw,
                                               int32_t ch, const int32_t *holes, int32_t count) {
    dxc_on_main(^{
        DxcSlotContainer *slot = dxc_nv_slot(slot_id);
        if (slot != nil) dxc_nv_set_region(slot, NO, 0, 0, 0, 0, YES, has_clip, cx, cy, cw, ch, holes, count);
    });
}

/** The frame and the visible region of slot [slot_id] in one main-thread hop. */
void dxc_appkit_native_view_place(int32_t slot_id, int32_t x, int32_t y, int32_t w, int32_t h, int32_t has_clip,
                                  int32_t cx, int32_t cy, int32_t cw, int32_t ch, const int32_t *holes,
                                  int32_t count) {
    dxc_on_main(^{
        DxcSlotContainer *slot = dxc_nv_slot(slot_id);
        if (slot != nil) dxc_nv_set_region(slot, YES, x, y, w, h, YES, has_clip, cx, cy, cw, ch, holes, count);
    });
}

/** Shows or hides slot [slot_id]. A hidden slot that had the keyboard gives it back to the scene. */
void dxc_appkit_native_view_set_visible(int32_t slot_id, int32_t visible) {
    dxc_on_main(^{
        DxcSlotContainer *slot = dxc_nv_slot(slot_id);
        if (slot == nil) return;
        if (!visible) dxc_nv_release_focus(slot);
        slot.hidden = visible ? NO : YES;
        dxc_nv_backdrop_follows_slots();
    });
}

/** Gives slot [slot_id]'s view the keyboard. */
void dxc_appkit_native_view_focus(int32_t slot_id) {
    dxc_on_main(^{
        DxcSlotContainer *slot = dxc_nv_slot(slot_id);
        if (slot == nil || slot.hidden || slot.window == nil) return;
        [slot.window makeFirstResponder:slot->_child];
    });
}

/** Gives the keyboard back to the scene's view. */
void dxc_appkit_native_view_focus_scene(void) {
    dxc_on_main(^{
        DxcSlotRoot *root = dxc_nv_root;
        if (root.window != nil) [root.window makeFirstResponder:dxc_scene_view(root.window)];
    });
}

/** Takes slot [slot_id] out of the window; the caller still owns its view. */
void dxc_appkit_native_view_detach(int32_t slot_id) {
    dxc_on_main(^{
        DxcSlotContainer *slot = dxc_nv_slot(slot_id);
        if (slot != nil) dxc_nv_remove(slot);
    });
}

/**
 * Where the keyboard focus is, read on the main thread: -2 outside (the window is not key), -1
 * the scene (or anything else in the window), else the id of the slot the first responder is in.
 */
int32_t dxc_appkit_native_view_focus_answer(void) {
    __block int32_t answer = -2;
    dxc_on_main(^{
        DxcSlotRoot *root = dxc_nv_root;
        if (root.window == nil || !atomic_load(&dxc_window_key)) return;
        DxcSlotContainer *slot = dxc_nv_slot_of(root.window.firstResponder);
        answer = slot != nil ? slot->_slotId : -1;
    });
    return answer;
}

#endif
