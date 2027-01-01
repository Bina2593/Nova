/*
 * Nova: a liquid-glass lens that magnifies and refracts what is under the finger.
 * Part of Nova, a fork of Telegram for Android, licensed under GNU GPL v. 2 or later.
 */

package org.telegram.ui.Nova;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;

import androidx.annotation.RequiresApi;

/**
 * On Android 13+ an AGSL shader samples a layer (a bitmap) through a round lens: the middle is magnified,
 * the edge bends the image outwards and splits it into red / blue fringes (chromatic aberration).
 * Below 13 the layer is drawn plainly. The paint is reused; moving the lens only sets uniforms.
 */
public final class NovaLens {

    private static final String AGSL =
        "uniform shader layer;\n" +
        "uniform float2 center;\n" +
        "uniform float radius;\n" +
        "uniform float strength;\n" +
        "half4 main(float2 p) {\n" +
        "  float2 d = p - center;\n" +
        "  float dist = length(d);\n" +
        "  if (strength <= 0.001 || dist >= radius) { return layer.eval(p); }\n" +
        "  float x = dist / radius;\n" +
        "  float mag = mix(1.0, 0.58, strength * (1.0 - x * x));\n" +
        "  float edge = smoothstep(0.62, 1.0, x);\n" +
        "  float bend = 1.0 + edge * edge * 0.35 * strength;\n" +
        "  float2 q = center + d * mag * bend;\n" +
        "  float2 dir = dist > 0.001 ? d / dist : float2(0.0, 0.0);\n" +
        "  float ca = strength * edge * 4.0;\n" +
        "  half4 cr = layer.eval(q + dir * ca);\n" +
        "  half4 cg = layer.eval(q);\n" +
        "  half4 cb = layer.eval(q - dir * ca);\n" +
        "  return half4(cr.r, cg.g, cb.b, max(cg.a, max(cr.a, cb.a)));\n" +
        "}\n";

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private Bitmap bitmap;
    private Object runtimeShader; // RuntimeShader on 33+
    private boolean failed;

    public Paint getPaint() {
        return paint;
    }

    /** The layer seen through the lens; call again when its pixels or size change. */
    public void setLayer(Bitmap layer) {
        bitmap = layer;
        final BitmapShader bs = new BitmapShader(layer, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        if (Build.VERSION.SDK_INT >= 33 && !failed) {
            try {
                setRuntime(bs);
                return;
            } catch (Throwable e) {
                failed = true;
            }
        }
        paint.setShader(bs);
    }

    @RequiresApi(33)
    private void setRuntime(BitmapShader bs) {
        RuntimeShader rs = (RuntimeShader) runtimeShader;
        if (rs == null) {
            rs = new RuntimeShader(AGSL);
            runtimeShader = rs;
        }
        rs.setInputShader("layer", bs);
        rs.setFloatUniform("strength", 0f);
        rs.setFloatUniform("radius", 1f);
        rs.setFloatUniform("center", -1000f, -1000f);
        paint.setShader(rs);
    }

    /** The lens, in the layer's pixels. strength 0 hides it. */
    public void setLens(float cx, float cy, float radius, float strength) {
        if (runtimeShader == null || Build.VERSION.SDK_INT < 33) {
            return;
        }
        setLens33(cx, cy, radius, strength);
    }

    @RequiresApi(33)
    private void setLens33(float cx, float cy, float radius, float strength) {
        final RuntimeShader rs = (RuntimeShader) runtimeShader;
        rs.setFloatUniform("center", cx, cy);
        rs.setFloatUniform("radius", Math.max(1f, radius));
        rs.setFloatUniform("strength", Math.max(0f, Math.min(1f, strength)));
        // re-apply so the paint picks up the new uniforms
        paint.setShader(rs);
    }

    public boolean isRefracting() {
        return runtimeShader != null;
    }

    public boolean hasLayer() {
        return bitmap != null;
    }
}
