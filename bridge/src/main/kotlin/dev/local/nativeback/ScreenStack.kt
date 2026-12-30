package dev.local.nativeback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.navBackStackOf

/** One root and an optional details screen. Save only the route, never a pending consent. */
internal data class ScreenKey(val id: String) : NavKey

@Composable
internal fun rememberScreenStack(root: String): NavBackStack {
    fun restore(current: String): NavBackStack {
        val stack = navBackStackOf(ScreenKey(root))
        if (current != root) stack.add(ScreenKey(current))
        return stack
    }
    return rememberSaveable(root, saver = Saver(
        save = { (it.lastOrNull() as? ScreenKey)?.id ?: root },
        restore = { restore(it) }
    )) { restore(root) }
}

internal fun NavBackStack.showScreen(route: String) {
    val dest = ScreenKey(route)
    when {
        lastOrNull() == dest -> return
        firstOrNull() == dest -> if (size > 1) removeAt(lastIndex)
        size > 1 -> this[lastIndex] = dest
        else -> add(dest)
    }
}
