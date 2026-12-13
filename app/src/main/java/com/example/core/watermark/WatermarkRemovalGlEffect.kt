package com.example.core.watermark

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import java.io.IOException

/**
 * Hardware OpenGL ES 2.0 Media3 [GlEffect] for zero-quality-loss video watermark removal.
 *
 * Guarantees:
 * 1. Exact 1:1 output resolution (never downscales 1080p/2K/4K frames).
 * 2. Bit-exact texture pass-through for every pixel outside the selected watermark box(es).
 * 3. Inside up to 6 watermark regions simultaneously:
 *    - 3-tap median collar sampling outside each boundary (rejects logo glow/halo).
 *    - Edge-adaptive Coons patch + 8-direction inverse-distance harmonic reconstruction.
 *    - High-frequency donor-patch micro-texture transfer (SMART_INPAINT) so camera grain
 *      and motion stay natural with zero flat blur box.
 *    - Reverse alpha-blend de-overlay (SEMI_TRANSPARENT) for translucent Gemini/Veo/Flow marks.
 *    - Smooth Hermite boundary feathering for invisible seams.
 */
@UnstableApi
class WatermarkRemovalGlEffect(
    private val regions: List<WatermarkRegion>,
    private val mode: WatermarkRemovalMode,
    private val featherStrength: Float = 0.012f,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return WatermarkRemovalShaderProgram(
            useHdr = useHdr,
            regions = regions.take(MAX_SHADER_BOXES),
            mode = mode,
            featherStrength = featherStrength.coerceIn(0.002f, 0.04f),
        )
    }

    companion object {
        const val MAX_SHADER_BOXES = 6
    }
}

