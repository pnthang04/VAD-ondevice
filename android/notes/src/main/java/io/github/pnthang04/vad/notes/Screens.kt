package io.github.pnthang04.vad.notes

import android.app.Activity
import android.os.Build
import android.view.View
import android.view.WindowInsets

internal val Activity.notes: NotesApp get() = application as NotesApp

/** Keeps content clear of the system bars and the keyboard. Older versions do this on their own. */
internal fun Activity.fitSystemBars(root: View) {
    if (Build.VERSION.SDK_INT < 30) return
    window.setDecorFitsSystemWindows(false)
    root.setOnApplyWindowInsetsListener { view, insets ->
        val safe = insets.getInsets(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime(),
        )
        view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
        WindowInsets.CONSUMED
    }
}
