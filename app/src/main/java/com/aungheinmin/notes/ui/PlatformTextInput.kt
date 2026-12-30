package com.aungheinmin.notes.ui

import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.groupKyat
import com.aungheinmin.notes.data.groupedCaret

/** Lets a caller move focus into a [PlatformTextInput], or take it away along with the keyboard. */
class PlatformTextInputController {
    internal var editText: EditText? = null

    fun focus() {
        val view = editText ?: return
        view.requestFocus()
        view.setSelection(view.text.length)
        view.post { view.context.getSystemService(InputMethodManager::class.java)?.showSoftInput(view, 0) }
    }

    fun clearFocus() {
        val view = editText ?: return
        view.clearFocus()
        view.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(view.windowToken, 0)
    }
}

/**
 * A bare text input backed by a platform [EditText]; callers draw their own placeholder and frame around it.
 *
 * Compose's own text fields can stop taking any input after a backspace with some keyboards, Burmese ones such as
 * Frozen and Gboard's Myanmar layout among them, which edit the word in progress through the composing region.
 * EditText is what keyboards are built against. Kashy hit the same bug and took the same way out.
 *
 * [wrap] lets the text run onto more lines while Enter still acts as the IME action. [onEmptyBackspace] fires on
 * backspace with the field already empty, and [onTab] on a hardware Tab, with Shift as back. [amount] takes only digits
 * and groups them with commas as they are typed. [label] is what TalkBack calls the field.
 */
@Composable
fun PlatformTextInput(
    value: String,
    onValueChange: (String) -> Unit,
    textStyle: TextStyle,
    cursorColor: Color,
    modifier: Modifier = Modifier,
    wrap: Boolean = false,
    amount: Boolean = false,
    label: String? = null,
    imeAction: Int = EditorInfo.IME_ACTION_DONE,
    onImeAction: (() -> Unit)? = null,
    onFocusChange: (Boolean) -> Unit = {},
    onEmptyBackspace: (() -> Unit)? = null,
    onTab: ((back: Boolean) -> Unit)? = null,
    controller: PlatformTextInputController? = null,
    focusRequester: FocusRequester? = null,
) {
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnFocusChange by rememberUpdatedState(onFocusChange)
    val currentOnImeAction by rememberUpdatedState(onImeAction)
    val currentOnEmptyBackspace by rememberUpdatedState(onEmptyBackspace)
    val currentOnTab by rememberUpdatedState(onTab)
    val density = LocalDensity.current
    val textSizePx = with(density) { textStyle.fontSize.toPx() }
    val cursorWidthPx = with(density) { 2.dp.roundToPx() }
    val textColor = textStyle.color

    AndroidView(
        factory = { context ->
            EditText(context).apply {
                background = null
                setPadding(0, 0, 0, 0)
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                inputType = if (amount) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                if (wrap) {
                    // Not TYPE_TEXT_FLAG_MULTI_LINE, so Enter stays the IME action rather than a line break.
                    isSingleLine = false
                    setHorizontallyScrolling(false)
                    maxLines = Int.MAX_VALUE
                } else {
                    isSingleLine = true
                }
                // After the input type and line mode, which can reset it.
                typeface = ResourcesCompat.getFont(context, R.font.noto_sans_myanmar)
                setText(value)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        val typed = s?.toString().orEmpty()
                        val grouped = if (amount) groupKyat(typed) else typed
                        if (grouped == typed) return currentOnValueChange(typed)
                        val caret = groupedCaret(typed, selectionEnd.coerceAtLeast(0), grouped)
                        // Comes back here with the commas in; editing [s] itself would run them through the digits filter.
                        setText(grouped)
                        setSelection(caret)
                    }
                })
                setOnFocusChangeListener { _, hasFocus -> currentOnFocusChange(hasFocus) }
                setOnEditorActionListener { _, actionId, _ ->
                    val action = currentOnImeAction
                    if (action != null && actionId == (imeOptions and EditorInfo.IME_MASK_ACTION)) {
                        action()
                        true
                    } else {
                        false
                    }
                }
                setOnKeyListener { _, keyCode, event ->
                    if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                    when {
                        keyCode == KeyEvent.KEYCODE_DEL && text.isEmpty() -> currentOnEmptyBackspace?.let { it(); true } ?: false
                        keyCode == KeyEvent.KEYCODE_TAB -> currentOnTab?.let { it(event.isShiftPressed); true } ?: false
                        else -> false
                    }
                }
            }
        },
        update = { view ->
            controller?.editText = view
            if (label != null) {
                view.setAccessibilityDelegate(object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.hintText = label
                    }
                })
            }
            view.imeOptions = imeAction
            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx)
            view.setTextColor(textColor.toArgb())
            view.highlightColor = cursorColor.copy(alpha = 0.3f).toArgb()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                view.textCursorDrawable = GradientDrawable().apply {
                    setColor(cursorColor.toArgb())
                    setSize(cursorWidthPx, view.lineHeight)
                }
            }
            if (view.text.toString() != value) {
                view.setText(value)
                view.setSelection(value.length)
            }
        },
        modifier = if (focusRequester != null) modifier.focusRequester(focusRequester) else modifier,
    )
}
