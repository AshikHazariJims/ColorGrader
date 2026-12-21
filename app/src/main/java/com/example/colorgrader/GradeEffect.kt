@file:OptIn(UnstableApi::class)
package com.example.colorgrader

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
import kotlin.math.pow

/** One GPU effect used for BOTH live preview and final export, so they match. */
class GradeEffect(initial: Grade) : GlEffect {
    @Volatile var grade: Grade = initial
    @Volatile var bypass: Boolean = false

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        try { GradeProgram(this, useHdr) } catch (e: Exception) { throw VideoFrameProcessingException(e) }
}

private const val VERT = """
attribute vec4 aFramePosition;
uniform mat4 uTransformationMatrix;
uniform mat4 uTexTransformationMatrix;
varying vec2 vTexSamplingCoord;
void main() {
  gl_Position = uTransformationMatrix * aFramePosition;
  vec4 t = vec4(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5, 0.0, 1.0);
  vTexSamplingCoord = (uTexTransformationMatrix * t).xy;
}
"""

private const val FRAG = """
precision highp float;
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
uniform vec2 uTexel;
uniform float uBri, uCon, uGam, uFade, uSat, uVib, uTemp, uTint, uSharp, uVig, uGrain, uTime;
uniform vec3 uShadow, uHigh;
float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
void main() {
  vec2 uv = vTexSamplingCoord;
  vec3 c = texture2D(uTexSampler, uv).rgb;
  if (uSharp > 0.0) {
    vec3 bl = (texture2D(uTexSampler, uv + vec2(uTexel.x, 0.0)).rgb
             + texture2D(uTexSampler, uv - vec2(uTexel.x, 0.0)).rgb
             + texture2D(uTexSampler, uv + vec2(0.0, uTexel.y)).rgb
             + texture2D(uTexSampler, uv - vec2(0.0, uTexel.y)).rgb) * 0.25;
    c += uSharp * (c - bl);
  }
  c = pow(max(c, 0.0), vec3(1.0 / uGam));
  c = (c - 0.5) * uCon + 0.5 + uBri;
  float l = clamp(luma(c), 0.0, 1.0);
  float ws = (1.0 - l) * (1.0 - l);
  float wm = 4.0 * l * (1.0 - l);
  float wh = l * l;
  c += (uShadow * ws + vec3(uTemp, -uTint, -uTemp) * wm + uHigh * wh) * 0.5;
  c = uFade + c * (1.0 - uFade);
  l = luma(c);
  float mx = max(c.r, max(c.g, c.b));
  float mn = min(c.r, min(c.g, c.b));
  float cs = mx > 0.0 ? (mx - mn) / mx : 0.0;
  float s = uSat * (1.0 + uVib * (1.0 - cs));
  c = vec3(l) + (c - vec3(l)) * s;
  vec2 d = (uv - 0.5) * 2.0;
  c *= 1.0 - uVig * 0.35 * dot(d, d);
  float n = fract(sin(dot(uv * vec2(1234.5, 5678.9) + uTime, vec2(12.9898, 78.233))) * 43758.5453) - 0.5;
  c += n * uGrain;
  gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
"""

private class GradeProgram(private val fx: GradeEffect, useHdr: Boolean) : BaseGlShaderProgram(useHdr, 1) {
    private val prog = GlProgram(VERT, FRAG)
    private var w = 1
    private var h = 1

    init {
        prog.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        prog.setFloatsUniform("uTransformationMatrix", GlUtil.create4x4IdentityMatrix())
        prog.setFloatsUniform("uTexTransformationMatrix", GlUtil.create4x4IdentityMatrix())
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        w = inputWidth; h = inputHeight
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            val g = if (fx.bypass) Grade() else fx.grade
            prog.use()
            prog.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            prog.setFloatsUniform("uTexel", floatArrayOf(1f / w, 1f / h))
            prog.setFloatUniform("uBri", g.brightness / 250f)
            prog.setFloatUniform("uCon", 1f + g.contrast / 100f)
            prog.setFloatUniform("uGam", 2f.pow(g.gamma / 60f))
            prog.setFloatUniform("uFade", g.fade / 100f * 0.15f)
            prog.setFloatUniform("uSat", 1f + g.saturation / 100f)
            prog.setFloatUniform("uVib", g.vibrance / 100f)
            prog.setFloatUniform("uTemp", g.temp / 100f * 0.3f)
            prog.setFloatUniform("uTint", g.tint / 100f * 0.3f)
            prog.setFloatUniform("uSharp", g.sharpen / 100f * 1.5f)
            prog.setFloatUniform("uVig", g.vignette / 100f)
            prog.setFloatUniform("uGrain", g.grain / 100f * 0.08f)
            prog.setFloatUniform("uTime", (presentationTimeUs % 1_000_000L) / 1_000_000f)
            prog.setFloatsUniform("uShadow", tintOffset(g.shadowColor, g.shadowAmt))
            prog.setFloatsUniform("uHigh", tintOffset(g.highColor, g.highAmt))
            prog.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try { prog.delete() } catch (e: Exception) { throw VideoFrameProcessingException(e) }
    }
}
