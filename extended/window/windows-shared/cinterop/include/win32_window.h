#ifndef DXC_WIN32_WINDOW_H
#define DXC_WIN32_WINDOW_H

// The surface of `c/win32_window.c`, `c/win32_file_dialog.c` and `c/win32_notifications.c` and `c/win32_media_controls.c`: what a consumer can call
// and the records it reads back. One header for both consumers. The GraalVM path reaches
// these by symbol name from its Kotlin `@CFunction` wrapper; the Kotlin/Native path runs
// cinterop over this file (`../win32_window.def`) and is linked, by MSVC, against the object
// MSVC compiled from the C. Nothing here includes `windows.h`, so cinterop and any C compiler
// can read it.
//
// The C file declares its records itself and does not include this header, so the two are
// kept in step by c/test/win32_shared_test.c, which links against the object and checks the
// record sizes the Kotlin reader assumes.

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

// What happened in the window, waiting to be read.
//
// A queue and not a call. Calling Kotlin from here would mean the shell deciding when the
// Host runs, and the Host's state belongs to the thread that draws; it is also a call
// that can arrive in the middle of a message the window is still handling, which is a
// place no renderer wants to be resumed. The window writes events down and the renderer
// empties them once a frame, which is the same shape the macOS side already has.
enum {
    DXC_EVENT_POINTER_MOVE = 1,
    DXC_EVENT_POINTER_DOWN = 2,
    DXC_EVENT_POINTER_UP = 3,
    DXC_EVENT_SCROLL = 4,
    DXC_EVENT_KEY_DOWN = 5,
    DXC_EVENT_KEY_UP = 6,
    DXC_EVENT_TEXT_COMMIT = 7,
    DXC_EVENT_TEXT_COMPOSE = 8,
    // Files over the window, let go on it, and gone from it without being let go.
    DXC_EVENT_FILES_ENTERED = 10,
    DXC_EVENT_FILES_DROPPED = 11,
    DXC_EVENT_FILES_EXITED = 12,
    // The Text size setting moved; `x` is the new percent (100 means unchanged, 0 unset).
    DXC_EVENT_TEXT_SCALE_CHANGED = 18,
    // A native view slot took or lost keyboard focus; the slot id is in `key_code`.
    DXC_EVENT_NATIVE_VIEW_FOCUS_IN = 19,
    DXC_EVENT_NATIVE_VIEW_FOCUS_OUT = 20,
    // The pointer came back to the scene from a native view slot, or left it for one, at `x`, `y`.
    DXC_EVENT_POINTER_ENTER = 21,
    DXC_EVENT_POINTER_EXIT = 22,
    // A reader asked a control to do something through UI Automation: `key_code` is the
    // element's id and `code_point` the AccessibleAction. The new value of a SET_VALUE is kept
    // apart, since it can be longer than an event's text, and read with
    // dxc_native_take_accessibility_argument, one per SET_VALUE event, oldest first.
    DXC_EVENT_ACCESSIBILITY_ACTION = 23,
    // A precision touchpad's two-finger scroll as a trackpad pan (#401): the fingers went down,
    // moved (this step's offset in client pixels in x and y, the sign of SCROLL), and lifted.
    // Read through DirectManipulation; a window where it could not be set up sends the wheel
    // messages Windows synthesizes as SCROLL. common's WindowEvent has the same numbers.
    DXC_EVENT_PAN_START = 25,
    DXC_EVENT_PAN_MOVE = 26,
    DXC_EVENT_PAN_END = 27,
    // FR-96: the window can no longer be seen (minimised, or the session locked), or can be
    // seen again. Sent when the first reason begins and when the last one ends; `key_code`
    // holds the DXC_HIDDEN_* bits still in force (0 on WINDOW_SHOWN). common's WindowEvent
    // has the same numbers.
    DXC_EVENT_WINDOW_HIDDEN = 28,
    DXC_EVENT_WINDOW_SHOWN = 29,
};

