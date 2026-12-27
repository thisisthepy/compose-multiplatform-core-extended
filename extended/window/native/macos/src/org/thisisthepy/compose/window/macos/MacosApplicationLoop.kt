@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package org.thisisthepy.compose.window.macos

import kotlinx.cinterop.ObjCAction
import platform.AppKit.NSApplication
import platform.AppKit.NSApplicationTerminateReply
import platform.AppKit.NSApplicationWillFinishLaunchingNotification
import platform.AppKit.NSEvent
import platform.AppKit.NSEventTypeApplicationDefined
import platform.AppKit.NSMenu
import platform.AppKit.NSMenuItem
import platform.AppKit.NSRunningApplication
import platform.AppKit.NSTerminateCancel
import platform.AppKit.NSTerminateNow
import platform.AppKit.postEvent
import platform.CoreGraphics.CGPointMake
import platform.Foundation.NSAppleEventDescriptor
import platform.Foundation.NSAppleEventManager
import platform.Foundation.NSDefaultRunLoopMode
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSRunLoop
import platform.Foundation.NSSelectorFromString
import platform.Foundation.performInModes
import platform.darwin.NSObject

/**
 * How an application that runs in `NSApplication.run()` ends: [end] and every request to quit
 * make `run` return, so what the application does after its loop is done.
 *
 * AppKit's own answer to a quit is `terminate:`, which calls `exit` inside `run`. A quit comes
 * from the Dock, a logout and a shutdown as the quit Apple event, and from the application menu.
 * [install] takes the event before AppKit does. It is not refused: `applicationShouldTerminate`
 * answering "cancel" to a logout stops the logout.
 */
object MacosApplicationLoop {
    /** Whether the loop ends, or has ended, because someone asked the application to quit. */
    var quitRequested: Boolean = false
        private set

    /** Whether [end] was called. `NSApplication` then says it is not running, though `run` has yet to return. */
    private var ending = false

    // AppKit and the Apple event manager hold their targets weakly.
    private var target: MacosQuitTarget? = null

    /**
     * Takes the quit Apple event and gives the application its menu, Hide and Quit, under [name].
     * Called before `NSApplication.run()`, on the main thread; calling it again does nothing. An
     * application that has a main menu already keeps it.
     */
    fun install(name: String = applicationName()) {
        if (target != null) return
        val app = NSApplication.sharedApplication()
        val quit = MacosQuitTarget()
        target = quit
        // AppKit puts its own handler in place while the application launches, after this call.
        // The notification comes after that; an application that has launched gets ours at once.
        NSNotificationCenter.defaultCenter.addObserverForName(
            name = NSApplicationWillFinishLaunchingNotification,
            `object` = null,
            queue = null,
        ) { _ -> takeQuitEvent(quit) }
        takeQuitEvent(quit)
        if (app.mainMenu == null) app.mainMenu = applicationMenu(name, quit)
    }

    /** Asks the application to quit, as its menu does. */
    fun quit() {
        val app = NSApplication.sharedApplication()
        if (!app.running && !ending) {
            // Whoever pumps events by hand has no `run` to return from. A loop on its way out,
            // asked again, does.
            app.terminate(null)
            return
        }
        quitRequested = true
        end()
    }

    /** Makes `NSApplication.run()` return, whatever is open over the application's windows. */
    fun end() {
        ending = true
        val app = NSApplication.sharedApplication()
        // `stop` ends the innermost loop. Inside a modal panel's that is the panel's, so the
        // application's own is stopped once it is back in charge.
        val inPanel = app.modalWindow != null
        app.stop(null)
        // It takes effect once the loop has handled an event, so one is posted for it.
        NSEvent.otherEventWithType(
            type = NSEventTypeApplicationDefined,
            location = CGPointMake(0.0, 0.0),
            modifierFlags = 0u,
            timestamp = 0.0,
            windowNumber = 0L,
            context = null,
            subtype = 0,
            data1 = 0L,
            data2 = 0L,
        )?.let { app.postEvent(it, atStart = true) }
        if (inPanel) NSRunLoop.mainRunLoop.performInModes(listOf(NSDefaultRunLoopMode)) { end() }
    }

    /**
     * What an application delegate answers to `applicationShouldTerminate`: code in the process
     * that calls `terminate:` goes the same way as every other quit.
     */
    fun shouldTerminate(sender: NSApplication): NSApplicationTerminateReply {
        if (!sender.running) return NSTerminateNow
        quit()
        return NSTerminateCancel
    }

    /** For a test that runs the loop more than once in one process. */
    internal fun forgetQuit() {
        quitRequested = false
        ending = false
    }

    private fun takeQuitEvent(quit: MacosQuitTarget) {
        NSAppleEventManager.sharedAppleEventManager().setEventHandler(
            quit,
            andSelector = NSSelectorFromString("quit:withReplyEvent:")!!,
            forEventClass = CORE_EVENT_CLASS,
            andEventID = QUIT_APPLICATION,
        )
    }
}

/** `kCoreEventClass`, 'aevt'. */
internal const val CORE_EVENT_CLASS: UInt = 0x61657674u

/** `kAEQuitApplication`, 'quit'. */
internal const val QUIT_APPLICATION: UInt = 0x71756974u

/** What the Dock and the menu bar call this application. */
internal fun applicationName(): String =
    NSRunningApplication.currentApplication.localizedName ?: NSProcessInfo.processInfo.processName

/** What the quit Apple event and the menu's Quit are sent to. */
internal class MacosQuitTarget : NSObject() {
    @ObjCAction
    fun quit(event: NSAppleEventDescriptor?, withReplyEvent: NSAppleEventDescriptor?) = MacosApplicationLoop.quit()

    @ObjCAction
    fun quitFromMenu(sender: NSObject?) = MacosApplicationLoop.quit()
}

/** The menu bar of an application that gave none: the application's own menu, with Hide and Quit. */
internal fun applicationMenu(name: String, quit: MacosQuitTarget): NSMenu {
    val menu = NSMenu(title = name)
    menu.addItem(NSMenuItem(title = "Hide $name", action = NSSelectorFromString("hide:"), keyEquivalent = "h"))
    menu.addItem(NSMenuItem.separatorItem())
    val item = NSMenuItem(title = "Quit $name", action = NSSelectorFromString("quitFromMenu:"), keyEquivalent = "q")
    item.target = quit
    menu.addItem(item)
    val bar = NSMenu(title = "")
    val holder = NSMenuItem(title = name, action = null, keyEquivalent = "")
    holder.submenu = menu
    bar.addItem(holder)
    return bar
}
