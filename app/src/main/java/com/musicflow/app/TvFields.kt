package com.musicflow.app

import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp

internal fun Modifier.tvHighlight(): Modifier = composed {
    if (!LocalContext.current.isMusicFlowTv) return@composed this
    var focus by remember { mutableStateOf(false) }
    onFocusChanged { focus = it.isFocused }
        .then(if (focus) Modifier.border(5.dp, honey, corners).background(honey.copy(.17f), corners) else Modifier)
}

@Composable
internal fun CatalogField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, singleLine: Boolean = false,
    label: @Composable (() -> Unit)? = null, placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null, trailingIcon: @Composable (() -> Unit)? = null,
    shape: Shape = OutlinedTextFieldDefaults.shape,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    val tv = LocalContext.current.isMusicFlowTv
    val keyboard = LocalSoftwareKeyboardController.current
    val target = remember { FocusRequester() }
    var editing by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf(false) }
    if (tv && !editing) {
        // Keep a real editor out of the focus path. Some TV IMEs ignore the
        // showKeyboardOnFocus hint, including after a search in another tab.
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 52.dp).testTag("tv-search-trigger")
                .focusRequester(target).tvHighlight()
                .background(panelTint, shape).border(1.dp, Color.White.copy(.4f), shape)
                .clickable(enabled = enabled) { editing = true }
                .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                leadingIcon?.invoke()
                if (value.isNotEmpty()) Text(value, color = cream, maxLines = 1, overflow = TextOverflow.Ellipsis)
                else (placeholder ?: label)?.invoke()
            }
            trailingIcon?.invoke()
        }
        LaunchedEffect(restore) {
            if (restore) {
                target.requestFocus()
                restore = false
            }
        }
        return
    }
    val field = if (!tv) modifier else {
        val view = androidx.compose.ui.platform.LocalView.current
        var focused by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            target.requestFocus()
            withFrameNanos { }
            keyboard?.show()
        }
        // Leanback can consume Back in the IME without dispatching a Compose
        // inset change to the fullscreen activity. Observe the actual Android
        // window only while editing. Never consume a second Back in the field.
        DisposableEffect(view) {
            val monitor = object : Runnable {
                var opened = false
                override fun run() {
                    val insets = ViewCompat.getRootWindowInsets(view)
                    if (insets != null && insets.isVisible(WindowInsetsCompat.Type.ime())) {
                        opened = true
                    } else if (insets != null && opened) {
                        restore = true
                        editing = false
                        return
                    }
                    view.postDelayed(this, 100L)
                }
            }
            view.post(monitor)
            onDispose { view.removeCallbacks(monitor) }
        }
        modifier.focusRequester(target).tvHighlight().onFocusChanged {
            if (focused && !it.isFocused) {
                keyboard?.hide()
                editing = false
            }
            focused = it.isFocused
        }
    }
    OutlinedTextField(value, onValueChange, modifier = field, enabled = enabled,
        singleLine = singleLine, label = label, placeholder = placeholder, shape = shape,
        leadingIcon = leadingIcon, trailingIcon = trailingIcon, keyboardActions = keyboardActions,
        keyboardOptions = keyboardOptions)
}

/** Dialog windows can receive focus several frames after their content was
 * composed. Focus the real button after attachment, including on return from
 * a nested window, rather than assuming a single Compose frame is enough. */
@Composable
internal fun TvWindowFocus(target: androidx.compose.ui.focus.FocusRequester, key: Any?) {
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view, target, key) {
        val focus = Runnable {
            if (view.isAttachedToWindow && view.hasWindowFocus()) target.requestFocus()
        }
        val listener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { active ->
            if (active) view.post(focus)
        }
        view.viewTreeObserver.addOnWindowFocusChangeListener(listener)
        view.post(focus)
        onDispose {
            view.removeCallbacks(focus)
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(listener)
        }
    }
}
