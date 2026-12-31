package com.jmgo.jellylite.ui.common

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import android.view.View
import androidx.annotation.RequiresApi

/**
 * Android 13+（API 33+）原生 GPU 液态玻璃折射着色器（移植自 dashersw/liquid-glass-js 多层 SDF 折射）。
 *
 * 特性：
 * - 多项式平滑并集 smin(dLens, dTrail, k)：移动时主透镜与尾滴自动融合成拉丝水滴液桥；
 * - 仅在曲面弯月面倒角带（约 0..14dp）按法线折射底层真实像素并叠加边缘 RGB 色散；
 * - 左上银白强高光 + 右下柔和冰蓝二次反光 + 流动镜面光波，彻底消除扁平实白线框感；
 * - 中心内容区域保持零模糊与零遮挡，确保文字/图标/海报 100% 锐利可读。
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object LiquidGlassShaderEffect {

    private const val TAG = "LiquidGlassShader"

    private const val SHADER_SRC = """
        uniform shader content;
        uniform float2 u_resolution;
        uniform float u_density;
        uniform float4 u_lens;
        uniform float4 u_trail;
        uniform float u_lensRadius;
        uniform float u_trailRadius;
        uniform float u_smoothK;
        uniform float u_alpha;
        uniform float u_motion;
        uniform float u_sheenProgress;
        uniform float u_hasClip;
        uniform float4 u_clip;

        float sdRoundBox(float2 p, float4 rect, float radius) {
            float2 c = (rect.xy + rect.zw) * 0.5;
            float2 halfSize = max((rect.zw - rect.xy) * 0.5, float2(1.0, 1.0));
            float r = clamp(radius, 0.0, min(halfSize.x, halfSize.y));
            float2 q = abs(p - c) - (halfSize - float2(r, r));
            return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
        }

        float smin(float a, float b, float k) {
            if (k <= 0.001) return min(a, b);
            float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
            return mix(b, a, h) - k * h * (1.0 - h);
        }

        float sceneSdf(float2 p) {
            float dLens = sdRoundBox(p, u_lens, u_lensRadius);
            if (u_smoothK <= 0.5) return dLens;
            float dTrail = sdRoundBox(p, u_trail, u_trailRadius);
            return smin(dLens, dTrail, u_smoothK);
        }

        float2 sceneNormal(float2 p) {
            float eps = max(1.0, u_density * 0.85);
            float dx = sceneSdf(p + float2(eps, 0.0)) - sceneSdf(p - float2(eps, 0.0));
            float dy = sceneSdf(p + float2(0.0, eps)) - sceneSdf(p - float2(0.0, eps));
            float len = max(length(float2(dx, dy)), 0.0001);
            return float2(dx, dy) / len;
        }

        half4 main(float2 coord) {
            half4 baseColor = content.eval(coord);
            if (u_alpha <= 0.005) return baseColor;

            if (u_hasClip > 0.5) {
                if (coord.x < u_clip.x || coord.x > u_clip.z || coord.y < u_clip.y || coord.y > u_clip.w) {
                    return baseColor;
                }
            }

            float d = sceneSdf(coord);
            float dDp = d / max(u_density, 0.5);

            // 远端像素直接透传，节省 GPU 采样开销
            if (dDp > 12.0) return baseColor;

            // 外缘极柔和冰白环境微光（不压暗周边）
            if (dDp >= 0.0) {
                float halo = exp(-dDp * 0.48) * 0.14 * u_alpha;
                float3 haloCol = float3(0.84, 0.91, 1.0);
                return half4(clamp(float3(baseColor.rgb) + haloCol * halo, 0.0, 1.0), baseColor.a);
            }

            float distInDp = -dDp;
            float2 n = sceneNormal(coord);

            // 液态玻璃曲面倒角折射（参考 dashersw/liquid-glass-js edge/rim/ripple 分层衰减）
            float rimMask = exp(-distInDp * 0.28);
            float edgeMask = exp(-distInDp * 0.12);
            float ripple = sin(distInDp * 1.65 - u_sheenProgress * 9.0) * 0.28 * u_motion * rimMask;
            float refractStrength = (rimMask * 8.5 + edgeMask * 2.2) * u_density * u_alpha * (1.0 + u_motion * 0.55);
            float2 refractOffset = -n * (refractStrength + ripple * u_density * 2.2);

            // 边缘轻度 RGB 棱镜色散（macOS Liquid Glass 特征）
            float chromaPx = rimMask * (1.6 + u_motion * 1.8) * u_density * u_alpha;
            float2 rCoord = clamp(coord + refractOffset - n * chromaPx, float2(0.0), u_resolution);
            float2 gCoord = clamp(coord + refractOffset, float2(0.0), u_resolution);
            float2 bCoord = clamp(coord + refractOffset + n * chromaPx, float2(0.0), u_resolution);

            float3 refracted = float3(
                content.eval(rCoord).r,
                content.eval(gCoord).g,
                content.eval(bCoord).b
            );

            // 仅在倒角边缘应用折射混合，中心文字与海报保持锐利
            float refractMix = clamp((rimMask * 0.95 + u_motion * edgeMask * 0.45) * u_alpha, 0.0, 1.0);
            float3 col = mix(float3(baseColor.rgb), refracted, refractMix);

            // 通透水珠晶体微提亮（低透明度，绝不灰蒙蒙）
            float innerTint = (0.045 + rimMask * 0.10 + u_motion * 0.045) * u_alpha;
            float3 glassTint = mix(float3(0.84, 0.91, 1.0), float3(1.0, 1.0, 1.0), clamp(0.5 - n.y * 0.5, 0.0, 1.0));
            col = mix(col, glassTint, innerTint);

            // 方向性弯月面高光（彻底去掉生硬均匀白框）
            float2 lightDir = normalize(float2(-0.52, -0.85));
            float ndl = dot(n, lightDir);
            float topLeftSpec = pow(clamp(ndl, 0.0, 1.0), 1.45);
            float bottomRightBounce = pow(clamp(-ndl, 0.0, 1.0), 2.1) * 0.58;

            // 外缘 1.25dp 极细液态折光边 + 内侧柔化弯月面高光带
            float fineRim = exp(-pow(distInDp - 0.65, 2.0) * 1.35);
            float innerArc = exp(-pow(distInDp - 3.6, 2.0) * 0.16) * (topLeftSpec * 0.85 + 0.06);

            float rimEnergy = (0.14 + topLeftSpec * 0.86 + bottomRightBounce * 0.65) * fineRim * u_alpha;
            float3 rimColor = mix(float3(0.82, 0.90, 1.0), float3(1.0, 1.0, 1.0), topLeftSpec);
            col += rimColor * rimEnergy * 0.85;
            col += float3(1.0, 1.0, 1.0) * innerArc * 0.24 * u_alpha;

            // 流动镜面光波（仅在移动期间掠过玻璃弧面）
            if (u_motion > 0.02) {
                float spanX = max(u_lens.z - u_lens.x, 24.0);
                float waveX = mix(u_lens.x - spanX * 0.35, u_lens.z + spanX * 0.35, u_sheenProgress);
                float band = exp(-pow((coord.x - waveX) / max(spanX * 0.26, 18.0), 2.0));
                float sheen = band * u_motion * u_alpha * 0.26 * (0.45 + edgeMask * 0.55);
                col += float3(0.95, 0.98, 1.0) * sheen;
            }

            return half4(clamp(col, 0.0, 1.0), baseColor.a);
        }
    """

    private var cachedShader: RuntimeShader? = null
    private var compileFailed: Boolean = false

    val isAvailable: Boolean
        get() = !compileFailed && ensureShader() != null

    private fun ensureShader(): RuntimeShader? {
        if (compileFailed) return null
        cachedShader?.let { return it }
        return runCatching {
            RuntimeShader(SHADER_SRC)
        }.onFailure { e ->
            compileFailed = true
            Log.w(TAG, "AGSL RuntimeShader 编译失败，自动降级为 Canvas 弯月面液态玻璃", e)
        }.getOrNull()?.also { cachedShader = it }
    }

    fun applyTo(
        targetView: View,
        density: Float,
        lensLeft: Float,
        lensTop: Float,
        lensRight: Float,
        lensBottom: Float,
        lensRadius: Float,
        trailLeft: Float,
        trailTop: Float,
        trailRight: Float,
        trailBottom: Float,
        trailRadius: Float,
        smoothK: Float,
        alpha: Float,
        motion: Float,
        sheenProgress: Float,
        hasClip: Boolean,
        clipLeft: Float,
        clipTop: Float,
        clipRight: Float,
        clipBottom: Float
    ): Boolean {
        val shader = ensureShader() ?: return false
        if (alpha <= 0.005f || targetView.width <= 0 || targetView.height <= 0) {
            clear(targetView)
            return true
        }
        return runCatching {
            shader.setFloatUniform("u_resolution", targetView.width.toFloat(), targetView.height.toFloat())
            shader.setFloatUniform("u_density", density)
            shader.setFloatUniform("u_lens", lensLeft, lensTop, lensRight, lensBottom)
            shader.setFloatUniform("u_trail", trailLeft, trailTop, trailRight, trailBottom)
            shader.setFloatUniform("u_lensRadius", lensRadius)
            shader.setFloatUniform("u_trailRadius", trailRadius)
            shader.setFloatUniform("u_smoothK", smoothK)
            shader.setFloatUniform("u_alpha", alpha)
            shader.setFloatUniform("u_motion", motion)
            shader.setFloatUniform("u_sheenProgress", sheenProgress)
            shader.setFloatUniform("u_hasClip", if (hasClip) 1f else 0f)
            shader.setFloatUniform("u_clip", clipLeft, clipTop, clipRight, clipBottom)
            targetView.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"))
            true
        }.getOrElse { e ->
            compileFailed = true
            Log.w(TAG, "AGSL RenderEffect 应用失败，降级为 Canvas 模式", e)
            clear(targetView)
            false
        }
    }

    fun clear(targetView: View) {
        targetView.setRenderEffect(null)
    }
}
