package dev.local.nativeback

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.preference.ArrowPreference

private const val REPOSITORY = "https://github.com/TIMENEXSakura/NativeBack"

@Composable
internal fun SupportPage(back: () -> Unit) {
    val context = LocalContext.current
    val handler = LocalUriHandler.current
    fun browse(path: String) {
        val url = REPOSITORY + path
        if (runCatching { handler.openUri(url) }.isFailure) {
            val copied = runCatching {
                requireNotNull(context.getSystemService(ClipboardManager::class.java))
                    .setPrimaryClip(ClipData.newPlainText("NativeBack", url))
            }.isSuccess
            Toast.makeText(context, if (copied) "未找到浏览器，链接已复制" else url, Toast.LENGTH_LONG).show()
        }
    }
    SettingsFrame("支持与反馈", back) { modifier ->
        Preferences(modifier) {
            item {
                Group("快速开始") {
                    BasicComponent(title = "启用模块",
                        summary = "先备份桌面布局。使用支持 libxposed API 102 的框架，勾选系统界面和系统桌面，重新加载这两个进程或重启手机。")
                    BasicComponent(title = "查看接管状态",
                        summary = "启用系统全面屏手势。在设置中选择接管范围，点按主页状态卡可直接前往设置。先确认普通接管可用，再开启强制全局接管。")
                    BasicComponent(title = "为单个应用强制开启",
                        summary = "主页搜索应用，阅读风险提示，在框架中批准作用域后重新启动该应用。此选项只打开系统预测性返回开关，无法补齐应用缺少的预览。")
                }
            }
            item {
                Group("故障恢复") {
                    BasicComponent(title = "安全模式",
                        summary = "系统界面或小米桌面任一主进程在 60 秒内连续崩溃两次，手势接管会暂停。卡顿、无响应和手动重启不计入。排查后，点按主页安全模式提示即可恢复原设置并重新计数。")
                    BasicComponent(title = "手势或动画异常",
                        summary = "强制接管时，左右侧滑使用系统圆球。桌面和多任务保留原生底部手势。出现异常时，先关闭强制全局接管和 AOSP 最近任务。如果仍有异常，在框架中停用模块并重启手机。请保留桌面数据。")
                    BasicComponent(title = "个别应用返回异常",
                        summary = "在主页恢复该应用的默认行为并重开应用。若曾手动勾选作用域，请在框架中自行移除。")
                }
            }
            item {
                Group("GitHub") {
                    ArrowPreference(title = "项目与使用说明", summary = "TIMENEXSakura / NativeBack",
                        onClick = { browse("#readme") })
                    ArrowPreference(title = "查看发行版本", summary = "当前版本 " + BuildConfig.VERSION_NAME,
                        onClick = { browse("/releases") })
                    ArrowPreference(title = "反馈问题", summary = "请提供机型、系统版本和复现步骤，隐去个人信息。",
                        onClick = { browse("/issues/new?template=bug_report.yml") })
                }
                Hint("上述链接会在外部应用中打开。NativeBack 不会自动提交日志或设备信息。")
            }
        }
    }
}
