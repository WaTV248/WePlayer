package com.example.ui.components

import android.graphics.Rect as AndroidRect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import java.util.Collections
import java.util.WeakHashMap

/**
 * Pengganti TextToolbar bawaan Compose yang menjaga agar FloatingActionMode pada
 * DecorView tidak pernah dipanggil finish() lebih dari sekali atau secara re-entrant
 * (mencegah error "Destroying unexpected ActionMode instance of TYPE_FLOATING; Expected null").
 */
class SafeAndroidTextToolbar(private val view: View) : TextToolbar {

    private class CallbackState {
        var rect: Rect = Rect.Zero
        var onCopyRequested: (() -> Unit)? = null
        var onPasteRequested: (() -> Unit)? = null
        var onCutRequested: (() -> Unit)? = null
        var onSelectAllRequested: (() -> Unit)? = null
    }

    private val callbackState = CallbackState()
    private val finishedModes = Collections.newSetFromMap(WeakHashMap<ActionMode, Boolean>())
    private var actionMode: ActionMode? = null
    private var isDestroyingActionMode = false

    override var status: TextToolbarStatus = TextToolbarStatus.Hidden
        private set

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) {
        if (!view.isAttachedToWindow || view.windowToken == null) {
            hide()
            return
        }
        val hasAnyAction = onCopyRequested != null ||
            onPasteRequested != null ||
            onCutRequested != null ||
            onSelectAllRequested != null
        if (!hasAnyAction) {
            hide()
            return
        }

        callbackState.rect = rect
        callbackState.onCopyRequested = onCopyRequested
        callbackState.onPasteRequested = onPasteRequested
        callbackState.onCutRequested = onCutRequested
        callbackState.onSelectAllRequested = onSelectAllRequested

        val existing = actionMode
        if (existing != null && !finishedModes.contains(existing)) {
            runCatching { existing.invalidate() }
            status = TextToolbarStatus.Shown
            return
        }

        actionMode = null
        status = TextToolbarStatus.Shown
        actionMode = runCatching {
            view.startActionMode(FloatingCallbackWrapper(), ActionMode.TYPE_FLOATING)
        }.getOrNull()
        if (actionMode == null) {
            status = TextToolbarStatus.Hidden
        }
    }

    override fun hide() {
        status = TextToolbarStatus.Hidden
        val mode = actionMode ?: return
        actionMode = null
        if (!isDestroyingActionMode && finishedModes.add(mode)) {
            runCatching { mode.finish() }
        }
    }

    private inner class FloatingCallbackWrapper : ActionMode.Callback2() {

        override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
            if (mode == null || menu == null) return false
            if (callbackState.onCopyRequested != null) {
                addMenuItem(menu, MENU_ID_COPY, android.R.string.copy)
            }
            if (callbackState.onPasteRequested != null) {
                addMenuItem(menu, MENU_ID_PASTE, android.R.string.paste)
            }
            if (callbackState.onCutRequested != null) {
                addMenuItem(menu, MENU_ID_CUT, android.R.string.cut)
            }
            if (callbackState.onSelectAllRequested != null) {
                addMenuItem(menu, MENU_ID_SELECT_ALL, android.R.string.selectAll)
            }
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean {
            if (mode == null || menu == null) return false
            val c1 = syncMenuItem(menu, MENU_ID_COPY, android.R.string.copy, callbackState.onCopyRequested != null)
            val c2 = syncMenuItem(menu, MENU_ID_PASTE, android.R.string.paste, callbackState.onPasteRequested != null)
            val c3 = syncMenuItem(menu, MENU_ID_CUT, android.R.string.cut, callbackState.onCutRequested != null)
            val c4 = syncMenuItem(menu, MENU_ID_SELECT_ALL, android.R.string.selectAll, callbackState.onSelectAllRequested != null)
            return c1 || c2 || c3 || c4
        }

        override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?): Boolean {
            val handled = when (item?.itemId) {
                MENU_ID_COPY -> {
                    callbackState.onCopyRequested?.invoke()
                    true
                }
                MENU_ID_PASTE -> {
                    callbackState.onPasteRequested?.invoke()
                    true
                }
                MENU_ID_CUT -> {
                    callbackState.onCutRequested?.invoke()
                    true
                }
                MENU_ID_SELECT_ALL -> {
                    callbackState.onSelectAllRequested?.invoke()
                    true
                }
                else -> false
            }
            if (!handled) return false

            if (mode != null) {
                if (actionMode === mode) {
                    actionMode = null
                    status = TextToolbarStatus.Hidden
                }
                if (!isDestroyingActionMode && finishedModes.add(mode)) {
                    runCatching { mode.finish() }
                }
            }
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode?) {
            isDestroyingActionMode = true
            try {
                if (mode != null) {
                    finishedModes.add(mode)
                }
                if (actionMode === mode) {
                    actionMode = null
                    status = TextToolbarStatus.Hidden
                }
            } finally {
                isDestroyingActionMode = false
            }
        }

        override fun onGetContentRect(mode: ActionMode?, view: View?, outRect: AndroidRect?) {
            val r = callbackState.rect
            outRect?.set(
                r.left.toInt(),
                r.top.toInt(),
                r.right.toInt(),
                r.bottom.toInt()
            )
        }

        private fun addMenuItem(menu: Menu, id: Int, titleRes: Int) {
            menu.add(Menu.NONE, id, id, titleRes)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        }

        private fun syncMenuItem(menu: Menu, id: Int, titleRes: Int, shouldShow: Boolean): Boolean {
            val existing = menu.findItem(id)
            return if (shouldShow && existing == null) {
                addMenuItem(menu, id, titleRes)
                true
            } else if (!shouldShow && existing != null) {
                menu.removeItem(id)
                true
            } else {
                false
            }
        }
    }

    private companion object {
        const val MENU_ID_COPY = 0
        const val MENU_ID_PASTE = 1
        const val MENU_ID_CUT = 2
        const val MENU_ID_SELECT_ALL = 3
    }
}

@Composable
fun WithSafeTextToolbar(content: @Composable () -> Unit) {
    val view = LocalView.current
    val toolbar = remember(view) { SafeAndroidTextToolbar(view) }
    DisposableEffect(view, toolbar) {
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                toolbar.hide()
            }
        }
        view.addOnAttachStateChangeListener(listener)
        onDispose {
            view.removeOnAttachStateChangeListener(listener)
            toolbar.hide()
        }
    }
    CompositionLocalProvider(LocalTextToolbar provides toolbar) {
        content()
    }
}
