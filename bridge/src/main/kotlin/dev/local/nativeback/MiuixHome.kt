package dev.local.nativeback

import top.yukonga.miuix.kmp.nav.core.NavDisplay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.*
import top.yukonga.miuix.kmp.glass.*
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class Section { APPS, SETTINGS, ABOUT, APPEARANCE, TUNING, SUPPORT }

/** Glass surfaces are siblings of the recorded page, never part of their own backdrop. */
@Composable
internal fun MiuixHome(
    floating: Boolean,
    onExtra: (Section) -> Unit,
    content: @Composable (Section, Dp, Backdrop, () -> Unit) -> Unit
) {
    val tabs = rememberScreenStack(Section.APPS.name)
    val current = Section.valueOf((tabs.last() as ScreenKey).id).ordinal
    var menu by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val holder = rememberSaveableStateHolder()
    val items = remember {
        listOf(
            GlassNavigationItem(icon = MiuixIcons.Symbol.HomeFill.toImageVector(), label = "主页"),
            GlassNavigationItem(icon = MiuixIcons.Symbol.SettingsFill.toImageVector(), label = "设置"),
            GlassNavigationItem(icon = MiuixIcons.Symbol.InfoFill.toImageVector(), label = "关于")
        )
    }
    val select: (Int) -> Unit = {
        focus.clearFocus()
        menu = false
        tabs.showScreen(Section.entries[it].name)
    }
    val backdrop = rememberLayerBackdrop()
    val anchor = rememberGlassPopupAnchor()
    val blur = animateFloatAsState(if (menu) 5.5f else 0f, tween(if (menu) 235 else 180), label = "menu backdrop")
    val settingsGlyph = remember { MiuixIcons.Symbol.Filter.toImageVector() }
    val fg = MiuixTheme.colorScheme.onBackground
    val bg = MiuixTheme.colorScheme.surface
    val imeVisible = WindowInsets.isImeVisible
    val settingsButton: @Composable (Dp) -> Unit = { diameter ->
        GlassIconButton(
            onClick = { focus.clearFocus(); menu = true },
            modifier = Modifier.glassPopupAnchor(anchor, diameter / 2, floating = true),
            backdrop = backdrop, size = diameter, inheritTopBarMaterial = false,
            stroke = GlassNavigationBarDefaults.stroke(), material = GlassNavigationBarDefaults.material()
        ) {
            Icon(settingsGlyph, "快捷设置", Modifier.size(26.dp).glassPopupAnchorContent(anchor), fg)
        }
    }
    Scaffold(
        containerColor = bg, contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (!floating && !imeVisible) NavigationBar(showDivider = false, color = MiuixTheme.colorScheme.surfaceContainer) {
                items.forEachIndexed { index, item ->
                    NavigationBarItem(current == index, { select(index) }, item.icon, item.label.orEmpty())
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            val bottomInset = if (floating && !imeVisible) 98.dp else 14.dp
            val safeSides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
            Box(
                Modifier.fillMaxSize().layerBackdrop(backdrop).graphicsLayer {
                    val radius = blur.value.dp.toPx()
                    renderEffect = if (radius > .5f) BlurEffect(radius, radius, TileMode.Clamp) else null
                }.background(bg)
            ) {
                NavDisplay(tabs, modifier = Modifier.fillMaxSize(), onBack = { select(0) }) {
                    entry<ScreenKey>(contentKey = { it.id }) { key ->
                        val section = Section.valueOf(key.id)
                        holder.SaveableStateProvider(key.id) {
                            Box(Modifier.fillMaxSize().background(bg)) {
                                if (section == Section.ABOUT) {
                                    content(section, bottomInset, backdrop) { select(1) }
                                } else {
                                    val behavior = MiuixScrollBehavior()
                                    Column(Modifier.fillMaxSize().windowInsetsPadding(safeSides)
                                        .nestedScroll(behavior.nestedScrollConnection)) {
                                        TopAppBar(
                                            title = if (section == Section.APPS) "NativeBack" else "设置",
                                            scrollBehavior = behavior, color = bg,
                                            actions = {
                                                if (section == Section.APPS) {
                                                    IconButton(onClick = { onExtra(Section.SUPPORT) },
                                                        modifier = Modifier.padding(end = 8.dp).size(48.dp)) {
                                                        Icon(remember { MiuixIcons.Symbol.Help.toImageVector() },
                                                            "支持与反馈", Modifier.size(25.dp), fg)
                                                    }
                                                }
                                                if (!floating) Spacer(Modifier.width(56.dp))
                                            }
                                        )
                                        Box(Modifier.weight(1f).widthIn(max = 740.dp).fillMaxWidth()
                                            .align(Alignment.CenterHorizontally).navigationBarsPadding().imePadding()) {
                                            content(section, bottomInset, backdrop) { select(1) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (floating && !imeVisible) {
                Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(safeSides)) {
                    GlassNavigationBar(
                        items = items, selectedIndex = current, onSelect = select, backdrop = backdrop,
                        // Three 78 dp slots, a separate circular control and Miuix's 12 dp gap.
                        capsuleMaxWidth = 249.dp, height = 54.dp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                        trailingAction = { settingsButton(54.dp) },
                        selectedColor = fg
                    )
                }
            }
            if (!imeVisible) {
                if (!floating) {
                    Box(Modifier.align(Alignment.TopEnd).windowInsetsPadding(safeSides)
                        .statusBarsPadding().padding(top = 6.dp, end = 16.dp)) {
                        settingsButton(44.dp)
                    }
                }
                GlassTransformPopup(
                    show = menu, onDismissRequest = { menu = false }, anchor = anchor, backdrop = backdrop,
                    anchorContent = { Icon(settingsGlyph, null, Modifier.size(26.dp), fg) },
                    sizing = GlassPopupSizing(minWidth = 208.dp, maxWidth = 252.dp)
                ) {
                    listOf(
                        Triple("手势设置", MiuixIcons.Symbol.Settings, Section.SETTINGS),
                        Triple("返回球外观", MiuixIcons.Symbol.ColorFilter, Section.APPEARANCE),
                        Triple("高级调试", MiuixIcons.Symbol.ControlCenter, Section.TUNING)
                    ).forEach { (title, icon, dest) ->
                        BasicComponent(
                            title = title, insideMargin = PaddingValues(18.dp, 14.dp),
                            startAction = { Icon(remember(icon) { icon.toImageVector() }, null,
                                Modifier.padding(end = 12.dp).size(22.dp), fg) },
                            onClick = {
                                menu = false
                                if (dest == Section.SETTINGS) select(1) else onExtra(dest)
                            }
                        )
                    }
                }
            }
        }
    }
}
