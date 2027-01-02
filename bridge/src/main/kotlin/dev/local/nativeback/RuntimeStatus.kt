package dev.local.nativeback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

internal suspend fun readRuntime(context: Context, resumeAfterCrash: Boolean = false): Int? {
    if (BuildConfig.DEBUG) return null
    return withTimeoutOrNull(1400L) {
        suspendCancellableCoroutine<Int?> { done ->
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    if (done.isActive) done.resume(
                        if (resultCode == BuildConfig.VERSION_CODE) resultData?.toIntOrNull() else null
                    )
                }
            }
            try {
                val request = Intent(AppPolicy.MODULE + ".QUERY_STATUS").setPackage(AppPolicy.UI)
                    .putExtra("resumeAfterCrash", resumeAfterCrash)
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY or Intent.FLAG_RECEIVER_FOREGROUND)
                context.sendOrderedBroadcast(request, null, receiver, Handler(Looper.getMainLooper()), 0, null, null)
            } catch (_: RuntimeException) {
                if (done.isActive) done.resume(null)
            }
        }
    }
}

internal fun ModuleStatus.withFeatures(bits: Int?, forceRequested: Boolean, global: Boolean): ModuleStatus {
    if (bits == null) return if (warning || BuildConfig.DEBUG) this
        else ModuleStatus("模块已加载", "手势状态未确认，点按检查接管范围。", true)
    val pausedBy = when (bits and RuntimeFlags.SAFE) {
        RuntimeFlags.SAFE_UI -> "系统界面"
        RuntimeFlags.SAFE_HOME -> "小米桌面"
        RuntimeFlags.SAFE -> "系统界面和小米桌面"
        else -> null
    }
    if (pausedBy != null) return ModuleStatus("安全模式 · 已暂停接管",
        "${pausedBy}在 60 秒内连续崩溃两次。设置已保留，点按可恢复接管。", warning = true, safety = true)
    if (bits and RuntimeFlags.GESTURE == 0)
        return ModuleStatus("系统界面已加载", "手势接口尚未就绪，部分功能不可用。", true)
    if (bits and RuntimeFlags.SEPARATE != 0)
        return ModuleStatus("系统手势已接入", "第三方桌面模式 · 系统界面处理手势")
    if (bits and RuntimeFlags.CONNECTED == 0)
        return ModuleStatus("系统手势已接入", "小米桌面通道未连接，桌面动画暂不可用。", true)
    if (forceRequested && bits and RuntimeFlags.EXCLUSIVE == 0)
        return ModuleStatus("已部分接入", "当前桌面未匹配全部手势接口。", true)
    if (bits and RuntimeFlags.DRAG == 0)
        return ModuleStatus("系统手势已接入", "桌面已连接，跟手动画接口未匹配。", true)
    val mode = when {
        !global -> "局部接管"
        forceRequested && bits and RuntimeFlags.FORCED == 0 -> "等待独占确认"
        forceRequested -> "强制全局接管"
        else -> "全局接管"
    }
    return ModuleStatus("模块已激活", "$mode  ·  小米桌面已连接")
}
