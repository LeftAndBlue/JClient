package com.jmgo.jellylite.ui.common

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import android.view.View
import androidx.annotation.RequiresApi
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 纯 JVM 可测的液态玻璃脏区包围盒（Damage Bounding Box）与静止 Uniform 冻结判定数学模块。
 */
internal object LiquidGlassShaderMath {

    private const val HALO_RADIUS_DP = 14f
    private const val COORD_EPSILON_PX = 0.25f
    private const val SCALAR_EPSILON = 0.002f

    data class DamageBox(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        val isEmpty: Boolean get() = right <= left || bottom <= top

        fun contains(x: Float, y: Float): Boolean =
            x >= left && x <= right && y >= top && y <= bottom
    }

    data class UniformSnapshot(
        val width: Int,
        val height: Int,
        val density: Float,
        val lensLeft: Float,
        val lensTop: Float,
        val lensRight: Float,
        val lensBottom: Float,
        val lensRadius: Float,
        val trailLeft: Float,
        val trailTop: Float,
        val trailRight: Float,
        val trailBottom: Float,
        val trailRadius: Float,
        val smoothK: Float,
        val alpha: Float,
        val motion: Float,
        val sheenProgress: Float,
        val hasClip: Boolean,
        val clipLeft: Float,
        val clipTop: Float,
        val clipRight: Float,
        val clipBottom: Float
    ) {
        val isSettled: Boolean
            get() = motion <= 0.001f && smoothK <= 0.001f

        /**
         * 当滑移动画已结束（motion/smoothK 为 0）且目标与裁剪区均无位移时返回 true，
         * 冻结 Uniform 上传与 RenderEffect 重建。
         */
        fun isStaticEquivalentTo(other: UniformSnapshot): Boolean {
            if (!isSettled || !other.isSettled) return false
            if (width != other.width || height != other.height || hasClip != other.hasClip) return false
            if (abs(density - other.density) > SCALAR_EPSILON) return false
            if (abs(alpha - other.alpha) > SCALAR_EPSILON) return false
            if (abs(lensLeft - other.lensLeft) > COORD_EPSILON_PX ||
                abs(lensTop - other.lensTop) > COORD_EPSILON_PX ||
                abs(lensRight - other.lensRight) > COORD_EPSILON_PX ||
                abs(lensBottom - other.lensBottom) > COORD_EPSILON_PX ||
                abs(lensRadius - other.lensRadius) > COORD_EPSILON_PX
            ) {
                return false
            }
            if (hasClip && (
                abs(clipLeft - other.clipLeft) > COORD_EPSILON_PX ||
                    abs(clipTop - other.clipTop) > COORD_EPSILON_PX ||
                    abs(clipRight - other.clipRight) > COORD_EPSILON_PX ||
                    abs(clipBottom - other.clipBottom) > COORD_EPSILON_PX
                )
            ) {
                return false
            }
            return true
        }
    }

    /**
     * 计算主透镜（及运动期间尾滴/元球液桥）在屏幕坐标系下的脏区包围盒，
     * 着色器入口对包围盒外 95%+ 背景像素零 SDF 计算直接短路透传。
     */
    fun computeDamageBoundingBox(
        viewWidth: Float,
        viewHeight: Float,
        density: Float,
        lensLeft: Float,
        lensTop: Float,
        lensRight: Float,
        lensBottom: Float,
        trailLeft: Float,
        trailTop: Float,
        trailRight: Float,
        trailBottom: Float,
        smoothK: Float,
        hasClip: Boolean,
        clipLeft: Float,
        clipTop: Float,
        clipRight: Float,
        clipBottom: Float
    ): DamageBox {
        if (viewWidth <= 0f || viewHeight <= 0f) {
            return DamageBox(0f, 0f, 0f, 0f)
        }
        val includeTrail = smoothK > 0.5f
        val unionL = if (includeTrail) min(lensLeft, trailLeft) else lensLeft
        val unionT = if (includeTrail) min(lensTop, trailTop) else lensTop
        val unionR = if (includeTrail) max(lensRight, trailRight) else lensRight
        val unionB = if (includeTrail) max(lensBottom, trailBottom) else lensBottom

        val pad = HALO_RADIUS_DP * max(density, 0.5f) + smoothK.coerceAtLeast(0f)
        var left = (unionL - pad).coerceIn(0f, viewWidth)
        var top = (unionT - pad).coerceIn(0f, viewHeight)
        var right = (unionR + pad).coerceIn(0f, viewWidth)
        var bottom = (unionB + pad).coerceIn(0f, viewHeight)

        if (hasClip) {
            left = max(left, clipLeft.coerceIn(0f, viewWidth))
            top = max(top, clipTop.coerceIn(0f, viewHeight))
            right = min(right, clipRight.coerceIn(0f, viewWidth))
            bottom = min(bottom, clipBottom.coerceIn(0f, viewHeight))
        }
        return if (right <= left || bottom <= top) {
            DamageBox(0f, 0f, 0f, 0f)
        } else {
            DamageBox(left, top, right, bottom)
        }
    }
}