// Why a window is hidden, the bits of a WINDOW_HIDDEN event's `key_code`.
enum {
    DXC_HIDDEN_MINIMISED = 1,
    DXC_HIDDEN_SESSION_LOCKED = 2,
};

// Room for what an input method is composing, which is a syllable or a word and never a
// document. Declared here as well as on the other desktop because one Kotlin reader reads
// both, and a test compares the two declarations for exactly that reason.
#define DXC_TEXT_BYTES 96

struct dxc_event {
    int32_t kind;
    // In pixels from the top left of the client area, which is what a scene measures in.
    float x;
    float y;
    int32_t buttons;
    int32_t modifiers;
    // The platform's own key number, and the character it would type. Which Compose key
    // that is gets decided on the other side, where the table lives.
    int32_t key_code;
    int32_t code_point;
    // UTF-8, ending at the first zero. Empty for everything that is not text.
    //
    char text[DXC_TEXT_BYTES];
    // When the system says a pointer message happened, GetMessageTime read unsigned, in
    // milliseconds, so a press read after a slow frame still counts towards a double click by
    // when it was made. Zero for everything else, which the scene times on arrival.
    int64_t time_millis;
};

// Room for an element's value: a field's text, or how a ranged control reads.
#define DXC_VALUE_BYTES 256

struct dxc_element {
    int32_t role;
    // In window points from the top left of the client area, as the scene describes it; the
    // window turns them into pixels at its own DPI when UI Automation asks.
    float x;
    float y;
    float width;
    float height;
    char label[DXC_TEXT_BYTES];
    // The scene's id for it, stable while the control exists, or -1 for none. A request from a
    // reader names it, and an element without one cannot be asked to do anything.
    int32_t id;
    // The id of the element it is inside, or -1 for one directly in the window.
    int32_t parent_id;
    // AccessibleState and AccessibleAction bits, as the common module numbers them.
    int32_t states;
    int32_t actions;
    // DXC_ELEMENT_HAS_* below.
    int32_t flags;
    // A slider or progress indicator's range and where it is, with DXC_ELEMENT_HAS_RANGE.
    float range_min;
    float range_max;
    float range_value;
    // UTF-8, ending at the first zero, with DXC_ELEMENT_HAS_VALUE and DXC_ELEMENT_HAS_HINT.
    char value[DXC_VALUE_BYTES];
    char hint[DXC_TEXT_BYTES];
    // For a combobox, the id of the option it points at while focus stays in it, or -1 for none.
    int32_t active_option_id;
    // How many rows a list has, those out of sight included, and which one an item is, from 0;
    // -1 where the scene does not say.
    int32_t row_count;
    int32_t row_index;
};

// What `flags` of an element says.
enum {
    DXC_ELEMENT_HAS_VALUE = 1 << 0,
    DXC_ELEMENT_HAS_RANGE = 1 << 1,
    DXC_ELEMENT_HAS_HINT = 1 << 2,
};

// The roles a scene can describe, as numbers, because a name would be a string
// crossing for every element on every push. Which UIA control type each one is
// is decided here, in one place.
enum {
    DXC_ROLE_GROUP = 0,
    DXC_ROLE_BUTTON = 1,
    DXC_ROLE_TEXT = 2,
    DXC_ROLE_FIELD = 3,
    DXC_ROLE_CHECKBOX = 4,
    DXC_ROLE_IMAGE = 5,
    DXC_ROLE_SWITCH = 6,
    DXC_ROLE_RADIO_BUTTON = 7,
    DXC_ROLE_TAB = 8,
    DXC_ROLE_SLIDER = 9,
    DXC_ROLE_PROGRESS = 10,
    DXC_ROLE_HEADING = 11,
    DXC_ROLE_COMBO_BOX = 12,
    DXC_ROLE_LINK = 13,
    DXC_ROLE_TAB_GROUP = 14,
    DXC_ROLE_OUTLINE = 15,
    DXC_ROLE_OUTLINE_ROW = 16,
    DXC_ROLE_MENU = 17,
    DXC_ROLE_MENU_ITEM = 18,
    DXC_ROLE_LIST = 19,
    DXC_ROLE_LIST_ITEM = 20,
    DXC_ROLE_NAVIGATION = 21,
};

