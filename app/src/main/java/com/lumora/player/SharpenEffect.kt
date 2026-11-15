package com.lumora.player

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.util.Size
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.SingleFrameGlShaderProgram

/**
 * Unsharp-mask sharpening done on the GPU. Only attached when the user enables the option.
 * strength: 0 = no change, around 0.5 to 1.0 = visible sharpening.
 */
class SharpenEffect(private val strength: Float = 0.6f) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        SharpenProgram(strength, useHdr)
}

private class SharpenProgram(
    private val strength: Float,
    useHdr: Boolean
) : SingleFrameGlShaderProgram(useHdr) {

    private val glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
    private var texW = 1f
    private var texH = 1f

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        texW = inputWidth.coerceAtLeast(1).toFloat()
        texH = inputHeight.coerceAtLeast(1).toFloat()
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        glProgram.use()
        glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
        glProgram.setFloatUniform("uStrength", strength)
        glProgram.setFloatUniform("uTexelW", 1f / texW)
        glProgram.setFloatUniform("uTexelH", 1f / texH)
        glProgram.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), 2)
        glProgram.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GlUtil.checkGlError()
    }

    override fun release() {
        super.release()
        glProgram.delete()
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            varying vec2 vTexSamplePosition;
            void main() {
                gl_Position = aFramePosition;
                vTexSamplePosition = aFramePosition.xy * 0.5 + 0.5;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform float uStrength;
            uniform float uTexelW;
            uniform float uTexelH;
            varying vec2 vTexSamplePosition;
            void main() {
                vec2 p = vTexSamplePosition;
                vec4 c = texture2D(uTexSampler, p);
                vec4 n1 = texture2D(uTexSampler, p + vec2(uTexelW, 0.0));
                vec4 n2 = texture2D(uTexSampler, p - vec2(uTexelW, 0.0));
                vec4 n3 = texture2D(uTexSampler, p + vec2(0.0, uTexelH));
                vec4 n4 = texture2D(uTexSampler, p - vec2(0.0, uTexelH));
                vec3 blur = (n1.rgb + n2.rgb + n3.rgb + n4.rgb) * 0.25;
                vec3 sharp = c.rgb + (c.rgb - blur) * uStrength;
                gl_FragColor = vec4(clamp(sharp, 0.0, 1.0), c.a);
            }
        """
    }
}
