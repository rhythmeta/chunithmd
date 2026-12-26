package org.rhythmeta.chunithmd.ui.chart

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build

/**
 * AGSL port of the AIR HOLD belt material (models 306–323).
 *
 * The original D3D9 shader samples the authored mip chain with `uLodBias` (roof −1.5, line 0),
 * trilinear filtering, and a `GREATER 25/255` alpha test after the vertex colour is applied.
 * Canvas' BitmapShader exposes neither mip filtering nor a bias, so the belt strips evaluate the
 * equivalent sampling here: the three authored levels are sampled separately and mixed at the
 * bias-adjusted LOD. Vertex alpha is applied by drawVertices after the shader, so roof triangles
 * are clipped against the alpha reference before this shader runs.
 */
internal class AirHoldShader private constructor(
    private val runtime: RuntimeShader,
    val paint: Paint,
) {
    fun bind(
        u: FloatArray, persp: FloatArray, scale: FloatArray, style: FloatArray,
    ) {
        runtime.setFloatUniform("uU", u[0], u[1])
        runtime.setFloatUniform("uV", u[2], u[3])
        runtime.setFloatUniform("uPersp", persp[0], persp[1], persp[2], persp[3])
        runtime.setFloatUniform("uScale", scale[0], scale[1])
        runtime.setFloatUniform("uStyle", style[0], style[1], style[2], style[3])
    }

    companion object {
        fun create(levels: List<Bitmap>): AirHoldShader? {
            if (Build.VERSION.SDK_INT < 33 || levels.size != 3) return null
            return try {
                val runtime = RuntimeShader(SOURCE)
                levels.forEachIndexed { index, bitmap ->
                    val child = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    child.filterMode = BitmapShader.FILTER_MODE_LINEAR
                    runtime.setInputShader("mip$index", child)
                }
                val paint = Paint().apply {
                    shader = runtime
                    blendMode = BlendMode.SRC_OVER
                }
                AirHoldShader(runtime, paint)
            } catch (_: Throwable) {
                // Robolectric and pre-AGSL hosts fall back to the Canvas paths.
                null
            }
        }

        private const val SOURCE = """
uniform shader mip0;
uniform shader mip1;
uniform shader mip2;
uniform vec2 uU;
uniform vec2 uV;
uniform vec4 uPersp;
uniform vec2 uScale;
uniform vec4 uStyle;

vec4 main(vec2 coord) {
    float X = coord.x;
    float Z = coord.y;
    float a = uPersp.x;
    float b = uPersp.y;
    float d = uPersp.z;
    float n0 = uPersp.w;
    float w = b - a * Z;
    float n = n0 + d * Z;
    float K = uScale.y * (d * w + a * n) / (w * w);
    float u = uU.x + uU.y * X;
    float v = uV.x + uV.y * Z;
    float rhoX = abs(uU.y * w / uScale.x);
    float dX = -(a * X / w) / K;
    float duY = uU.y * dX;
    float dvY = uV.y / K;
    float rhoY = sqrt(duY * duY + dvY * dvY);
    float rho = max(max(rhoX, rhoY), 0.000001);
    float lod = clamp(log2(rho) + uStyle.y, 0.0, 2.0);
    float level = floor(lod);
    float blend = lod - level;
    vec4 c;
    if (level < 0.5) {
        vec4 c0 = mip0.eval(vec2(u, v));
        vec4 c1 = mip1.eval(vec2(u * 0.5, v * 0.5));
        c = mix(c0, c1, blend);
    } else if (level < 1.5) {
        vec4 c1 = mip1.eval(vec2(u * 0.5, v * 0.5));
        vec4 c2 = mip2.eval(vec2(u * 0.25, v * 0.25));
        c = mix(c1, c2, blend);
    } else {
        c = mip2.eval(vec2(u * 0.25, v * 0.25));
    }
    float alpha = c.a * uStyle.x;
    if (!(alpha > uStyle.z)) {
        return vec4(0.0);
    }
    return c * uStyle.x;
}
"""
    }

}