struct dxc_native_window {
    void *window;
    void *device;
    void *queue;
    void *adapter;
    void *swapchain;
};

typedef void (*dxc_draw_frame_fn)(void *isolate_thread);

// Opening the window, and what it is made of.
void dxc_native_window_configure(int32_t resizable, int32_t min_width, int32_t min_height,
                                 int32_t system_chrome, int32_t backdrop);
int32_t dxc_native_window_open(const char *title, int32_t width, int32_t height,
                               struct dxc_native_window *out);
void dxc_native_window_size(void *window_pointer, int32_t *width, int32_t *height, float *scale);
void dxc_native_window_chrome(int32_t full_size_content, int32_t transparent_title_bar,
                              int32_t title_hidden, int32_t unified_toolbar);
void dxc_native_window_caption(void *view_pointer, float *height, float *buttons_width);
void dxc_native_window_title_bar(void *view_pointer, float *out);
// The accessibility bridge's calls, named as on macOS because the native image's shared
// Kotlin declares them. dxc_native_take_accessibility_argument is real here: the new value of
// the oldest DXC_EVENT_ACCESSIBILITY_ACTION with SET_VALUE still to be read, for the selected
// window, as UTF-8 into out, and how many bytes it is; -1 when there is none. When it does
// not fit in capacity nothing is taken and the answer is the size it needs. The other two
// answer nothing on this platform.
int32_t dxc_native_accessibility_active(void);
int32_t dxc_native_take_accessibility_argument(char *out, int32_t capacity);
int32_t dxc_native_accessibility_snapshot(char *out, int32_t capacity);
int32_t dxc_native_ax_api_probe(int32_t *trusted, int32_t *windows);
void dxc_native_window_action(int32_t action);

/** 1 while the window is maximised, so the renderer draws restore rather than maximise. */
int32_t dxc_native_window_is_zoomed(void);
void dxc_native_window_begin_drag(int32_t edge);
void dxc_native_window_configure_app_caption(int32_t enabled);
// The caption strip's height in dip for the next window, 0 for 32 (FR-19.7).
void dxc_native_window_configure_caption_height(int32_t dip);
void dxc_native_set_icon(const uint8_t *rgba, int32_t width, int32_t height);
void dxc_native_install_menu(const char *application_name);

// Frames. The GPU frame is a swapchain buffer; while the window changes size the frame is
// drawn on the CPU into the pixels raster_begin hands out and copied into the window before
// the resize returns (frame_mode says which one is wanted now).
int32_t dxc_native_frame_begin(void *swapchain_pointer, void **texture_out);
void dxc_native_frame_end(void *queue_pointer);
void dxc_native_set_draw_callback(dxc_draw_frame_fn callback, void *isolate_thread);
void dxc_native_set_frame_callback(void *callback, void *isolate_thread);
int32_t dxc_native_frame_mode(void);
// For the resize probe: the handoffs between the composition visual and the redirection surface
// (#319) since the window opened, oldest first, up to max: when each began and ended on the
// performance counter in ms, and where it went (1 to the redirection surface, 0 back to the
// visual). Returns how many were written.
int32_t dxc_native_route_handoffs(double *began, double *ended, int32_t *to_redirection, int32_t max);
int32_t dxc_native_raster_begin(void **pixels, int32_t *row_bytes, int32_t *width, int32_t *height);
void dxc_native_raster_end(void);
// When the frame drawn now will be on the screen, in nanoseconds on the performance counter.
int64_t dxc_native_frame_time_nanos(void);

// Ends what the input method is composing, sending nothing, and copies what it was composing
// into out as UTF-8 (out may be null). Answers the bytes copied, zero where nothing was being
// composed. For a field that has already kept the text, when a key moved the caret off it.
int32_t dxc_native_ime_reset(char *out, int32_t capacity);

