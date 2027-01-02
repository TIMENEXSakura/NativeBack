package dev.local.nativeback

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.local.nativeback.GestureStyle.Option
import dev.local.nativeback.GestureStyle.Option.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

// Display the two directions together even if the current selection is RGB.
private val ballPalettes = listOf(
    GestureStyle.SYSTEM_COLOR to "系统取色",
    GestureStyle.MONO_NORMAL to "黑白 · 正色",
    GestureStyle.MONO_INVERSE to "黑白 · 反色",
    GestureStyle.MONO_AUTO to "黑白 · 自动",
    GestureStyle.CUSTOM_RGB to "自定义 RGB",
)
private val ballPaletteLabels = ballPalettes.map { it.second }

private val ballKeys = listOf(PALETTE, RED, GREEN, BLUE, SIZE, FROST, FILL_FADE, ARROW_FADE, LIQUID, INVERT, RIM)
private val motionKeys = listOf(HORIZONTAL, LIFT, FOLLOW, CURVE, DESKTOP_BLUR, REACH)

@Composable
internal fun SettingsActivity.TuningPage(appearance: Boolean, back: () -> Unit) {
    val keys = if (appearance) ballKeys else motionKeys
    val values = remember { mutableStateMapOf<Option, Int>() }
    var opened by remember { mutableStateOf<SharedPreferences?>(null) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(revision) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val prefs = if (BuildConfig.DEBUG) getSharedPreferences(GestureStyle.GROUP, Context.MODE_PRIVATE)
                    else nativeApp.service?.getRemotePreferences(GestureStyle.GROUP) ?: return@runCatching null
                prefs to VisualOptions.read(prefs)
            }.getOrNull()
        }
        opened = result?.first
        keys.forEach { values[it] = result?.second?.get(it) ?: it.initial }
        loaded = true
    }
    fun save() {
        val prefs = opened ?: return
        val snapshot = keys.associateWith { values[it] ?: it.initial }
        val app = nativeApp
        app.worker.execute {
            val ok = runCatching {
                val editor = prefs.edit()
                snapshot.forEach { (key, v) -> editor.putInt(key.name, key.valid(v)) }
                editor.commit()
            }.getOrDefault(false)
            if (!ok) {
                app.toast("保存失败，请检查框架连接")
                app.main.post { if (!isDestroyed) refreshState() }
            }
        }
    }
    @Composable fun parameter(key: Option, name: String, unit: String = "%") {
        val value = values[key] ?: key.initial
        SliderPreference(
            title = name, value = value.toFloat(), valueText = if (key == FROST && value == 0) {
                if (values[LIQUID] == 1) "自动 · 16 dp" else "关闭"
            } else "$value$unit",
            valueRange = key.min.toFloat()..key.max.toFloat(), enabled = opened != null,
            onValueChange = {
                // Expose the live blur the first time it is selected on an opaque bubble.
                if (key == FROST && it.roundToInt() > 0 && values[FROST] == 0 && values[FILL_FADE] == 0 &&
                    values[LIQUID] != 1) values[FILL_FADE] = 78
                values[key] = it.roundToInt()
            }, onValueChangeFinished = { save() }
        )
    }
    SettingsFrame(if (appearance) "返回球外观" else "高级调试", back = back) { page ->
        Preferences(page) {
            if (loaded && opened == null) item { Hint("请先连接 LSPosed，再调整参数。") }
            if (appearance) {
                item {
                    Group {
                        BallSample(GestureStyle(IntArray(Option.entries.size) {
                            val key = Option.entries[it]
                            values[key] ?: key.initial
                        }))
                        val liquid = values[LIQUID] == 1
                        SwitchPreference(title = "液态玻璃水滴", summary = "实验性 · 正色、反色或按画面自动选择",
                            checked = liquid, enabled = opened != null,
                            onCheckedChange = { values[LIQUID] = if (it) 1 else 0; save() })
                        AnimatedVisibility(visible = liquid) {
                            OverlayDropdownPreference(title = "水滴配色",
                                items = listOf("正色", "反色", "自动"), selectedIndex = values[INVERT] ?: 0,
                                enabled = opened != null,
                                onSelectedIndexChange = { values[INVERT] = it; save() })
                        }
                        AnimatedVisibility(visible = !liquid) {
                            Column {
                                OverlayDropdownPreference(
                                    title = "配色", items = ballPaletteLabels,
                                    selectedIndex = ballPalettes.indexOfFirst { it.first == values[PALETTE] }
                                        .coerceAtLeast(0),
                                    enabled = opened != null,
                                    onSelectedIndexChange = { index ->
                                        values[PALETTE] = ballPalettes[index].first
                                        save()
                                    }
                                )
                                AnimatedVisibility(visible = values[PALETTE] == GestureStyle.CUSTOM_RGB) {
                                    Column {
                                        parameter(RED, "红色 R", "")
                                        parameter(GREEN, "绿色 G", "")
                                        parameter(BLUE, "蓝色 B", "")
                                    }
                                }
                            }
                        }
                    }
                    val automatic = if (values[LIQUID] == 1) values[INVERT] == 2
                        else values[PALETTE] == GestureStyle.MONO_AUTO
                    if (automatic) {
                        Hint("起手时参考状态栏图标，再按屏幕明暗占比选色。亮区多用黑箭头，暗区多用白箭头。无法判断时跟随系统深浅色，不保存画面。")
                    } else if (values[LIQUID] == 1 || values[PALETTE] == GestureStyle.MONO_NORMAL ||
                        values[PALETTE] == GestureStyle.MONO_INVERSE) {
                        Hint("正色在浅色模式下为白底黑箭头，深色模式下为黑底白箭头。反色将两者对调。普通黑白与水滴配色分别保存。")
                    }
                }
                item {
                    Group {
                        if (values[LIQUID] == 1 || values[PALETTE] == GestureStyle.MONO_AUTO ||
                            (values[FROST] ?: 0) > 0 || (values[FILL_FADE] ?: 0) > 0) {
                            parameter(RIM, "边缘描边强度")
                        }
                        parameter(FILL_FADE, "球底透明度")
                        parameter(ARROW_FADE, "箭头透明度")
                        parameter(FROST, "背景模糊", " dp")
                        parameter(SIZE, "大小")
                    }
                    Hint(if (values[LIQUID] == 1)
                        "水滴使用局部模糊和随手势变化的边缘高光。普通模糊关闭时，水滴单独采用 16 dp 模糊。"
                        else "球底透明度越高，透出的背景越多。实际模糊取决于系统的跨窗口模糊开关。")
                }
            } else {
                item {
                    Group("侧滑回桌面") {
                        ResponseChart(values[CURVE] ?: 100)
                        parameter(CURVE, "阻尼强度")
                    }
                    Hint("横轴为手指滑动距离，纵轴为桌面收到的进度。0% 是线性，100% 为默认曲线。")
                }
                item {
                    Group("小米桌面动画") {
                        parameter(HORIZONTAL, "左右偏移")
                        parameter(LIFT, "向上抬升")
                        parameter(FOLLOW, "上下跟手")
                        parameter(REACH, "窗口缩放幅度")
                        parameter(DESKTOP_BLUR, "桌面模糊")
                    }
                    Hint("仅调整侧滑回桌面时的跟手效果。底部上滑与应用内返回不受影响。")
                }
            }
            item {
                Spacer(Modifier.height(12.dp))
                TextButton(text = "恢复本页默认值", modifier = Modifier.fillMaxWidth(),
                    enabled = opened != null, onClick = {
                        keys.forEach { values[it] = it.initial }
                        save()
                    })
                Hint("松开滑块后自动保存，下次手势生效。")
            }
        }
    }
}