@UnstableApi
private class WatermarkRemovalShaderProgram(
    useHdr: Boolean,
    private val regions: List<WatermarkRegion>,
    private val mode: WatermarkRemovalMode,
    private val featherStrength: Float,
) : BaseGlShaderProgram(useHdr, 1) {

    private val glProgram: GlProgram
    private var frameWidth: Int = 1920
    private var frameHeight: Int = 1080

    init {
        try {
            glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        } catch (e: IOException) {
            throw VideoFrameProcessingException(e)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }

        glProgram.setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
        )
        val identity = GlUtil.create4x4IdentityMatrix()
        glProgram.setFloatsUniform("uTransformationMatrix", identity)
        glProgram.setFloatsUniform("uTexTransformationMatrix", identity)
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        frameWidth = inputWidth.coerceAtLeast(1)
        frameHeight = inputHeight.coerceAtLeast(1)
        // Strict 1:1 native resolution preservation — zero downscaling
        return Size(frameWidth, frameHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setFloatsUniform(
                "uTexelSize",
                floatArrayOf(1f / frameWidth.toFloat(), 1f / frameHeight.toFloat()),
            )
            glProgram.setIntUniform("uBoxCount", regions.size)
            glProgram.setIntUniform(
                "uMode",
                when (mode) {
                    WatermarkRemovalMode.SMART_INPAINT -> 0
                    WatermarkRemovalMode.SEMI_TRANSPARENT -> 1
                    WatermarkRemovalMode.EDGE_SMOOTH -> 2
                },
            )
            glProgram.setFloatUniform("uFeather", featherStrength)

            // Convert UI normalized top-down Y (0 = top, 1 = bottom) to OpenGL bottom-up Y (0 = bottom, 1 = top)
            for (i in 0 until WatermarkRemovalGlEffect.MAX_SHADER_BOXES) {
                val rect = regions.getOrNull(i)?.clamped()
                val boxVec = if (rect != null) {
                    val glBottom = (1f - rect.bottom).coerceIn(0f, 1f)
                    val glTop = (1f - rect.top).coerceIn(0f, 1f)
                    floatArrayOf(rect.left, glBottom, rect.right, glTop)
                } else {
                    floatArrayOf(-1f, -1f, -1f, -1f)
                }
                glProgram.setFloatsUniform("uBox$i", boxVec)
            }

            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            uniform mat4 uTransformationMatrix;
            uniform mat4 uTexTransformationMatrix;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = uTransformationMatrix * aFramePosition;
                vec4 texCoord = uTexTransformationMatrix * vec4(aFramePosition.xy * 0.5 + 0.5, 0.0, 1.0);
                vTexCoord = texCoord.xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision highp float;
            varying vec2 vTexCoord;
            uniform sampler2D uTexSampler;
            uniform vec2 uTexelSize;
            uniform int uBoxCount;
            uniform int uMode;
            uniform float uFeather;
            uniform vec4 uBox0;
            uniform vec4 uBox1;
            uniform vec4 uBox2;
            uniform vec4 uBox3;
            uniform vec4 uBox4;
            uniform vec4 uBox5;

            vec3 median3(vec3 a, vec3 b, vec3 c) {
                return max(min(a, b), min(max(a, b), c));
            }

            vec3 sampleCleanEdge(vec2 uv, vec2 tangent) {
                vec2 s1 = clamp(uv, uTexelSize, vec2(1.0) - uTexelSize);
                vec2 s2 = clamp(uv + tangent * 2.5, uTexelSize, vec2(1.0) - uTexelSize);
                vec2 s3 = clamp(uv - tangent * 2.5, uTexelSize, vec2(1.0) - uTexelSize);
                return median3(
                    texture2D(uTexSampler, s1).rgb,
                    texture2D(uTexSampler, s2).rgb,
                    texture2D(uTexSampler, s3).rgb
                );
            }

            vec3 reconstructRegion(vec2 uv, vec4 box, vec3 origColor) {
                vec2 pad = max(uTexelSize * 3.0, vec2(0.0025));
                float x0 = box.x;
                float y0 = box.y;
                float x1 = box.z;
                float y1 = box.w;
                float w = max(x1 - x0, uTexelSize.x * 2.0);
                float h = max(y1 - y0, uTexelSize.y * 2.0);

                float u = clamp((uv.x - x0) / w, 0.0, 1.0);
                float v = clamp((uv.y - y0) / h, 0.0, 1.0);

                float sxL = max(x0 - pad.x, uTexelSize.x);
                float sxR = min(x1 + pad.x, 1.0 - uTexelSize.x);
                float syB = max(y0 - pad.y, uTexelSize.y);
                float syT = min(y1 + pad.y, 1.0 - uTexelSize.y);

                // Availability weights when watermark touches video frame edges
                float availL = smoothstep(0.0, pad.x * 2.0, x0);
                float availR = smoothstep(0.0, pad.x * 2.0, 1.0 - x1);
                float availB = smoothstep(0.0, pad.y * 2.0, y0);
                float availT = smoothstep(0.0, pad.y * 2.0, 1.0 - y1);

                // Median-filtered clean perimeter samples (rejects glow halos)
                vec3 cL = sampleCleanEdge(vec2(sxL, uv.y), vec2(0.0, uTexelSize.y));
                vec3 cR = sampleCleanEdge(vec2(sxR, uv.y), vec2(0.0, uTexelSize.y));
                vec3 cB = sampleCleanEdge(vec2(uv.x, syB), vec2(uTexelSize.x, 0.0));
                vec3 cT = sampleCleanEdge(vec2(uv.x, syT), vec2(uTexelSize.x, 0.0));

                vec3 cBL = texture2D(uTexSampler, vec2(sxL, syB)).rgb;
                vec3 cBR = texture2D(uTexSampler, vec2(sxR, syB)).rgb;
                vec3 cTL = texture2D(uTexSampler, vec2(sxL, syT)).rgb;
                vec3 cTR = texture2D(uTexSampler, vec2(sxR, syT)).rgb;

                // 1. Directional inverse-distance weighted harmonic interpolation
                float dL = max(u, 0.025);
                float dR = max(1.0 - u, 0.025);
                float dB = max(v, 0.025);
                float dT = max(1.0 - v, 0.025);

                // Edge coherence: favor axis with smoother continuity across watermark
                float diffH = length(cL - cR);
                float diffV = length(cB - cT);
                float cohH = 1.0 / (0.04 + diffH * 3.0);
                float cohV = 1.0 / (0.04 + diffV * 3.0);

                float wL = (availL * cohH) / (dL * dL);
                float wR = (availR * cohH) / (dR * dR);
                float wB = (availB * cohV) / (dB * dB);
                float wT = (availT * cohV) / (dT * dT);

                float dBL = length(vec2(dL, dB));
                float dBR = length(vec2(dR, dB));
                float dTL = length(vec2(dL, dT));
                float dTR = length(vec2(dR, dT));

                float wBL = (availL * availB * 0.45) / (dBL * dBL);
                float wBR = (availR * availB * 0.45) / (dBR * dBR);
                float wTL = (availL * availT * 0.45) / (dTL * dTL);
                float wTR = (availR * availT * 0.45) / (dTR * dTR);

                float wSum = wL + wR + wB + wT + wBL + wBR + wTL + wTR + 0.0001;
                vec3 harmonic = (
                    cL * wL + cR * wR + cB * wB + cT * wT +
                    cBL * wBL + cBR * wBR + cTL * wTL + cTR * wTR
                ) / wSum;

                // 2. Transfinite Coons Patch blend when all 4 edges are inside frame
                float innerValid = availL * availR * availB * availT;
                vec3 horiz = mix(cL, cR, u);
                vec3 vert = mix(cB, cT, v);
                vec3 bilin = mix(mix(cBL, cBR, u), mix(cTL, cTR, u), v);
                vec3 coons = clamp(horiz + vert - bilin, 0.0, 1.0);
                vec3 baseFill = mix(harmonic, mix(harmonic, coons, 0.42), innerValid);

                vec3 result = baseFill;

                // 3. Mode-specific refinement
                if (uMode == 0) {
                    // SMART_INPAINT: Transfer local high-frequency texture/grain from nearest clean ring
                    vec2 donorUv = uv;
                    if (availT > 0.5 && (y1 + h + pad.y) < 0.99) {
                        donorUv = vec2(uv.x, y1 + pad.y + (1.0 - v) * h);
                    } else if (availB > 0.5 && (y0 - h - pad.y) > 0.01) {
                        donorUv = vec2(uv.x, y0 - pad.y - v * h);
                    } else if (availL > 0.5 && (x0 - w - pad.x) > 0.01) {
                        donorUv = vec2(x0 - pad.x - u * w, uv.y);
                    } else if (availR > 0.5 && (x1 + w + pad.x) < 0.99) {
                        donorUv = vec2(x1 + pad.x + (1.0 - u) * w, uv.y);
                    }
                    donorUv = clamp(donorUv, uTexelSize * 2.0, vec2(1.0) - uTexelSize * 2.0);
                    vec3 dCenter = texture2D(uTexSampler, donorUv).rgb;
                    vec3 dMean = (
                        texture2D(uTexSampler, clamp(donorUv + vec2(uTexelSize.x * 2.0, 0.0), uTexelSize, vec2(1.0) - uTexelSize)).rgb +
                        texture2D(uTexSampler, clamp(donorUv - vec2(uTexelSize.x * 2.0, 0.0), uTexelSize, vec2(1.0) - uTexelSize)).rgb +
                        texture2D(uTexSampler, clamp(donorUv + vec2(0.0, uTexelSize.y * 2.0), uTexelSize, vec2(1.0) - uTexelSize)).rgb +
                        texture2D(uTexSampler, clamp(donorUv - vec2(0.0, uTexelSize.y * 2.0), uTexelSize, vec2(1.0) - uTexelSize)).rgb
                    ) * 0.25;
                    vec3 highFreq = clamp(dCenter - dMean, vec3(-0.14), vec3(0.14));
                    result = clamp(baseFill + highFreq * 0.85, 0.0, 1.0);
                } else if (uMode == 1) {
                    // SEMI_TRANSPARENT: Reverse alpha-blend recovery for translucent white AI logos
                    float lumOrig = dot(origColor, vec3(0.299, 0.587, 0.114));
                    float lumBase = dot(baseFill, vec3(0.299, 0.587, 0.114));
                    float excess = lumOrig - lumBase;
                    float alphaEst = clamp(excess / max(1.0 - lumBase, 0.18), 0.0, 0.92);
                    if (alphaEst > 0.05 && alphaEst < 0.68) {
                        vec3 recovered = clamp((origColor - vec3(alphaEst)) / max(1.0 - alphaEst, 0.25), 0.0, 1.0);
                        result = mix(recovered, baseFill, smoothstep(0.28, 0.68, alphaEst));
                    } else if (alphaEst <= 0.05) {
                        // Pixel wasn't brightened by the translucent mark — preserve true background
                        float colorDelta = length(origColor - baseFill);
                        result = mix(origColor, baseFill, smoothstep(0.06, 0.20, colorDelta));
                    } else {
                        result = baseFill;
                    }
                }

                // 4. Smooth Hermite border feathering for seamless transitions
                float fx = max(uFeather, uTexelSize.x * 2.5);
                float fy = max(uFeather, uTexelSize.y * 2.5);
                float edgeMaskX = smoothstep(0.0, fx, uv.x - x0) * smoothstep(0.0, fx, x1 - uv.x);
                float edgeMaskY = smoothstep(0.0, fy, uv.y - y0) * smoothstep(0.0, fy, y1 - uv.y);
                // When box touches outer frame border, keep mask = 1.0 at that frame border
                if (x0 <= uTexelSize.x * 2.0) edgeMaskX = smoothstep(0.0, fx, x1 - uv.x);
                if (x1 >= 1.0 - uTexelSize.x * 2.0) edgeMaskX = smoothstep(0.0, fx, uv.x - x0);
                if (y0 <= uTexelSize.y * 2.0) edgeMaskY = smoothstep(0.0, fy, y1 - uv.y);
                if (y1 >= 1.0 - uTexelSize.y * 2.0) edgeMaskY = smoothstep(0.0, fy, uv.y - y0);

                float blend = clamp(edgeMaskX * edgeMaskY, 0.0, 1.0);
                return mix(origColor, result, blend);
            }

            vec3 processBoxIfInside(vec2 uv, vec4 box, vec3 currentColor) {
                if (uv.x >= box.x && uv.x <= box.z && uv.y >= box.y && uv.y <= box.w) {
                    return reconstructRegion(uv, box, currentColor);
                }
                return currentColor;
            }

            void main() {
                vec4 sampled = texture2D(uTexSampler, vTexCoord);
                vec3 color = sampled.rgb;

                if (uBoxCount > 0) color = processBoxIfInside(vTexCoord, uBox0, color);
                if (uBoxCount > 1) color = processBoxIfInside(vTexCoord, uBox1, color);
                if (uBoxCount > 2) color = processBoxIfInside(vTexCoord, uBox2, color);
                if (uBoxCount > 3) color = processBoxIfInside(vTexCoord, uBox3, color);
                if (uBoxCount > 4) color = processBoxIfInside(vTexCoord, uBox4, color);
                if (uBoxCount > 5) color = processBoxIfInside(vTexCoord, uBox5, color);

                gl_FragColor = vec4(color, sampled.a);
            }
        """
    }
}