// The X11 window's calls, which the native image also carries here. Each answers nothing.
void dxc_native_wake(void);
void dxc_native_window_origin(int32_t *x, int32_t *y);
int32_t dxc_native_window_focused(void);
int64_t dxc_native_resize_serial(void);
void dxc_native_window_server_size(int32_t *width, int32_t *height);

// The message loop and what it heard.
void dxc_native_pump(double seconds);
int32_t dxc_native_window_closed(void);
int32_t dxc_native_poll_event(struct dxc_event *out);

// The Text size slider as a percent (100 to 225), or 0 when it was never set.
int32_t dxc_native_text_scale_percent(void);

// The double-click interval set in the mouse settings, in milliseconds (GetDoubleClickTime).
int64_t dxc_native_double_click_millis(void);

// Input, text and the system's own services.
void dxc_native_set_cursor(int32_t shape);
// The system cursor IDC_* number [idc] (common's CursorShape.win32Idc), or hidden for 0 (FR-47.1).
void dxc_native_set_cursor_id(int32_t idc);
void dxc_native_set_ime_spot(float x, float y);
void dxc_native_set_accessibility(const struct dxc_element *elements, int32_t count,
                                  void *window_pointer);
int32_t dxc_native_clipboard_read(char *out, int32_t capacity);
void dxc_native_clipboard_write(const char *text);
int32_t dxc_native_take_paste(char *out, int32_t capacity);
int32_t dxc_native_dropped_paths(char *out, int32_t capacity);
int32_t dxc_native_context_menu(void *window_pointer, const char *items);
// An entry menu as Windows' own (FR-33.2): common's encodePopupMenu lines, pictures as
// premultiplied RGBA one after the other with width/height pairs, the anchor in client pixels.
// Writes the chosen path ("2/0") to out and answers its length, 0 for nothing chosen, -1 on failure.
int32_t dxc_native_popup_menu(void *window_pointer, const char *lines, const uint8_t *icons,
                              const int32_t *icon_sizes, int32_t icon_count, float x, float y, float width,
                              float height, int32_t rtl, char *out, int32_t capacity);
// Takes an open entry menu down from the application's side.
void dxc_native_popup_menu_close(void);
// The window's own text edit menu: on (flags with bit 1) while a text field has focus, off (0)
// otherwise. A right click, the Menu key or Shift and F10 then put the system's popup up, and
// the entry chosen arrives as Control and X, C, V or A. The bits are in win32_edit_menu.h.
void dxc_native_set_edit_menu(void *window_pointer, int32_t flags);

// Measurement and checks, all switched on by environment variables of the application.
void dxc_native_report_metrics(const char *label);
void dxc_native_debug_resize(void *window_pointer, void *view_pointer, int32_t from_width,
                             int32_t from_height, int32_t to_width, int32_t to_height,
                             int32_t steps, int32_t pause_micros);
void dxc_native_debug_hit_test(void *window_pointer);
void dxc_native_debug_key(void *window_pointer, int32_t key_code, const char *characters);

