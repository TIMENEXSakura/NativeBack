package dev.local.nativeback

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import android.graphics.RenderNode
import android.graphics.RenderEffect

/**
 * Translucent rim over the live ViewRoot blur. No screen texture, task snapshot or offscreen
 * layer is needed. The highlight moves with the spring, including the mirrored right edge.
 */
internal class GlassDrop {
    private val backdrop = runCatching {
        val setBackdrop = RenderNode::class.java.getMethod("setBackdropRenderEffect", RenderEffect::class.java)
        val program = RuntimeShader(LENS)
        val refract = RenderEffect.createRuntimeShaderEffect(program, "scene")
        RenderNode("NativeBack.Drop").apply {
            setPosition(0, 0, 160, 160)
            setClipToBounds(true)
            // A single retained display list in lens coordinates, scaled by the parent canvas.
            val canvas = beginRecording()
            try { canvas.drawCircle(80f, 80f, 79.5f, Paint().apply { color = 0x01ffffff }) }
            finally { endRecording() }
            setBackdrop.invoke(this, refract)
        }
    }.getOrNull()
    var backdropFrames = 0
        private set
    var rimFrames = 0
        private set
    private var backdropFailed = false
    private val shader = runCatching { RuntimeShader(PROGRAM) }.getOrNull()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = this@GlassDrop.shader
    }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var failed = false
    fun draw(canvas: Canvas, outline: Path, width: Float, halfHeight: Float,
             left: Boolean, light: Boolean, alpha: Float, tilt: Float) {
        if (width < 2f || halfHeight < 1f || alpha <= .01f) return
        val coverage = alpha.coerceIn(0f, 1f)
        if (backdrop != null && !backdropFailed && canvas.isHardwareAccelerated) {
            val save = canvas.save()
            try {
                canvas.clipPath(outline)
                canvas.translate(0f, -halfHeight)
                canvas.scale(width / 160f, halfHeight / 80f)
                backdrop.alpha = coverage
                canvas.drawRenderNode(backdrop)
                backdropFrames++
            } catch (_: RuntimeException) {
                backdropFailed = true
            } finally { canvas.restoreToCount(save) }
        }
        if (!failed && shader != null && canvas.isHardwareAccelerated) {
            try {
                shader.setFloatUniform("lens", width * .5f, halfHeight, if (left) 1f else -1f, if (light) 1f else 0f)
                shader.setFloatUniform("tilt", tilt.coerceIn(-1f, 1f))
                paint.alpha = (255 * coverage).toInt()
                canvas.drawPath(outline, paint)
                rimFrames++
                return
            } catch (_: RuntimeException) {
                failed = true
            }
        }
        stroke.strokeWidth = (halfHeight * .042f).coerceAtLeast(1f)
        stroke.color = if (light) Color.WHITE else 0xffc2c9e0.toInt()
        stroke.alpha = (120 * coverage).toInt()
        canvas.drawPath(outline, stroke)
    }

    private companion object {
        // Independent implementation of a curved lens using the Android RenderNode backdrop
        // API and AGSL approach documented by HyperLight (KiminonawaResa, contributor Aymon).
        // Coordinates are within the dedicated 160 x 160 lens. Never sample outside the node.
        const val LENS = """
            uniform shader scene;
            half4 main(float2 p) {
                float2 v = (p - float2(80.0)) / 80.0;
                float r = min(length(v), 1.0);
                float glass = smoothstep(0.20, 1.00, r);
                float slope = 1.0 - sqrt(max(0.0, 1.0 - r * r));
                float2 bend = v * (3.2 + glass * slope * 15.2);
                float2 ray = p - bend;
                float2 fringe = v * (glass * glass * 1.9);
                half4 a = scene.eval(clamp(ray-fringe, float2(0.5), float2(159.5)));
                half4 b = scene.eval(clamp(ray, float2(0.5), float2(159.5)));
                half4 c = scene.eval(clamp(ray+fringe, float2(0.5), float2(159.5)));
                half coverage = max(a.a, max(b.a, c.a));
                return half4(a.r, b.g, c.b, coverage);
            }
        """
        // Path clipping supplies the exact changing AOSP silhouette. Use a signed distance
        // inside its capsule for lighting. The specular lobe stays at screen top-left.
        const val PROGRAM = """
            uniform float4 lens;
            uniform float tilt;
            half4 main(float2 p) {
                float2 radii = max(lens.xy, float2(1.0));
                float2 q = float2((p.x - radii.x) * lens.z, p.y);
                float radius = min(radii.x, radii.y);
                float2 inset = radii - radius;
                float2 v = q - clamp(q, -inset, inset);
                float r = clamp(length(v) / radius, 0.0, 1.0);
                float2 n = v / max(length(v), 0.01);
                float2 sun = normalize(float2(-0.56 + 0.24 * tilt, -0.82));
                float l = dot(sun, n);
                float band = smoothstep(0.73, 1.0, r);
                float edge = smoothstep(0.936, 0.998, r);
                float glint = pow(max(0.0, l), 7.0);
                float echo = pow(max(0.0, -l), 10.0);
                float spec = edge * (0.19 + 0.44 * glint + 0.29 * echo)
                           + band * (0.23 * glint + 0.10 * echo);
                float d = length(q / radii - float2(-0.23 + tilt * 0.20, -0.61));
                spec += (1.0 - smoothstep(0.08, 0.51, d)) * 0.13;
                float shade = (band - edge) * (0.11 + 0.10 * (1.0-glint));
                float3 tint = mix(float3(0.06,0.075,0.10), float3(0.96,0.975,1.0), lens.w);
                float body = 0.018 + 0.07 * r * r;
                float a = min(1.0, spec + shade + body);
                float3 rgb = tint * body + float3(0.99,1.0,1.0) * spec + float3(0.055) * shade;
                return half4(min(rgb, float3(a)), a);
            }
        """
    }
}