@Composable
private fun BallSample(style: GestureStyle) {
    // The preview ribbon is light blue. Only the real SystemUI gesture starts sampling.
    val colors = ballColors(LocalContext.current, style, bright = true)
    val drop = remember { GlassDrop() }
    val rim = remember { GlassRim() }
    val outline = remember { android.graphics.Path() }
    val clip = remember { Path() }
    Box(Modifier.fillMaxWidth().padding(12.dp).height(116.dp).clip(RoundedCornerShape(16.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF859AE7), Color(0xFFCEBDFF), Color(0xFF8FD9F0)))),
        contentAlignment = Alignment.Center) {
        val s = style.get(SIZE) / 100f
        Canvas(Modifier.fillMaxSize()) {
            val radius = 25.dp.toPx() * s
            val c = center
            // Draw the same light/dark seam twice, softened only inside the preview circle.
            fun ribbon(blur: Float) {
                val range = (1.dp.toPx() + blur).coerceAtLeast(1f)
                val start = c - Offset(range, range * .6f)
                drawRect(Brush.linearGradient(listOf(Color(0x907A59DA), Color(0xB6D7FBFF)), start,
                    c + Offset(range, range * .6f)))
            }
            ribbon(0f)
            if (style.blurDp() > 0) {
                clip.reset()
                clip.addOval(androidx.compose.ui.geometry.Rect(c, radius))
                clipPath(clip) { ribbon(style.blurDp().dp.toPx()) }
            }
            drawCircle(Color(colors.fill).copy(alpha = style.fillAlpha(1f) / 255f), radius)
            drawIntoCanvas {
                val native = it.nativeCanvas
                val save = native.save()
                native.translate(c.x - radius, c.y)
                outline.reset()
                outline.addCircle(radius, 0f, radius, android.graphics.Path.Direction.CW)
                if (style.liquid()) drop.draw(native, outline, radius * 2, radius, true,
                    colors.fill == android.graphics.Color.WHITE, 1f, 0f)
                rim.draw(native, outline, radius * 2, radius, radius, radius, true,
                    density * s, style.rimAlpha(1f))
                native.restoreToCount(save)
            }
            val r = radius * .31f
            val from = c - Offset(r * .35f, 0f)
            for (dir in listOf(-1, 1)) {
                drawLine(Color(colors.ink).copy(alpha = style.arrowAlpha(1f) / 255f),
                    from, c + Offset(r * .36f, r * dir), radius * .136f, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun ResponseChart(strength: Int) {
    val ink = MiuixTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(114.dp).padding(20.dp, 13.dp)) {
        val from = Offset(0f, size.height)
        val to = Offset(size.width, 0f)
        drawLine(ink.copy(alpha = .22f), from, to, 1.dp.toPx())
        var last = from
        for (i in 1..100) {
            val y = GestureStyle.curve(i * .01, strength)
            val p = Offset(i * .01f * size.width, (1 - y.toFloat()) * size.height)
            drawLine(ink, last, p, 2.5.dp.toPx(), StrokeCap.Round)
            last = p
        }
        drawCircle(ink, 4.dp.toPx(), from)
        drawCircle(ink, 4.dp.toPx(), to)
    }
}