// Several windows in one process (FR-53). Every call above that names no window runs for the
// selected one: the window opened last, or the one dxc_native_window_select named. A caller
// with several windows selects before it calls. Positions and sizes are screen points at the
// DPI of the window the call is about; the pump serves the whole process, so a caller pumps
// once per turn on any one window.
void dxc_native_window_select(void *window);
// The handle of the window whose message is being handled, so a draw callback finds its window.
int64_t dxc_native_current_window(void);
int32_t dxc_native_window_count(void);
// Where the next window opens; without a call the system chooses.
void dxc_native_window_configure_position(int32_t has_position, int32_t x, int32_t y);
// Closing. Deferred, the system's request to close is kept for take_close_request and the window
// stays until destroy; not deferred, a request closes it, as it always has. Destroying one window
// never ends the process: whether to quit is the application's, through post_quit.
void dxc_native_window_set_close_deferred(int32_t deferred);
int32_t dxc_native_take_close_request(void);
void dxc_native_window_destroy(void *window);
void dxc_native_window_release(void *window);
void dxc_native_post_quit(int32_t code);
int32_t dxc_native_quit_posted(int32_t *code);
// Placement.
void dxc_native_window_set_position(int32_t x, int32_t y);
void dxc_native_window_set_content_size(int32_t width, int32_t height);
int32_t dxc_native_window_bounds(int32_t *x, int32_t *y, int32_t *width, int32_t *height);
void dxc_native_window_set_title(const char *title);
void dxc_native_window_set_min_size(int32_t width, int32_t height);
void dxc_native_window_set_visibility(int32_t visibility);
int32_t dxc_native_system_dark(void);
// Changing the selected window after it opened (FR-53). set_resizable returns 0 with no window;
// set_color_scheme takes 0 follow the system, 1 light, 2 dark and returns 1 when DWM took it;
// caption_dark writes what the caption was last told and returns 1 once a scheme was applied.
int32_t dxc_native_window_set_resizable(int32_t resizable);
int32_t dxc_native_window_set_color_scheme(int32_t scheme);
int32_t dxc_native_window_caption_dark(int32_t *dark);
// Focus. Focus returns 0 when the foreground lock refused and the window flashed instead.
int32_t dxc_native_window_focus(void);
int32_t dxc_native_window_is_active(void);
// What happened since the last call, each reported once: an activation change with the state now,
// a move or resize with the outer frame, and the end of a follow.
int32_t dxc_native_take_activation(int32_t *active);
int32_t dxc_native_take_moved(int32_t *x, int32_t *y, int32_t *width, int32_t *height);
// The pointer and moving a window under it.
int32_t dxc_native_pointer_on_screen(float *x, float *y, int32_t *primary_down);
int32_t dxc_native_follow_start(float anchor_x, float anchor_y);
int32_t dxc_native_take_follow_end(int32_t *cancelled);

// Native views (common's NativeViews): HWNDs the application made, placed in a window above the
// scene. Each call names its window. The view is made against dxc_native_view_parent (the
// window's HWND, 0 once it is closed) and handed over with attach, as slot [id]: hidden, above
// every slot attached before it, and 1 when taken (0 for 0, a window of another process, the
// window or one of its own, a view already in a slot, or an id in use). place gives the slot's
// frame, its ancestors' clip (has_clip) and its holes, five int32_t each: x, y, width, height and
// corner radius, all in client pixels; it and set_visible reach the screen with the next frame.
// focus gives a shown slot the keyboard and focus_scene gives it back to the scene. detach takes
// the view out, hidden and kept: the application destroys it, also after the window closed,
// which detaches every slot. Focus changes arrive as DXC_EVENT_NATIVE_VIEW_FOCUS_IN and _OUT,
// the pointer's moves between the scene and a slot as DXC_EVENT_POINTER_EXIT and _ENTER.
// focused answers 1 and the slot while one has the keyboard.
int64_t dxc_native_view_parent(void *window);
int32_t dxc_native_view_attach(void *window, int32_t id, int64_t handle);
void dxc_native_view_place(void *window, int32_t id, int32_t x, int32_t y, int32_t width, int32_t height,
                           int32_t has_clip, int32_t clip_x, int32_t clip_y, int32_t clip_width,
                           int32_t clip_height, const int32_t *holes, int32_t hole_count);
void dxc_native_view_set_visible(void *window, int32_t id, int32_t visible);
void dxc_native_view_focus(void *window, int32_t id);
void dxc_native_view_focus_scene(void *window);
void dxc_native_view_detach(void *window, int32_t id);
int32_t dxc_native_view_focused(void *window, int32_t *id);

