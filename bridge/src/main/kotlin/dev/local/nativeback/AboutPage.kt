package dev.local.nativeback

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import top.yukonga.miuix.kmp.squircle.rememberSquircleShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.zip.ZipFile

private val documents = linkedMapOf(
    "Terms-zh-CN" to "使用许可与风险说明",
    "NOTICE" to "组件来源与修改说明",
    "Apache-2.0" to "Apache License 2.0",
    "SystemUI-NOTICE" to "SystemUI 原始声明",
    "Frameworks-NOTICE" to "Android 框架声明",
    "LLVM-NOTICE" to "LLVM 运行库声明"
)

@Composable
internal fun AboutPage(bottom: Dp, open: (String) -> Unit) {
    val dark = isSystemInDarkTheme()
    val marketName = when {
        Build.MODEL == "25128PNA1C" -> "Xiaomi 17 Ultra by Leica"
        Build.MODEL.startsWith(Build.MANUFACTURER, true) -> Build.MODEL
        else -> Build.MANUFACTURER + " " + Build.MODEL
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        ColorWaves(dark)
        val systemTop = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
        val header = (maxHeight * .641f - systemTop).coerceIn(280.dp, 580.dp)
        LazyColumn(Modifier.align(Alignment.TopCenter).widthIn(max = 740.dp)
            .fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = bottom)) {
            item {
                Column(Modifier.height(header).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Box(Modifier.size(90.dp).clip(rememberSquircleShape(RoundedCornerShape(26.dp)))) {
                        Image(painterResource(R.drawable.nativeback_backdrop), null, Modifier.fillMaxSize())
                        Image(painterResource(R.drawable.nativeback_mark), null, Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("NativeBack", fontSize = 40.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold,
                        color = if (dark) Color(0xFFD6DBFF) else Color(0xFF353684))
                    Spacer(Modifier.height(14.dp))
                    Text(BuildConfig.VERSION_NAME + "  |  API 102", fontSize = 15.sp,
                        fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.onBackground.copy(alpha = .67f))
                }
            }
            item {
                Group {
                    Text(marketName, Modifier.padding(18.dp, 18.dp, 18.dp, 7.dp),
                        fontSize = 23.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold)
                    listOf(Build.MODEL to "设备型号", Build.VERSION.RELEASE to "Android 版本",
                        Build.VERSION.INCREMENTAL to "系统版本").forEach { (name, key) ->
                        Column(Modifier.padding(horizontal = 18.dp, vertical = 7.dp)) {
                            Text(name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(key, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                Group("实测环境") {
                    BasicComponent(title = "Xiaomi 17 Ultra by Leica · 25128PNA1C",
                        summary = "Android 17 · HyperOS 4.0.9.0.XPACNXM\n系统界面 202602260 · 系统桌面 801030338")
                    BasicComponent(title = "按设备能力匹配",
                        summary = "模块按系统和桌面实际提供的接口启用功能。其他设备和系统版本尚未验证，请在主页查看连接状态。")
                }
                Group("项目") {
                    ArrowPreference(title = "支持与反馈", summary = "使用说明、故障恢复与 GitHub",
                        onClick = { open(Section.SUPPORT.name) })
                    BasicComponent(title = "由 AI 生成",
                        summary = "本项目的原创代码和文档由 OpenAI Codex（AI）根据用户需求生成。引用与改编的组件见下方说明。")
                    ArrowPreference(title = "使用许可与风险说明", summary = "原创部分仅限非商业使用",
                        onClick = { open("Terms-zh-CN") })
                }
            }
            item {
                Group("功能与来源") {
                    BasicComponent(title = "Android 17 与 Launcher3",
                        summary = "系统界面接收手势，WM Shell 协调返回窗口。返回指示器、停留检测、翻页和边缘阻尼沿用或改编自 AOSP。可选的最近任务界面由本模块在系统界面中绘制。")
                    BasicComponent(title = "小米桌面与 HyperOS",
                        summary = "调用设备已有的动画和图标定位。模块不包含小米桌面或系统界面的安装包，与相关厂商没有官方合作关系。")
                    BasicComponent(title = "Miuix " + BuildConfig.MIUIX_VERSION,
                        summary = "设置界面使用开源 Miuix Compose 组件库。")
                    BasicComponent(title = "液态玻璃参考 · HyperLight",
                        summary = "设计参考 KiminonawaResa 的 HyperLight 和 Aymon 的液态玻璃效果。返回球由 NativeBack 使用 Android 背景特效与 AGSL 独立绘制，按 HyperLight SFG v1 文档标记视图以避免重复处理。")
                    BasicComponent(title = "按应用强制开启",
                        summary = "经本人确认后，通过 libxposed 请求单个应用的作用域。只修改应用进程内的系统预测性返回开关。部分平台可能将加载模块识别为第三方修改，导致账号受限或封禁。")
                    BasicComponent(title = "设备上的数据",
                        summary = "手势和任务信息在本机处理。模块不主动录屏，不保存或上传任务缩略图。应用列表用于本地选择和授权。")
                }
            }
            item {
                Group("开源许可") {
                    documents.entries.drop(1).forEach { (key, label) ->
                        ArrowPreference(title = label, onClick = { open(key) })
                    }
                }
                Hint("第三方组件保留各自许可赋予的权利。")
            }
        }
    }
}

@Composable
internal fun SettingsActivity.DocumentPage(id: String, back: () -> Unit) {
    val blocks by produceState(listOf("正在读取…"), id) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ZipFile(packageCodePath).use { zip ->
                    val entry = requireNotNull(zip.getEntry("META-INF/NativeBack-$id.txt"))
                    zip.getInputStream(entry).bufferedReader().use { it.readText() }
                        .trim().split(Regex("\\n[ \\t]*\\n+")).filter { it.isNotBlank() }
                }
            }.getOrElse { listOf("无法读取本地声明文件。") }
        }
    }
    SettingsFrame(documents.getValue(id), back = back) { page ->
        Preferences(page) {
            items(blocks) { body ->
                SelectionContainer {
                    Text(body, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        color = MiuixTheme.colorScheme.onBackground, fontSize = 15.sp, lineHeight = 23.sp)
                }
            }
        }
    }
}
