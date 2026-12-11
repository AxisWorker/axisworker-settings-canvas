package dev.gui.settingscanvas

import android.graphics.RenderEffect
import android.graphics.RuntimeShader

internal class ProgressiveBlurShader {
    private val shader = RuntimeShader(
        """
        uniform shader content;
        uniform int uMode;
        uniform float uProgress;
        uniform float uMaxRadius;
        uniform float2 uResolution;
        uniform float2 uTouchPos;

        half4 readPixel(float2 p) {
            return content.eval(clamp(p, float2(0.5), uResolution - float2(0.5)));
        }

        half4 main(float2 p) {
            float2 uv = p / uResolution;
            float amount = uProgress;
            if (uMode == 1) {
                float front = 1.26 - 1.26 * uProgress;
                amount *= smoothstep(front - 0.25, front + 0.15, uv.x);
            } else if (uMode == 3) {
                float front = 1.12 - 1.16 * uProgress;
                amount *= smoothstep(front - 0.24, front + 0.14, uv.y);
            } else if (uMode == 4) {
                float distanceFromTouch = length((p - uTouchPos) / max(uResolution.x, uResolution.y));
                amount *= smoothstep(0.36 * (1.0 - uProgress), 1.10 - 0.65 * uProgress, distanceFromTouch);
            } else if (uMode == 6) {
                float movingEdge = uProgress;
                amount *= 1.0 - smoothstep(0.015, 0.14, abs(uv.x - movingEdge));
            } else if (uMode == 7) {
                float edge = min(min(uv.x, 1.0 - uv.x), min(uv.y, 1.0 - uv.y));
                amount *= 1.0 - smoothstep(0.035, 0.19, edge);
            }
            float r = uMaxRadius * amount;
            half4 center = readPixel(p);
            if (r < 0.7) return center;
            half4 inner = readPixel(p + r * float2(0.49, 0.08))
                        + readPixel(p + r * float2(-0.49, -0.08))
                        + readPixel(p + r * float2(-0.08, 0.49))
                        + readPixel(p + r * float2(0.08, -0.49));
            half4 outer = readPixel(p + r * float2(0.92, 0.38))
                        + readPixel(p + r * float2(0.38, 0.92))
                        + readPixel(p + r * float2(-0.38, 0.92))
                        + readPixel(p + r * float2(-0.92, 0.38))
                        + readPixel(p + r * float2(-0.92, -0.38))
                        + readPixel(p + r * float2(-0.38, -0.92))
                        + readPixel(p + r * float2(0.38, -0.92))
                        + readPixel(p + r * float2(0.92, -0.38));
            return center * 0.20 + inner * 0.10 + outer * 0.05;
        }
        """.trimIndent()
    )

    fun effect(style: TransitionStyle, progress: Float, radius: Float, width: Int, height: Int, x: Float, y: Float): RenderEffect {
        shader.setIntUniform("uMode", style.ordinal)
        shader.setFloatUniform("uProgress", progress)
        shader.setFloatUniform("uMaxRadius", radius)
        shader.setFloatUniform("uResolution", width.toFloat(), height.toFloat())
        shader.setFloatUniform("uTouchPos", x * width, y * height)
        return RenderEffect.createRuntimeShaderEffect(shader, "content")
    }
}