// File open and save dialogs, win32_file_dialog.c: the Common Item Dialog, owned by a window.
// A dialog runs on a thread of its own, so the window goes on pumping and drawing while it is
// open; only input to the owning window waits. Show returns at once, and every dialog it
// started answers exactly once: the answer waits on a list which the thread that pumps reads
// with next and take after each pump (the pump is woken when an answer arrives). Requests are
// the caller's numbers. One dialog per window at a time is the caller's to keep.
enum {
    DXC_FILE_DIALOG_OPEN_FILE = 1,
    DXC_FILE_DIALOG_OPEN_FILES = 2,
    DXC_FILE_DIALOG_OPEN_FOLDER = 3,
    DXC_FILE_DIALOG_OPEN_FOLDERS = 4,
    DXC_FILE_DIALOG_SAVE = 5,
};
enum {
    DXC_FILE_DIALOG_CHOSEN = 1,
    DXC_FILE_DIALOG_CANCELLED = 2,
    // No dialog could be shown, or what was chosen cannot be carried: a path with no UTF-8
    // form, more than 10000 paths or more than 32 MiB of them. Never a part of a selection.
    DXC_FILE_DIALOG_UNAVAILABLE = 3,
};
// 0 when the dialog was started; otherwise nothing was started and no answer comes. Text is
// UTF-8 and empty means the system's choice. filters is one line per file type: the label, a
// tab, and the extensions without dots separated by commas ("Images\tpng,jpg\nAll files");
// no extensions is every file. A save asks before replacing a file and adds the selected
// type's first extension to a name typed without one. Call on the thread that pumps.
int32_t dxc_native_file_dialog_show(void *window, int64_t request, int32_t kind, const char *title,
                                    const char *directory, const char *name, const char *filters,
                                    int32_t default_filter);
// Asks an open dialog to close. Its answer still comes, once, as cancelled. A dialog whose
// owner is destroyed closes the same way by itself.
void dxc_native_file_dialog_cancel(int64_t request);
// The oldest answer not taken: 1 and its request, status, selected type (from 0, -1 for none),
// path count and the bytes take needs. 0 when there is none.
int32_t dxc_native_file_dialog_next(int64_t *request, int32_t *status, int32_t *filter_index,
                                    int32_t *path_count, int32_t *path_bytes);
// Copies the paths of that answer, absolute, UTF-8, a NUL between one and the next, forgets
// the answer and returns the bytes written. -1 when there is no such answer or no room.
int32_t dxc_native_file_dialog_take(int64_t request, char *out, int32_t capacity);

// The toasts, win32_notifications.c. An answer (a press on a toast, a permission) waits in a
// queue for dxc_notify_next_event, and the toasts call the function given to
// dxc_notify_set_wake, from any thread, so the application draws the frame that takes it.
// Nothing is called until one is given; null stops the calls.
void dxc_notify_set_wake(void (*wake)(void));
int32_t dxc_notify_start(void);
void dxc_notify_request_permission(void);
void dxc_notify_refresh_permission(void);
void dxc_notify_post(const char *key, const char *title, const char *body, const char *channel,
                     const char *action1, const char *action2, int32_t urgent);
void dxc_notify_withdraw(const char *key);
void dxc_notify_withdraw_all(void);
int32_t dxc_notify_next_event(char *key, int32_t capacity, int32_t *value);

// The media transport controls, win32_media_controls.c: the media keys and the Now Playing
// flyout, attached to the application's first visible top-level window. A press waits in a
// queue for dxc_media_controls_next_event, and the controls call the function given to
// dxc_media_controls_set_wake, from any thread, so the application draws the frame that takes it.
void dxc_media_controls_set_wake(void (*wake)(void));
// 1 once attached; 0 while there is no shown window or no controls (call again later).
int32_t dxc_media_controls_start(void);
// What is playing: the title (UTF-8, shown as music), playing or paused, the position and
// length in milliseconds (a length of 0 or less: unknown, not seekable) and the rate. Turns
// the controls on. Nothing before start.
void dxc_media_controls_update(const char *title_utf8, int32_t playing, int64_t position_ms,
                               int64_t duration_ms, double rate);
// Turns the controls off and clears what the flyout shows. Nothing before start.
void dxc_media_controls_clear(void);
// The oldest press: 1 play, 2 pause, 3 toggle (Windows sends none), 4 seek to *value ms,
// 5 skip by *value ms (fast forward +15000, rewind -15000). 0 when there is none.
int32_t dxc_media_controls_next_event(int64_t *value);

#ifdef __cplusplus
}
#endif

#endif
