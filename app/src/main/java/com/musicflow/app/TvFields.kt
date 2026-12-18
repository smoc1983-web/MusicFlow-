package com.musicflow.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp

internal fun Modifier.tvHighlight(): Modifier = composed {
    if (!LocalContext.current.isMusicFlowTv) return@composed this
    var focus by remember { mutableStateOf(false) }
    onFocusChanged { focus = it.isFocused }
        .then(if (focus) Modifier.border(3.dp, honey, corners) else Modifier)
}

@OptIn(ExperimentalLayoutApi::class)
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
    var editing by remember { mutableStateOf(false) }
    val imeOpen = WindowInsets.isImeVisible
    LaunchedEffect(imeOpen) { if (!imeOpen) editing = false }
    val field = if (!tv) modifier else modifier.tvHighlight().onFocusChanged {
        if (!it.isFocused) editing = false
    }.onPreviewKeyEvent {
        when (it.key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                if (it.type == KeyEventType.KeyUp) {
                    editing = true
                    keyboard?.show()
                }
                true
            }
            else -> false
        }
    }
    OutlinedTextField(value, onValueChange, modifier = field, enabled = enabled,
        singleLine = singleLine, label = label, placeholder = placeholder, shape = shape,
        leadingIcon = leadingIcon, trailingIcon = trailingIcon, keyboardActions = keyboardActions,
        keyboardOptions = if (tv) keyboardOptions.copy(showKeyboardOnFocus = editing) else keyboardOptions)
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
