package app.com.tmlpocket.feature.launcher.ui

import android.annotation.TargetApi
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color

/**
 * Android 13+ (API 33+) AGSL RuntimeShader implementing the optical model from
 * shayann07/liquidglass (Apache-2.0):
 *  - Squircle (L4) and capsule/rounded-rect (L2) signed distance field + closed-form normal
 *  - Clear variant (`GlassStyle.Clear`, profile 0): Snell bevel refraction (IOR 1.5, band 28 dp,
 *    depth 16 dp * sizeTerm), dispersion 0.030, mirror 0.22, crisp-rim scatter (4 dp), white tint
 *    at 0.04 * sizeTerm (zero adaptivity), bevel 4 dp, specular 0.70, counterLight 0.35,
 *    edgeLight 1.0, Schlick Fresnel 0.14, Oklab chroma highlight 0.70, innerShadow 0.05
 *  - Regular variant (`GlassStyle.inApp`, profile 1): measured 0.6*R corner rest lens,
 *    two-kernel tone + dark bow + lift, bevel 1.33 dp (bevelPeak 0.25), specular 0.25,
 *    counterLight 1.0, glow 0.05
 *  - GlassLight.Default = (-0.35, -0.94) + unlit-side outerContour for separation without a flat stroke
 */
@TargetApi(33)
internal class VideoGlassEffect {
    private companion object {
        const val MAX_REGIONS = 40
    }

