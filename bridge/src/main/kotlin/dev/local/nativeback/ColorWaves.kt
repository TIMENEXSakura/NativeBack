package dev.local.nativeback

import android.animation.ValueAnimator
import android.graphics.RuntimeShader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.isActive

// Opaque, procedural color only. No snapshots of the underlying windows or wallpaper.
private const val WAVES = """
uniform float2 extent;
uniform float seconds;
uniform float night;
half4 main(float2 pixel) {
    float2 uv = pixel / max(extent, float2(1.0));
    float t = seconds;
    float2 p = uv;
    p.x += .084 * sin(5.1 * uv.y + t * 1.12) + .045 * cos(4.0 * uv.x - t);
    p.y += .052 * sin(3.8 * uv.x - t);
    float2 blushAt = float2(.21 + .114 * sin(t), .33 + .135 * sin(.81 * t));
    float2 iceAt = float2(.71 - .23 * sin(t), .39 + .14 * cos(.76 * t));
    float2 violetAt = float2(.56 + .27 * cos(.94 * t), .181 + .123 * sin(t * 1.04));
    float blush = 1.0 - smoothstep(.0, .29, length((p-blushAt) * float2(1.12, 1.66)));
    float ice = 1.0 - smoothstep(.0, .70, length((p-iceAt) * float2(1.04, 1.51)));
    float violet = 1.0 - smoothstep(.02, .79, length((p-violetAt) * float2(.93, 1.59)));
    float cycle = .5 + .5 * sin(t * .86 - .35);
    float3 base = mix(float3(.878,.913,1.0), float3(.911,.889,1.0), smoothstep(.0,.58,p.y));
    float3 plum = mix(float3(.697,.653,1.0),float3(.816,.692,1.0),cycle);
    float3 frost = mix(float3(.547,.686,1.0),float3(.603,.867,1.0),cycle);
    base = mix(base, plum, .87 * violet);
    base = mix(base, frost, .86 * ice);
    base = mix(base, float3(.997,.704,.802), blush * (.65 + .16 * cycle));
    float3 dark = max(float3(.075), base - float3(.56,.56,.53)) * float3(.74,.65,.75);
    float3 wash = mix(base, dark, night);
    wash = mix(wash, mix(float3(.967), float3(.052), night), smoothstep(.54, .945, uv.y));
    return half4(wash, 1.0);
}
"""

@Composable
internal fun ColorWaves(dark: Boolean) {
    val shader = remember { RuntimeShader(WAVES) }
    val brush = remember(shader) { ShaderBrush(shader) }
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    val elapsed = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(owner, view, dark) {
        val time = FlowClock(dark)
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            while (isActive && ValueAnimator.areAnimatorsEnabled()) {
                withFrameNanos { now ->
                    if (last != 0L) elapsed.floatValue = time.advance((now - last) * 1e-9)
                    last = now
                }
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        shader.setFloatUniform("extent", size.width, size.height)
        shader.setFloatUniform("night", if (dark) 1f else 0f)
        shader.setFloatUniform("seconds", elapsed.floatValue)
        drawRect(brush)
    }
}
