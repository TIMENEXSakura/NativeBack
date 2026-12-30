package dev.local.nativeback

import android.os.Bundle
import android.view.MotionEvent
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.*

abstract class MiuixScreen : ComponentActivity() {
    internal val nativeApp get() = application as NativeBackApp
    internal var revision by mutableIntStateOf(0)
        private set
    private val refresh = Runnable { revision++ }
    internal fun refreshState() { revision++ }

    final override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        enableEdgeToEdge()
        window.decorView.filterTouchesWhenObscured = true
        setContent {
            val dark = isSystemInDarkTheme()
            val scheme = remember(dark) { if (dark) darkColorScheme() else lightColorScheme() }
            MiuixTheme(colors = scheme) { Screen() }
        }
    }

    // Scope changes require an unobscured confirmation in this activity.
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if ((event.flags and MotionEvent.FLAG_WINDOW_IS_OBSCURED) != 0) return true
        return super.dispatchTouchEvent(event)
    }

    override fun onResume() {
        super.onResume()
        nativeApp.listeners.add(refresh)
        revision++
    }
    override fun onPause() {
        nativeApp.listeners.remove(refresh)
        super.onPause()
    }
    @Composable internal abstract fun Screen()
}

@Composable
internal fun SettingsFrame(
    title: String,
    back: (() -> Unit)? = null,
    large: Boolean = false,
    content: @Composable (Modifier) -> Unit
) {
    val behavior = MiuixScrollBehavior()
    val navigation: @Composable () -> Unit = {
        if (back != null) {
            IconButton(onClick = back, modifier = Modifier.padding(start = 12.dp).size(48.dp)) {
                Icon(remember { MiuixIcons.Symbol.Back.toImageVector() }, "返回", tint = MiuixTheme.colorScheme.onBackground)
            }
        }
    }
    Scaffold(
        modifier = if (large) Modifier.nestedScroll(behavior.nestedScrollConnection) else Modifier,
        topBar = {
            if (large) TopAppBar(title = title, navigationIcon = navigation, scrollBehavior = behavior)
            else SmallTopAppBar(title = title, navigationIcon = navigation)
        }
    ) { padding ->
        Box(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            content(Modifier.widthIn(max = 720.dp).fillMaxSize().imePadding())
        }
    }
}

@Composable
internal fun Preferences(modifier: Modifier, content: LazyListScope.() -> Unit) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 12.dp, top = 6.dp, end = 12.dp, bottom = 30.dp),
        content = content
    )
}

@Composable
internal fun Group(label: String? = null, content: @Composable ColumnScope.() -> Unit) {
    if (label != null) SmallTitle(text = label, insideMargin = PaddingValues(16.dp, 9.dp))
    Card(modifier = Modifier.fillMaxWidth(), content = content)
    Spacer(Modifier.height(10.dp))
}

@Composable
internal fun Hint(message: String, modifier: Modifier = Modifier) {
    Text(
        message, modifier = modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        color = MiuixTheme.colorScheme.onBackgroundVariant, fontSize = 13.sp, lineHeight = 19.sp
    )
}

@Composable
internal fun DecisionDialog(
    show: MutableState<Boolean>, title: String, action: String,
    confirm: () -> Unit, cancel: () -> Unit = { show.value = false },
    description: @Composable () -> Unit
) {
    WindowDialog(show = show.value, title = title, onDismissRequest = cancel) {
        Column(Modifier.fillMaxWidth()) {
            description()
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(text = "取消", modifier = Modifier.weight(1f), onClick = cancel)
                TextButton(
                    text = action, modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    onClick = {
                        if (show.value) {
                            show.value = false
                            confirm()
                        }
                    }
                )
            }
        }
    }
}