/**
 * Android 13+（API 33+）原生 GPU 液态玻璃折射着色器（移植自 dashersw/liquid-glass-js 多层 SDF 折射）。
 *
 * 性能优化特性：
 * - 入口脏区包围盒（Damage Bounding Box）短路：95%+ 透镜外背景像素零 SDF 计算直接返回；
 * - 静止 Uniform 冻结：滑移动画结束且目标未发生滚动位移时跳过 Uniform 上传与 RenderEffect 重建；
 * - Android 8–12（含 MT9669 Android 11）完全不进入此类，保持零实时模糊 Canvas 透镜护栏。
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object LiquidGlassShaderEffect {

    private const val TAG = "LiquidGlassShader"

    internal const val SHADER_SRC = """
        uniform shader content;
        uniform float2 u_resolution;
        uniform float u_density;
        uniform float4 u_damageBox;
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
            // 入口脏区包围盒（Damage Bounding Box）短路：透镜外像素直接透传，零 SDF/法线/色散开销
            if (u_alpha <= 0.005 ||
                coord.x < u_damageBox.x || coord.x > u_damageBox.z ||
                coord.y < u_damageBox.y || coord.y > u_damageBox.w) {
                return content.eval(coord);
            }

            half4 baseColor = content.eval(coord);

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
    private var lastAppliedTarget: WeakReference<View>? = null
    private var lastAppliedSnapshot: LiquidGlassShaderMath.UniformSnapshot? = null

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
        val w = targetView.width
        val h = targetView.height
        if (alpha <= 0.005f || w <= 0 || h <= 0) {
            clear(targetView)
            return true
        }
        val damageBox = LiquidGlassShaderMath.computeDamageBoundingBox(
            viewWidth = w.toFloat(),
            viewHeight = h.toFloat(),
            density = density,
            lensLeft = lensLeft,
            lensTop = lensTop,
            lensRight = lensRight,
            lensBottom = lensBottom,
            trailLeft = trailLeft,
            trailTop = trailTop,
            trailRight = trailRight,
            trailBottom = trailBottom,
            smoothK = smoothK,
            hasClip = hasClip,
            clipLeft = clipLeft,
            clipTop = clipTop,
            clipRight = clipRight,
            clipBottom = clipBottom
        )
        if (damageBox.isEmpty) {
            clear(targetView)
            return true
        }

        val snapshot = LiquidGlassShaderMath.UniformSnapshot(
            width = w,
            height = h,
            density = density,
            lensLeft = lensLeft,
            lensTop = lensTop,
            lensRight = lensRight,
            lensBottom = lensBottom,
            lensRadius = lensRadius,
            trailLeft = trailLeft,
            trailTop = trailTop,
            trailRight = trailRight,
            trailBottom = trailBottom,
            trailRadius = trailRadius,
            smoothK = smoothK,
            alpha = alpha,
            motion = motion,
            sheenProgress = sheenProgress,
            hasClip = hasClip,
            clipLeft = clipLeft,
            clipTop = clipTop,
            clipRight = clipRight,
            clipBottom = clipBottom
        )
        val prevSnapshot = lastAppliedSnapshot
        if (lastAppliedTarget?.get() === targetView &&
            prevSnapshot != null &&
            snapshot.isStaticEquivalentTo(prevSnapshot)
        ) {
            // 动画已静止且透镜/裁剪区无位移：冻结 Uniform 刷新与 RenderEffect 分配
            return true
        }

        return runCatching {
            shader.setFloatUniform("u_resolution", w.toFloat(), h.toFloat())
            shader.setFloatUniform("u_density", density)
            shader.setFloatUniform("u_damageBox", damageBox.left, damageBox.top, damageBox.right, damageBox.bottom)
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
            lastAppliedTarget = WeakReference(targetView)
            lastAppliedSnapshot = snapshot
            true
        }.getOrElse { e ->
            compileFailed = true
            Log.w(TAG, "AGSL RenderEffect 应用失败，降级为 Canvas 模式", e)
            clear(targetView)
            false
        }
    }

    fun clear(targetView: View) {
        lastAppliedTarget = null
        lastAppliedSnapshot = null
        targetView.setRenderEffect(null)
    }
}