    private val shader =
        RuntimeShader(
            """
        uniform shader frame;
        uniform float4 rects[$MAX_REGIONS];
        uniform float4 clips[$MAX_REGIONS];
        uniform float  radii[$MAX_REGIONS];
        uniform float  powers[$MAX_REGIONS];
        uniform float  blurFactors[$MAX_REGIONS];
        uniform float  materializes[$MAX_REGIONS];
        uniform float2 size;
        uniform int    count;
        uniform float  density;
        uniform float  isClear;
        uniform float  isDark;
        uniform float  lensing;
        uniform float  blurScale;
        uniform float  highlightScale;
        uniform float  reduceTransparency;
        uniform float  tintAmount;
        uniform float4 customTint; // rgb + hasCustom (a > 0)
        uniform float  scrollFeather;
        uniform float2 pointer;

        const float CLEAR_MAX_SNELL = 0.9884704;

        float2 lightDir() { return float2(-0.35, -0.94); }

        half4 sampleFrame(float2 p) { return frame.eval(clamp(p, float2(0.5), size - 0.5)); }

        float lnNorm(float2 v, float n) {
            if (n <= 2.001) return length(v);
            return pow(pow(v.x, n) + pow(v.y, n), 1.0 / n);
        }

        float sdRoundRect(float2 p, float2 halfSize, float radius, float power) {
            float r = min(radius, min(halfSize.x, halfSize.y));
            float2 q = abs(p) - halfSize + r;
            return min(max(q.x, q.y), 0.0) + lnNorm(max(q, float2(0.0)), power) - r;
        }

        float2 gradRoundRect(float2 p, float2 halfSize, float radius, float power, float widen) {
            float r = min(radius, min(halfSize.x, halfSize.y));
            float gradR = min(r * widen, min(halfSize.x, halfSize.y));
            float2 q = abs(p) - halfSize + gradR;
            float2 s = float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
            if (q.x > 0.0 && q.y > 0.0) {
                float L = lnNorm(q, power);
                if (L <= 1e-5) return s * float2(0.70710678, 0.70710678);
                if (power <= 2.001) return s * (q / L);
                float2 w = float2(pow(q.x / L, power - 1.0), pow(q.y / L, power - 1.0));
                float wl = length(w);
                return (wl <= 1e-5) ? s * float2(0.70710678, 0.70710678) : s * (w / wl);
            }
            float ax = step(q.y, q.x);
            return s * float2(ax, 1.0 - ax);
        }

        float cornerWeight(float2 p, float2 halfSize, float radius) {
            float r = min(radius, min(halfSize.x, halfSize.y));
            float2 q = abs(p) - halfSize + r;
            float soft = max(r * 0.2, 1.0);
            float c = smoothstep(-soft, 0.0, min(q.x, q.y));
            float shortHalf = max(min(halfSize.x, halfSize.y), 1e-4);
            return mix(c, 1.0, smoothstep(0.9, 1.0, r / shortHalf));
        }

        float restSourceLegacy(float u) {
            if (u >= 0.76) return u;
            if (u >= 0.62) return 0.64 + 0.857 * (u - 0.62);
            if (u >= 0.38) return 0.55 + 0.375 * (u - 0.38);
            if (u >= 0.14) return 0.55;
            return 0.55 + 0.93 * (0.14 - u);
        }

        float bevelSlope(float e, float p) {
            float u = 1.0 - clamp(e, 0.002, 0.998);
            float up = pow(u, p);
            return pow(u, p - 1.0) / pow(max(1.0 - up, 1e-4), 1.0 - 1.0 / p);
        }

        float snellShift(float slope, float ior) {
            float inv = inversesqrt(1.0 + slope * slope);
            float si = slope * inv;
            float ci = inv;
            float st = si / max(ior, 1.0001);
            float ct = sqrt(max(1.0 - st * st, 0.0));
            return (si * ct - ci * st) / max(ci * ct + si * st, 1e-4);
        }

        float3 toLinearApprox(float3 c) { return c * c; }
        float3 fromLinearApprox(float3 c) { return sqrt(max(c, float3(0.0))); }

        float3 linearToOklab(float3 c) {
            float l = 0.4122214708 * c.r + 0.5363325363 * c.g + 0.0514459929 * c.b;
            float m = 0.2119034982 * c.r + 0.6806995451 * c.g + 0.1073969566 * c.b;
            float s = 0.0883024619 * c.r + 0.2817188376 * c.g + 0.6299787005 * c.b;
            float l_ = pow(max(l, 0.0), 0.3333333333);
            float m_ = pow(max(m, 0.0), 0.3333333333);
            float s_ = pow(max(s, 0.0), 0.3333333333);
            return float3(
                0.2104542553 * l_ + 0.7936177850 * m_ - 0.0040720468 * s_,
                1.9779984951 * l_ - 2.4285922050 * m_ + 0.4505937099 * s_,
                0.0259040371 * l_ + 0.7827717662 * m_ - 0.8086757660 * s_);
        }

        float3 oklabToLinear(float3 lab) {
            float l_ = lab.x + 0.3963377774 * lab.y + 0.2158037573 * lab.z;
            float m_ = lab.x - 0.1055613458 * lab.y - 0.0638541728 * lab.z;
            float s_ = lab.x - 0.0894841775 * lab.y - 1.2914855480 * lab.z;
            float l = l_ * l_ * l_;
            float m = m_ * m_ * m_;
            float s = s_ * s_ * s_;
            return float3(
                 4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
                -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
                -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s);
        }

        half3 applyHighlight(half3 col, float amount, float chroma) {
            if (amount <= 0.001) return col;
            half3 additive = col + half3(half(amount));
            if (chroma <= 0.0) return additive;
            float3 lab = linearToOklab(toLinearApprox(float3(col)));
            lab.x = lab.x + amount * 0.90;
            lab.yz = lab.yz * (1.0 + amount * 1.20);
            half3 lifted = half3(fromLinearApprox(clamp(oklabToLinear(lab), float3(0.0), float3(1.0))));
            return mix(additive, lifted, half(clamp(chroma, 0.0, 1.0)));
        }

        half3 scatter9(float2 center, float r) {
            if (r < 0.35) return sampleFrame(center).rgb;
            float2 a = float2(r, 0.0);
            float2 b = float2(0.0, r);
            half3 sum = sampleFrame(center).rgb * half(0.25);
            sum += (sampleFrame(center + a).rgb + sampleFrame(center - a).rgb
                  + sampleFrame(center + b).rgb + sampleFrame(center - b).rgb) * half(0.125);
            float2 d1 = float2(r, r) * 0.68;
            float2 d2 = float2(d1.x, -d1.y);
            sum += (sampleFrame(center + d1).rgb + sampleFrame(center - d1).rgb
                  + sampleFrame(center + d2).rgb + sampleFrame(center - d2).rgb) * half(0.0625);
            return sum;
        }

        float outerContourAlpha(float2 n, float band, float strength, float floorShare) {
            float side = pow(max(1.0 - abs(dot(n, lightDir())), 0.0), 0.75);
            return clamp(band * strength * mix(floorShare, 1.0, side), 0.0, 1.0);
        }

        half4 main(float2 p) {
            half4 original = sampleFrame(p);
            if (count <= 0) return original;
            float pad = 2.0 * density;
            for (int i = 0; i < $MAX_REGIONS; ++i) {
                if (i >= count) break;
                float mat = clamp(materializes[i], 0.0, 1.0);
                if (mat <= 0.004) continue;
                float4 box = rects[i];
                float4 clip = clips[i];
                float2 lo = max(box.xy, clip.xy);
                float2 hi = min(box.zw, clip.zw);
                if (p.x < lo.x - pad || p.y < lo.y - pad || p.x >= hi.x + pad || p.y >= hi.y + pad) continue;

                float2 halfBox = (box.zw - box.xy) * 0.5;
                if (halfBox.x < 1.0 || halfBox.y < 1.0) continue;
                float2 local = p - (box.xy + halfBox);
                float radius = min(radii[i], min(halfBox.x, halfBox.y));
                float power = powers[i];
                float d = sdRoundRect(local, halfBox, radius, power);
                float coverage = clamp(0.5 - d, 0.0, 1.0);

                // iOS 27 outerContour: lies outside the outline (1.5 px wide centred 0.25 px outside),
                // strongest at unlit sides, subtle floor at lit poles in light mode.
                float contourStrength = mix(0.22, 0.42, isDark);
                float contourFloor = mix(0.22, 0.0, isDark);
                float outerBand = clamp(1.0 - abs(d - 0.25 * density) / max(0.75 * density, 1.0), 0.0, 1.0);
                if (coverage <= 0.0) {
                    if (outerBand <= 0.0) continue;
                    if (p.x < clip.x || p.y < clip.y || p.x >= clip.z || p.y >= clip.w) continue;
                    float2 on = gradRoundRect(local, halfBox, radius, power, 1.0);
                    float ca = outerContourAlpha(on, outerBand, contourStrength, contourFloor) * mat;
                    return half4(mix(original.rgb, half3(0.0), half(ca)), original.a);
                }

                float depth = max(-d, 0.0);
                float inradius = min(halfBox.x, halfBox.y);
                float sizeFactor = clamp((min(box.z - box.x, box.w - box.y) / max(density, 0.5) - 56.0) / 264.0, 0.0, 1.0);

                half3 col;
                float hlAmount = 0.0;
                float hlChroma = 0.0;
                float innerShade = 0.0;

                if (isClear > 0.5) {
                    // Glass.Clear = GlassStyle.Clear (Legacy Snell bevel)
                    float band = min(28.0 * density, inradius);
                    float e = clamp(depth / max(band, 0.001), 0.0, 1.0);
                    float2 n = gradRoundRect(local, halfBox, radius, power, 1.5);
                    float slope = bevelSlope(e, 2.0);
                    float bend = (snellShift(slope, 1.5) / CLEAR_MAX_SNELL)
                        * smoothstep(1.0, 0.75, e) * smoothstep(0.0, 1.5, depth);
                    float lens = 16.0 * density * mix(0.85, 1.25, sizeFactor) * lensing * mat;
                    float2 push = n * clamp(bend, 0.0, 1.0) * lens;
                    float2 samplePos = p + push;

                    // Crisp rim (1 - e)^2 mixed with 4 dp scatter interior (GlassStyle.Clear)
                    float crisp = (1.0 - e) * (1.0 - e);
                    float scatterR = 4.0 * 0.6 * density * blurScale * blurFactors[i] * (1.0 - crisp);
                    half3 refracted = scatter9(samplePos, scatterR);

                    // Chromatic dispersion (0.030) along refracted bevel
                    if (lensing > 0.01 && length(push) > 0.25) {
                        float2 split = push * 0.030;
                        refracted.r = mix(refracted.r, sampleFrame(samplePos + split).r, half(0.65));
                        refracted.b = mix(refracted.b, sampleFrame(samplePos - split).b, half(0.65));
                    }

                    // Mirrored edge band (mirror = 0.22)
                    float mirrorAmt = 0.22 * (1.0 - smoothstep(0.0, 0.25, e)) * lensing;
                    if (mirrorAmt > 0.005) {
                        half3 mir = sampleFrame(p - n * depth * 1.4).rgb;
                        refracted = mix(refracted, mir, half(mirrorAmt));
                    }

                    // GlassStyle.Clear tint: White at 0.04 * (0.9..1.25 by size) + reduceTransparency frost
                    float sizeTerm = mix(0.9, 1.25, sizeFactor);
                    float s = clamp(0.04 * sizeTerm + reduceTransparency * 0.35, 0.0, 0.95);
                    half3 tintRgb = (customTint.a > 0.5) ? half3(customTint.rgb) : half3(1.0);
                    col = mix(refracted, tintRgb, half(s));

                    // GlassStyle.Clear rim lighting: bevel 4 dp, specular 0.70, power 6, counterLight 0.35,
                    // edgeLight 1.0, Schlick Fresnel 0.14, highlightChroma 0.70, innerShadow 0.05
                    float bevel = 4.0 * density;
                    float bevelBand = smoothstep(bevel, 0.0, depth);
                    float facing = dot(n, lightDir());
                    float key = pow(max(facing, 0.0), 6.0) * bevelBand;
                    float counter = pow(max(-facing, 0.0), 9.6) * bevelBand * 0.35;
                    float edgeLine = smoothstep(2.0 * density, 0.0, depth) * 0.5
                        * (max(facing, 0.0) + 0.35 * max(-facing, 0.0));
                    float cosI = inversesqrt(1.0 + slope * slope);
                    float fresnel = (0.04 + 0.96 * pow(max(1.0 - cosI, 0.0), 5.0)) * 0.14 * bevelBand;
                    hlAmount = ((key + counter) * 0.70 + edgeLine * 0.70 + fresnel) * highlightScale;
                    hlChroma = 0.70;
                    innerShade = smoothstep(2.6 * density, 1.2 * density, depth)
                        * smoothstep(0.2 * density, 1.0 * density, depth) * 0.05;
                } else {
                    // Glass.Regular = GlassStyle.inApp(dark, tintAmount) (Measured iOS 27 material)
                    float band = max(0.6 * radius, 1.0);
                    float u = clamp(depth / band, 0.0, 1.0);
                    float2 n = gradRoundRect(local, halfBox, radius, power, 1.0);
                    float corner = cornerWeight(local, halfBox, radius);
                    float v = 1.0 - u;
                    float straight = u + 0.06 * v * v;
                    float src = mix(straight, restSourceLegacy(u), corner);
                    float shift = max(depth < band ? (src * band - depth) : 0.0, 0.0)
                        * smoothstep(0.0, 1.5, depth) * lensing * mat;
                    float2 samplePos = p - n * shift;

                    // Two-kernel measured backdrop: fine detail D + wide tone B
                    float tNorm = clamp(tintAmount / 100.0, 0.0, 1.0);
                    float fineShare = mix(0.664, 0.0, tNorm);
                    float wideR = 10.0 * density * blurScale * blurFactors[i];
                    half3 B = scatter9(samplePos, wideR);
                    half3 D = scatter9(samplePos, max(0.5 * density, 1.0));
                    float detailLift = mix(0.335, 0.0, tNorm) * mix(1.0, -1.0, isDark);
                    half3 backdrop = clamp(B + half(fineShare) * (D - B) + half(detailLift) * abs(D - B), half3(0.0), half3(1.0));

                    // Measured tone + bow + lift (GlassMaterial.kt)
                    float baseOpacity = (isDark > 0.5)
                        ? mix(0.401, 0.703, tNorm)
                        : mix(0.382, 0.682, tNorm);
                    float s = clamp(baseOpacity + reduceTransparency * 0.35, 0.0, 0.95);
                    half3 tintRgb = (customTint.a > 0.5)
                        ? half3(customTint.rgb)
                        : ((isDark > 0.5) ? half3(0.0) : half3(1.0));
                    col = mix(backdrop, tintRgb, half(s));
                    if (isDark > 0.5) {
                        float bow = mix(101.6 / 255.0, 49.8 / 255.0, tNorm);
                        col += half3(bow) * col * (half3(1.0) - col);
                        col += half3(31.72 / 255.0);
                    } else {
                        col += half3(5.5 / 255.0);
                    }
                    col = clamp(col, half3(0.0), half3(1.0));

                    // GlassStyle.inApp rim: bevel 1.33 dp, bevelPeak 0.25, specular 0.25, power 6,
                    // counterLight 1.0, edgeLight 0, glow 0.05
                    float bevel = 1.33 * density;
                    float peakAt = 0.25 * bevel;
                    float bevelBand = smoothstep(0.0, max(peakAt, 0.5), depth)
                        * smoothstep(bevel, max(peakAt, 0.5), depth);
                    float facing = dot(n, lightDir());
                    float key = pow(max(facing, 0.0), 6.0) * bevelBand;
                    float counter = pow(max(-facing, 0.0), 6.0) * bevelBand;
                    float lit = max(facing, 0.0) + max(-facing, 0.0);
                    float glow = 0.05 * exp(-max(depth - 0.67 * bevel, 0.0) / max(bevel, 1.0)) * lit;
                    hlAmount = ((key + counter) * 0.25 + glow) * highlightScale;
                    hlChroma = 0.0;
                }

                // Subtle pointer proximity illumination (Calm interaction)
                if (pointer.x > -1000.0) {
                    float pointerDist = length((p - pointer) / max(min(box.z - box.x, box.w - box.y), 48.0 * density));
                    hlAmount += exp(-pointerDist * pointerDist * 3.0) * 0.025 * highlightScale;
                }

                col = applyHighlight(col, hlAmount, hlChroma);
                col = max(col - half3(half(innerShade)), half3(0.0));

                // Fade only edges cut by a scrolling ancestor; preserve real rounded borders.
                float reveal = 1.0;
                if (clip.y > box.y + 0.5) reveal *= smoothstep(0.0, scrollFeather, p.y - clip.y);
                if (clip.w < box.w - 0.5) reveal *= smoothstep(0.0, scrollFeather, clip.w - p.y);
                if (p.x < clip.x || p.y < clip.y || p.x >= clip.z || p.y >= clip.w) reveal = 0.0;
                return half4(mix(original.rgb, col, half(reveal * coverage * mat)), original.a);
            }
            return original;
        }
    """
                .trimIndent()
        )

