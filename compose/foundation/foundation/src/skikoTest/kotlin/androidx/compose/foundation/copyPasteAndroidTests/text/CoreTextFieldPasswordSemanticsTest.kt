/*
 * Copyright 2026 The Android Open Source Project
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

package androidx.compose.foundation.copyPasteAndroidTests.text

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import kotlin.test.Test

/** The field's Password semantics follow its visual transformation when that changes. */
@OptIn(ExperimentalTestApi::class)
class CoreTextFieldPasswordSemanticsTest {
    private val isPassword = SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)
    private val isNotPassword = SemanticsMatcher.keyNotDefined(SemanticsProperties.Password)

    private fun toggles(startObscured: Boolean) = runSkikoComposeUiTest {
        var obscured by mutableStateOf(startObscured)
        setContent {
            BasicTextField(
                value = TextFieldValue("secret"),
                onValueChange = {},
                modifier = Modifier.testTag("field"),
                visualTransformation =
                    if (obscured) PasswordVisualTransformation() else VisualTransformation.None,
            )
        }
        val field = onNodeWithTag("field")
        field.assert(if (startObscured) isPassword else isNotPassword)
        obscured = !startObscured
        waitForIdle()
        field.assert(if (startObscured) isNotPassword else isPassword)
        obscured = startObscured
        waitForIdle()
        field.assert(if (startObscured) isPassword else isNotPassword)
    }

    @Test fun a_password_field_made_plain_is_no_longer_a_password() = toggles(startObscured = true)

    @Test fun a_plain_field_made_a_password_is_a_password() = toggles(startObscured = false)
}
