package dev.local.nativeback

import android.content.ComponentName
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.unit.Dp
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.libxposed.service.HookedTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.preference.*
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.blur.Backdrop

internal data class ModuleStatus(val title: String, val note: String, val warning: Boolean = false)

class SettingsActivity : MiuixScreen() {
    private val apps by lazy { AppList(this) }
    private val display by lazy { getSharedPreferences("display", MODE_PRIVATE) }
    private var crashProtected by mutableStateOf(false)
    private val choices = listOf("仅测试页", "酷安和测试页", "所有应用")
    private val flags = listOf(
        Stage.TrialV4::class.java, Stage.VerifiedV4::class.java,
        Stage.ForceV8::class.java, Stage.OverviewV7::class.java,
        Stage.HomeV6::class.java, Stage.MirrorV4::class.java,
        Stage.IndependentV5::class.java, Stage.InteropV5::class.java
    )
    private val switches = mutableStateMapOf<Class<out Stage>, Boolean>()

    private fun readFlags() {
        crashProtected = packageManager.getComponentEnabledSetting(ComponentName(this, Stage.ForceV8::class.java)) ==
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        flags.forEach { flag ->
            switches[flag] = packageManager.getComponentEnabledSetting(ComponentName(this, flag)) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
    }
    override fun onResume() {
        super.onResume()
        readFlags()
    }

    private fun write(vararg changes: Pair<Class<out Stage>, Boolean>) {
        try {
            packageManager.setComponentEnabledSettings(changes.map { (flag, enabled) ->
                PackageManager.ComponentEnabledSetting(
                    ComponentName(this, flag),
                    if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    PackageManager.DONT_KILL_APP
                )
            })
        } catch (_: RuntimeException) {
            nativeApp.toast("未能保存设置")
        }
        val wasExclusive = switches[Stage.VerifiedV4::class.java] == true && switches[Stage.ForceV8::class.java] == true
        readFlags()
        if (!wasExclusive && switches[Stage.VerifiedV4::class.java] == true && switches[Stage.ForceV8::class.java] == true) {
            val app = nativeApp
            val stamp = System.currentTimeMillis()
            app.worker.execute {
                try {
                    app.service?.getRemotePreferences(GestureStyle.GROUP)?.edit()
                        ?.putLong(VisualOptions.ENABLED_AT, stamp)?.commit()
                } catch (_: RuntimeException) {
                    // A running SystemUI also timestamps each transition from off to on.
                }
            }
        }
    }

    @Composable
    private fun Setting(flag: Class<out Stage>, title: String, note: String, enabled: Boolean = true) {
        SwitchPreference(
            title = title, summary = note, enabled = enabled,
            checked = switches[flag] == true, onCheckedChange = { write(flag to it) }
        )
    }

    private fun loadStatus(): ModuleStatus {
        if (BuildConfig.DEBUG) return ModuleStatus("界面预览", "独立测试包，不会更改模块或应用授权。")
        val service = nativeApp.service ?: return ModuleStatus("等待连接 LSPosed", "请在框架中启用模块。", true)
        return runCatching {
            val scope = service.scope.toSet()
            // HyperOS 4 Home runs as a native process. Its absence from the Java target list
            // does not indicate a failed hook.
            val ready = service.runningTargets.any { it.uid / 100000 == 0 &&
                it.state == HookedTarget.State.UP_TO_DATE && it.processName == AppPolicy.UI }
            when {
                AppPolicy.UI !in scope || AppPolicy.HOME !in scope ->
                    ModuleStatus("作用域不完整", "请在框架中勾选系统界面和系统桌面。", true)
                !ready -> ModuleStatus("系统界面待加载", "确认模块已启用并重新加载系统界面。", true)
                else -> ModuleStatus("模块已激活", "系统界面已加载  ·  LSPosed API " + service.apiVersion)
            }
        }.getOrDefault(ModuleStatus("状态暂不可用", "请在 LSPosed 中检查作用域。", true))
    }

    @Composable
    override fun Screen() {
        var status by remember { mutableStateOf(ModuleStatus("正在检查模块", "读取框架状态…")) }
        apps.Load()
        val global = switches[Stage.VerifiedV4::class.java] == true
        val forceRequested = global && switches[Stage.ForceV8::class.java] == true
        LaunchedEffect(revision, global, forceRequested) {
            val base = withContext(Dispatchers.IO) { loadStatus() }
            val bits = readRuntime(applicationContext)
            status = base.withFeatures(bits, forceRequested, global)
            if (!BuildConfig.DEBUG && (bits == null || bits and RuntimeFlags.CONNECTED == 0 ||
                    forceRequested && bits and RuntimeFlags.FORCED == 0)) {
                kotlinx.coroutines.delay(1200)
                status = base.withFeatures(readRuntime(applicationContext), forceRequested, global)
            }
        }
        var floating by remember { mutableStateOf(display.getBoolean("floating", true)) }
        val stack = rememberScreenStack("root")
        val back: () -> Unit = { stack.showScreen("root") }
        val extra: (Section) -> Unit = { stack.showScreen(it.name) }
        NavDisplay(stack, modifier = Modifier.fillMaxSize(), onBack = back) {
            entry<ScreenKey>(contentKey = { it.id }) { screen ->
                when (screen.id) {
                    Section.APPEARANCE.name -> TuningPage(true, back)
                    Section.TUNING.name -> TuningPage(false, back)
                    Section.SUPPORT.name -> SupportPage(back)
                    "root" -> MiuixHome(floating, extra) { section, bottom, backdrop, openSettings ->
                        when (section) {
                            Section.APPS -> {
                                val actual = if (crashProtected) ModuleStatus("已解除强制接管",
                                    "检测到桌面连续崩溃，可在手势设置中重新开启。", true) else status
                                apps.Show(bottom, actual, openSettings)
                            }
                            Section.SETTINGS -> SettingsList(bottom, backdrop, floating, {
                                floating = it
                                display.edit().putBoolean("floating", it).apply()
                            }, extra)
                            Section.ABOUT -> AboutPage(bottom) {
                                if (it == Section.SUPPORT.name) extra(Section.SUPPORT)
                                else stack.showScreen("doc/" + it)
                            }
                            else -> Unit
                        }
                    }
                    else -> DocumentPage(screen.id.removePrefix("doc/"), back)
                }
            }
        }
    }

    @Composable
    private fun SettingsList(bottom: Dp, backdrop: Backdrop, floating: Boolean,
                             setFloating: (Boolean) -> Unit, extra: (Section) -> Unit) {
        val index = when {
            switches[Stage.VerifiedV4::class.java] == true -> 2
            switches[Stage.TrialV4::class.java] == true -> 1
            else -> 0
        }
        val global = index == 2
        val alias = remember { ComponentName(packageName, "dev.local.nativeback.OpenSettings") }
        var shortcut by remember { mutableStateOf(packageManager.getComponentEnabledSetting(alias)
            !in setOf(PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED)) }
        LazyColumn(modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = bottom)) {
            item {
                Group("手势") {
                    GlassDropdownPreference(
                        title = "接管范围", items = choices, selectedIndex = index, backdrop = backdrop,
                        onSelectedIndexChange = { selected ->
                            write(Stage.TrialV4::class.java to (selected == 1),
                                Stage.VerifiedV4::class.java to (selected == 2))
                        }
                    )
                    Setting(Stage.ForceV8::class.java, "强制全局接管", when {
                        !global -> "接管范围选为所有应用后可用。"
                        crashProtected -> "桌面连续崩溃，已自动关闭。"
                        else -> "系统界面接管应用手势。桌面主页和小米多任务保留原生操作，桌面设置页仍由系统界面接管。桌面连续崩溃时自动解除。"
                    }, global)
                    Setting(Stage.MirrorV4::class.java, "左右镜像", "从右侧返回时，页面向左偏移。")
                }
            }
            item {
                Group("桌面与多任务") {
                    Setting(Stage.HomeV6::class.java, "小米桌面动画", "由桌面绘制缩放、模糊和图标收回。")
                    Setting(Stage.InteropV5::class.java, "兼容第三方动画", "停用加速和启动回拖，保留第三方动画。")
                    Setting(Stage.OverviewV7::class.java, "AOSP 最近任务",
                        if (global) "上滑停留后显示 AOSP 任务卡片。"
                        else "需要全面屏手势和所有应用接管范围。", global)
                    Setting(Stage.IndependentV5::class.java, "第三方桌面手势",
                        if (global) "更换默认桌面后继续使用侧滑和上滑手势。"
                        else "接管范围选为所有应用后可用。", global)
                }
            }
            item {
                Group("外观") {
                    ArrowPreference(title = "返回球外观", summary = "黑白正反色、RGB、透明度、模糊与液态玻璃",
                        onClick = { extra(Section.APPEARANCE) })
                    SwitchPreference(title = "悬浮底栏", checked = floating, onCheckedChange = setFloating)
                    SwitchPreference(title = "桌面图标", checked = shortcut, onCheckedChange = { on ->
                        runCatching {
                            packageManager.setComponentEnabledSetting(alias,
                                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                                PackageManager.DONT_KILL_APP)
                        }.onSuccess { shortcut = on }.onFailure { nativeApp.toast("无法更新桌面图标") }
                    })
                }
            }
            item {
                Group("调试") {
                    ArrowPreference(title = "高级调试", summary = "跟手幅度与阻尼曲线",
                        onClick = { extra(Section.TUNING) })
                }
            }
        }
    }
}