    private val rects = FloatArray(MAX_REGIONS * 4)
    private val clips = FloatArray(MAX_REGIONS * 4)
    private val radii = FloatArray(MAX_REGIONS)
    private val powers = FloatArray(MAX_REGIONS)
    private val blurFactors = FloatArray(MAX_REGIONS)
    private val materializes = FloatArray(MAX_REGIONS)

    fun configure(
        settings: GlassFrame,
        width: Int,
        height: Int,
        density: Float,
        staticScene: Boolean = false,
    ): RenderEffect {
        val stage = settings.viewport
        val sx = width / stage.width.coerceAtLeast(1f)
        val sy = height / stage.height.coerceAtLeast(1f)
        fun write(array: FloatArray, offset: Int, r: Rect) {
            array[offset] = (r.left - stage.left) * sx
            array[offset + 1] = (r.top - stage.top) * sy
            array[offset + 2] = (r.right - stage.left) * sx
            array[offset + 3] = (r.bottom - stage.top) * sy
        }
        val count = minOf(settings.regions.size, MAX_REGIONS)
        val scale = (sx + sy) * 0.5f
        for (i in 0 until count) {
            val region = settings.regions[i]
            val offset = i * 4
            write(rects, offset, region.box)
            write(clips, offset, region.clip)
            radii[i] = minOf(region.radius, region.box.width / 2f, region.box.height / 2f) * scale
            powers[i] = region.cornerPower
            blurFactors[i] = region.role.blurFactor
            materializes[i] = region.materialize.coerceIn(0f, 1f)
        }
        shader.setFloatUniform("rects", rects)
        shader.setFloatUniform("clips", clips)
        shader.setFloatUniform("radii", radii)
        shader.setFloatUniform("powers", powers)
        shader.setFloatUniform("blurFactors", blurFactors)
        shader.setFloatUniform("materializes", materializes)
        shader.setFloatUniform("size", width.toFloat(), height.toFloat())
        val pointer = settings.pointer
        shader.setFloatUniform(
            "pointer",
            pointer?.let { (it.x - stage.left) * sx } ?: -9999f,
            pointer?.let { (it.y - stage.top) * sy } ?: -9999f,
        )
        shader.setIntUniform("count", count)
        shader.setFloatUniform("density", density * scale)
        shader.setFloatUniform("isClear", if (settings.clear) 1f else 0f)
        shader.setFloatUniform("isDark", if (settings.dark) 1f else 0f)
        shader.setFloatUniform("lensing", if (settings.refraction > 0) 1f else 0f)
        shader.setFloatUniform("blurScale", (settings.blur.coerceIn(0, 32) / 18f).coerceAtLeast(0f))
        shader.setFloatUniform("highlightScale", (settings.highlight.coerceIn(0, 100) / 65f).coerceAtLeast(0f))
        shader.setFloatUniform("reduceTransparency", settings.reduceTransparency.coerceIn(0f, 1f))
        shader.setFloatUniform("tintAmount", settings.tintAmount.coerceIn(0f, 100f))
        val ct = settings.customTint
        if (ct != Color.Unspecified) {
            shader.setFloatUniform("customTint", ct.red, ct.green, ct.blue, 1f)
        } else {
            shader.setFloatUniform("customTint", 0f, 0f, 0f, 0f)
        }
        shader.setFloatUniform("scrollFeather", maxOf(1f, 12f * density * scale))
        return RenderEffect.createRuntimeShaderEffect(shader, "frame")
    }
}
