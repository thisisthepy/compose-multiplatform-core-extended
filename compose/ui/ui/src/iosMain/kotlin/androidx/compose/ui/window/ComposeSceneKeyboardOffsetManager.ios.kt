/*
 * Copyright 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package androidx.compose.ui.window

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRect
import platform.CoreGraphics.CGRectGetMaxY
import platform.CoreGraphics.CGRectGetMinY
import platform.CoreGraphics.CGRectIsEmpty
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIScreen
import platform.UIKit.UIView
import platform.UIKit.UIViewAnimationOptionCurveEaseInOut
import platform.UIKit.UIViewAnimationOptions

internal class ComposeSceneKeyboardOffsetManager(
    private val view: UIView,
    private val keyboardOverlapHeightChanged: (Dp) -> Unit
) : KeyboardVisibilityObserver {
    private var isDisposed: Boolean = false

    fun start() {
        KeyboardVisibilityListener.addObserver(this)

        adjustViewBounds(
            KeyboardVisibilityListener.keyboardFrame,
            KeyboardVisibilityListener.keyboardFrame,
            0.0,
            UIViewAnimationOptionCurveEaseInOut
        )
    }

    fun stop() {
        KeyboardVisibilityListener.removeObserver(this)
    }

    fun dispose() {
        check(!isDisposed) { "ComposeSceneKeyboardOffsetManager is already disposed" }
        isDisposed = true
        stop()
    }

    /**
     * The keyboard animation running now: the view whose frame UIKit animates along the keyboard's
     * curve, and the heights it runs between. One at a time; a new one starts where this one
     * visibly is (JetBrains #3407, #3576, ported).
     */
    private class KeyboardAnimation(
        val view: UIView,
        val previousKeyboardHeight: Double,
        val keyboardHeight: Double,
        val viewBottomIndent: Double,
        val displayLink: DisplayLinkListener,
    )

    private var activeAnimation: KeyboardAnimation? = null

    val isAnimating get() = activeAnimation != null

    override fun keyboardWillShow(
        targetFrame: CValue<CGRect>,
        duration: Double,
        animationOptions: UIViewAnimationOptions
    ) {
    }

    override fun keyboardWillChangeFrame(
        currentFrame: CValue<CGRect>,
        targetFrame: CValue<CGRect>,
        duration: Double,
        animationOptions: UIViewAnimationOptions
    ) {
        adjustViewBounds(
            currentFrame = currentFrame,
            targetFrame = targetFrame,
            duration = duration,
            animationOptions = animationOptions
        )
    }

    override fun keyboardWillHide(
        currentFrame: CValue<CGRect>,
        targetFrame: CValue<CGRect>,
        duration: Double,
        animationOptions: UIViewAnimationOptions
    ) {
        // A preceding willChangeFrame may already have animated to the empty target frame.
        if (!CGRectIsEmpty(currentFrame)) {
            adjustViewBounds(currentFrame, targetFrame, duration, animationOptions)
        }
    }

    private fun adjustViewBounds(
        currentFrame: CValue<CGRect>,
        targetFrame: CValue<CGRect>,
        duration: Double,
        animationOptions: UIViewAnimationOptions
    ) {
        val screen = view.window?.screen ?: return

        val viewBottomIndent = run {
            val screenHeight = screen.bounds.useContents { size.height }
            val composeViewBottomY = screen.coordinateSpace.convertPoint(
                point = CGPointMake(0.0, view.frame.useContents { size.height }),
                fromCoordinateSpace = view.coordinateSpace
            ).useContents { y }
            screenHeight - composeViewBottomY + view.frame.useContents { origin.y }
        }

        animateKeyboard(
            previousKeyboardHeight = keyboardHeight(currentFrame, screen),
            keyboardHeight = keyboardHeight(targetFrame, screen),
            viewBottomIndent = viewBottomIndent,
            duration = duration,
            animationOptions = animationOptions
        )
    }

    /**
     * How far [frame] reaches up from the screen's bottom edge. An empty frame and a keyboard that
     * does not reach the bottom (floating, undocked or split) cover nothing at the bottom.
     */
    private fun keyboardHeight(frame: CValue<CGRect>, screen: UIScreen): Double =
        if (CGRectIsEmpty(frame) || isUndockedKeyboard(frame, screen)) {
            0.0
        } else {
            max(0.0, screen.bounds.useContents { size.height } - CGRectGetMinY(frame))
        }

    private fun isUndockedKeyboard(frame: CValue<CGRect>, screen: UIScreen): Boolean =
        CGRectGetMaxY(frame) < CGRectGetMaxY(screen.bounds) - KEYBOARD_BOTTOM_EDGE_TOLERANCE

    private fun overlap(keyboardHeight: Double, viewBottomIndent: Double): Dp =
        max(0.0, keyboardHeight - viewBottomIndent).dp

    private fun KeyboardAnimation.progress(): Double {
        val layer = view.layer.presentationLayer() ?: return 0.0
        return layer.frame.useContents { size.height / ANIMATION_TARGET_SIZE }
    }

    private fun KeyboardAnimation.keyboardHeight(progress: Double = progress()): Double =
        previousKeyboardHeight + (keyboardHeight - previousKeyboardHeight) * progress

    private fun animateKeyboard(
        previousKeyboardHeight: Double,
        keyboardHeight: Double,
        viewBottomIndent: Double,
        duration: Double,
        animationOptions: UIViewAnimationOptions
    ) {
        // An animation that is interrupted goes on from where it visibly is, not from the target
        // it had (a willHide after a frame change to the shortcut bar).
        val currentKeyboardHeight = activeAnimation?.keyboardHeight() ?: previousKeyboardHeight
        cancelActiveAnimation()

        if (currentKeyboardHeight == keyboardHeight) {
            keyboardOverlapHeightChanged(overlap(keyboardHeight, viewBottomIndent))
            return
        }

        val animationView = UIView()
        view.addSubview(animationView)

        lateinit var animation: KeyboardAnimation
        val displayLink = DisplayLinkListener {
            keyboardOverlapHeightChanged(overlap(animation.keyboardHeight(), viewBottomIndent))
        }
        animation = KeyboardAnimation(
            view = animationView,
            previousKeyboardHeight = currentKeyboardHeight,
            keyboardHeight = keyboardHeight,
            viewBottomIndent = viewBottomIndent,
            displayLink = displayLink,
        )
        activeAnimation = animation

        // Animate view from 0 to [ANIMATION_TARGET_SIZE] and normalize to animation progress with
        // range of [0..1] to follow UIKit animation curve values.
        val animationTargetFrame = CGRectMake(0.0, 0.0, 0.0, ANIMATION_TARGET_SIZE)

        UIView.animateWithDuration(
            duration = duration,
            delay = 0.0,
            options = animationOptions,
            animations = {
                animationView.setFrame(animationTargetFrame)
            },
            completion = { _ -> finishAnimation(animation) }
        )
        displayLink.start()
    }

    /**
     * Ends [animation] at its target, whether or not UIKit reports it finished: an animation UIKit
     * cut short would otherwise leave the inset where its last frame happened to be. One that
     * another has replaced is only cleaned up.
     */
    private fun finishAnimation(animation: KeyboardAnimation) {
        animation.displayLink.invalidate()
        animation.view.removeFromSuperview()
        if (activeAnimation !== animation) return
        activeAnimation = null
        keyboardOverlapHeightChanged(overlap(animation.keyboardHeight, animation.viewBottomIndent))
    }

    private fun cancelActiveAnimation() {
        val animation = activeAnimation ?: return
        activeAnimation = null
        animation.displayLink.invalidate()
        UIView.performWithoutAnimation {
            animation.view.layer.removeAllAnimations()
            animation.view.removeFromSuperview()
        }
    }

    private companion object {
        const val ANIMATION_TARGET_SIZE = 1000.0

        // A docked keyboard's frame can end a fraction of a point short of the screen's bottom.
        const val KEYBOARD_BOTTOM_EDGE_TOLERANCE = 0.5
    }
}
