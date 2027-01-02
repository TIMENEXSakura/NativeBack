package dev.local.nativeback

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.symbol.toImageVector
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.Collator
import java.util.Locale

/** Every ordinary, launchable app gets the same opt-in. The warning list only
 * affects the confirmation text. Scope and the saved selection are independent. */
internal class AppList(private val activity: SettingsActivity) {
    private val packageManager get() = activity.packageManager
    private val nativeApp get() = activity.nativeApp
    private var catalog by mutableStateOf(Catalog())

    private data class App(
        val name: String, val label: String, val identity: String, val target: Int,
        val selected: Boolean, val scope: Boolean, val old: Boolean, val owned: Boolean
    ) {
        val enabled get() = selected && scope
    }
    private data class Catalog(
        val rows: List<App> = emptyList(), val ready: Boolean = false,
        val waiting: String? = null, val message: String = "正在读取应用…"
    )

    private val icons = LruCache<String, ImageBitmap>(60)
    private fun loadCatalog(): Catalog {
        val pm = packageManager
        val service = nativeApp.service
        val scope = service?.scope?.toSet().orEmpty()
        val prefs = service?.getRemotePreferences(AppPolicy.GROUP)
        val waiting = nativeApp.waitingFor()
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val seen = hashSetOf<String>()
        // One IPC for package identities. The final consent path still re-reads the
        // individual UID and firstInstallTime before requesting or removing scope.
        val installed = pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
            .associateBy { it.packageName }
        val entries = mutableListOf<App>()
        for (item in pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))) {
            val ai = item.activityInfo?.applicationInfo ?: continue
            val name = ai.packageName
            if (name == activity.packageName || !ai.enabled || !AppPolicy.selectable(name, ai.uid, (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0)
                || !seen.add(name)) continue
            try {
                val record = installed[name]
                val id = if (record?.applicationInfo?.uid == ai.uid)
                    AppPolicy.identity(ai.uid, record.firstInstallTime) else nativeApp.identity(name)
                val key = AppPolicy.key(name)
                val token = prefs?.getString(key, "")
                val title = pm.getApplicationLabel(ai).toString().lineSequence().first().take(80).trim()
                entries.add(App(name, title.ifEmpty { name }, id, ai.targetSdkVersion,
                    AppPolicy.allows(token, id), name in scope, AppPolicy.legacy(token, id),
                    prefs?.getBoolean(key + "_owned", false) == true))
            } catch (_: PackageManager.NameNotFoundException) { /* removed during refresh */ }
            catch (_: IllegalArgumentException) { /* changed user or installation */ }
        }
        val order = Collator.getInstance(Locale.CHINA)
        entries.sortWith(compareByDescending<App> { it.enabled }.thenBy(order) { it.label }.thenBy { it.name })
        val message = when {
            waiting != null -> "正在等待 LSPosed 授权"
            else -> ""
        }
        return Catalog(entries, service != null, waiting, message)
    }

    @Composable
    private fun AppIcon(name: String) {
        val icon by produceState(icons[name], name) {
            if (value == null) value = withContext(Dispatchers.IO) {
                runCatching {
                    val drawable = packageManager.getApplicationIcon(name)
                    val bitmap = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888)
                    drawable.setBounds(0, 0, bitmap.width, bitmap.height)
                    drawable.draw(Canvas(bitmap))
                    bitmap.asImageBitmap().also { icons.put(name, it) }
                }.getOrNull()
            }
        }
        Box(Modifier.padding(end = 12.dp).size(40.dp)) {
            icon?.let { Image(it, null, Modifier.fillMaxSize()) }
        }
    }

    @Composable
    fun Load() {
        LaunchedEffect(activity.revision) {
            catalog = withContext(Dispatchers.IO) {
                runCatching { loadCatalog() }.getOrElse { Catalog(message = "无法读取授权，请检查 LSPosed 后重开本页。") }
            }
        }
    }

    @Composable
    fun Show(bottom: Dp, status: ModuleStatus, openSettings: () -> Unit) {
        var query by rememberSaveable { mutableStateOf("") }
        var focused by remember { mutableStateOf(false) }
        val focus = LocalFocusManager.current
        val state = rememberLazyListState()
        val shown = remember(query, catalog.rows) {
            val q = query.trim()
            catalog.rows.filter { row -> row.label.contains(q, true) || row.name.contains(q, true) }
        }
        var lastQuery by rememberSaveable { mutableStateOf(query) }
        LaunchedEffect(query) {
            if (query != lastQuery) state.scrollToItem(0)
            lastQuery = query
        }
        var chosen by remember { mutableStateOf<App?>(null) }
        val confirm = remember { mutableStateOf(false) }

        BackHandler(focused && !confirm.value) { focus.clearFocus(); focused = false }
        val colors = MiuixTheme.colorScheme
        val count = remember(catalog.rows) { catalog.rows.count { it.enabled } }
        val queryIcon = remember { MiuixIcons.Symbol.Search.toImageVector() }
        Column(Modifier.fillMaxSize()) {
            InputField(
                query = query, onQueryChange = { query = it }, label = "搜索应用或包名",
                expanded = focused, onExpandedChange = { focused = it },
                onSearch = { focus.clearFocus(); focused = false },
                leadingIcon = { Icon(queryIcon, null, Modifier.padding(start = 12.dp, end = 6.dp).size(21.dp), colors.onSurfaceVariantSummary) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 7.dp)
            )
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 5.dp, bottom = bottom)) {
                if (query.isBlank() || status.safety) item("module") {
                    val tint = if (status.warning) Color(0xFFE54532) else colors.primary
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(if (status.warning) tint.copy(alpha = .10f) else colors.surfaceContainer)) {
                        ArrowPreference(title = status.title, summary = status.note,
                            startAction = {
                                Box(Modifier.padding(end = 12.dp).size(10.dp)
                                    .background(tint, RoundedCornerShape(5.dp)))
                            }, onClick = openSettings)
                    }
                }
                if (query.isBlank() && !status.safety) item("safety-note") {
                    Hint("预览遇到延迟会等待。只有系统界面或小米桌面任一主进程在 60 秒内连续崩溃两次，才会进入安全模式。",
                        Modifier.padding(top = 6.dp))
                }
                item("summary") {
                    val hint = when {
                        catalog.message.isNotEmpty() -> catalog.message
                        query.isNotBlank() -> "找到 " + shown.size + " 个应用"
                        else -> "应用  " + catalog.rows.size + "      强制开启  " + count
                    }
                    Hint(hint, Modifier.padding(top = 5.dp, bottom = 3.dp))
                }
                itemsIndexed(shown, key = { _, row -> row.name }, contentType = { _, _ -> "app" }) { index, row ->
                    val top = if (index == 0) 18.dp else 0.dp
                    val end = if (index == shown.lastIndex) 18.dp else 0.dp
                    val subtitle = when {
                        row.name == catalog.waiting -> "等待授权"
                        row.enabled -> "强制开启"
                        row.selected -> "需清理"
                        row.old -> "旧设置"
                        row.scope -> "默认 · 已授权"
                        else -> "默认"
                    }
                    val enabled = catalog.ready && (catalog.waiting == null || row.enabled)
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, end, end)).background(colors.surfaceContainer)) {
                        ArrowPreference(
                            title = row.label, summary = if (row.name.length > 24)
                                row.name.take(12) + "…" + row.name.takeLast(10) else row.name,
                            startAction = { AppIcon(row.name) },
                            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            endActions = {
                                Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = if (row.enabled) colors.primary else colors.onSurfaceVariantSummary,
                                    fontSize = 14.sp)
                            },
                            onClick = {
                                focus.clearFocus()
                                focused = false
                                if (enabled) {
                                    chosen = row
                                    confirm.value = true
                                } else nativeApp.toast(if (catalog.waiting == null) "请先在 LSPosed 中启用模块" else "请先处理当前授权")
                            }
                        )
                    }
                }
                if (shown.isEmpty() && catalog.rows.isNotEmpty()) item("empty") { Hint("没有匹配的应用") }
            }
        }

        chosen?.let { row ->
            val flagged = AppPolicy.WARN.contains(row.name)
            DecisionDialog(
                show = confirm,
                title = when {
                    row.selected -> if (row.scope) "恢复应用默认设置" else "清除已失效的设置"
                    flagged -> "账号风险提醒"
                    else -> "强制开启预测性返回"
                },
                action = if (row.selected) "关闭" else "确定开启",
                confirm = {
                    if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !activity.isFinishing) {
                        if (row.selected) nativeApp.disable(row.name, row.identity)
                        else nativeApp.confirmed(row.name, row.identity)
                    }
                }
            ) {
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(row.label, fontSize = 18.sp)
                    Text(row.name + "  ·  SDK " + row.target, fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    if (row.selected) {
                        Text(if (row.owned) "将移除由本模块申请的作用域，重开应用后恢复默认行为。"
                            else "重开应用后恢复默认行为，手动勾选的作用域会保留。")
                    } else {
                        if (row.old) Text("旧版设置已停用。本次开启会作用于整个应用的主进程。")
                        Text(if (row.scope) "将使用现有的 LSPosed 作用域。"
                            else "确认后将向 LSPosed 申请这个应用的作用域。")
                        Text("只放开系统预测性返回开关。不支持的页面可能没有动画，或出现返回异常。遇到问题可在此关闭并重开应用。")
                        if (row.target < 33) Text("该应用面向较早的安卓版本，自定义返回操作可能失效。")
                        Text(if (flagged) AppPolicy.RISK else "加载模块可能影响稳定性或触发平台风控。",
                            color = if (flagged) Color(0xFFE16C29) else MiuixTheme.colorScheme.onSurface)
                        if (row.old && row.owned) TextButton(
                            text = "仅移除旧授权", modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                confirm.value = false
                                nativeApp.disable(row.name, row.identity)
                            }
                        )
                    }
                }
            }
        }
    }
}
