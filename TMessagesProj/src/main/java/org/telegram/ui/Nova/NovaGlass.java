/*
 * Nova: shared "liquid glass" drawing helpers.
 * Part of Nova, a fork of Telegram for Android, licensed under GNU GPL v. 2 or later.
 */

package org.telegram.ui.Nova;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import org.telegram.messenger.AndroidUtilities;

/**
 * The Nova glass material, drawn on a Canvas so it works on every Android version:
 * a soft shadow, a light tint, an iridescent rim (blue / violet lower edge, faint warm upper edge),
 * a top-left rim highlight and a small specular spot.
 */
public final class NovaGlass {

    public static final int WARM = 0xFFFFD9B4;
    public static final int BLUE = 0xFF6F8CFF;
    public static final int VIOLET = 0xFFA57BFF;

    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specularPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmp = new RectF();

    private float lastTop = Float.NaN, lastBottom = Float.NaN, lastLeft = Float.NaN, lastRight = Float.NaN;

    public NovaGlass() {
        shadowPaint.setStyle(Paint.Style.FILL);
        tintPaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        highlightPaint.setStyle(Paint.Style.STROKE);
        highlightPaint.setStrokeCap(Paint.Cap.ROUND);
        specularPaint.setStyle(Paint.Style.FILL);
    }

    private static int alpha(int color, float a) {
        int al = Math.max(0, Math.min(255, (int) (Color.alpha(color) * a)));
        return (color & 0x00FFFFFF) | (al << 24);
    }

    /** Soft drop shadow under a rounded rect. */
    public void drawShadow(Canvas canvas, RectF r, float radius, float alpha) {
        if (alpha <= 0) {
            return;
        }
        final float step = AndroidUtilities.dp(2);
        for (int i = 4; i >= 1; i--) {
            tmp.set(r.left - step * i * 0.6f, r.top - step * i * 0.3f + AndroidUtilities.dp(3), r.right + step * i * 0.6f, r.bottom + step * i * 0.8f + AndroidUtilities.dp(3));
            shadowPaint.setColor(Color.argb((int) (14 * alpha), 20, 24, 60));
            canvas.drawRoundRect(tmp, radius + step * i, radius + step * i, shadowPaint);
        }
    }

    /** A light (or dark) glass tint filling the rect. */
    public void drawTint(Canvas canvas, RectF r, float radius, boolean dark, float opacity) {
        tintPaint.setShader(null);
        tintPaint.setColor(dark ? alpha(0xFF1C1D24, opacity) : alpha(0xFFFFFFFF, opacity));
        canvas.drawRoundRect(r, radius, radius, tintPaint);
    }

    private void updateShaders(RectF r, boolean dark) {
        if (r.top == lastTop && r.bottom == lastBottom && r.left == lastLeft && r.right == lastRight) {
            return;
        }
        lastTop = r.top;
        lastBottom = r.bottom;
        lastLeft = r.left;
        lastRight = r.right;
        final float h = Math.max(1, r.height());
        // vertical: faint warm top, clear middle, blue -> violet lower edge
        rimPaint.setShader(new LinearGradient(r.left, r.top, r.left, r.bottom,
            new int[]{alpha(WARM, 0.75f), 0x33FFFFFF, 0x22FFFFFF, alpha(BLUE, 0.70f), alpha(VIOLET, 0.90f)},
            new float[]{0f, 0.28f, Math.max(0.3f, 1f - AndroidUtilities.dp(34) / h), Math.max(0.45f, 1f - AndroidUtilities.dp(12) / h), 1f},
            Shader.TileMode.CLAMP));
        // top-left rim highlight
        highlightPaint.setShader(new LinearGradient(r.left, r.top, r.left + Math.min(r.width(), AndroidUtilities.dp(160)), r.top + Math.min(h, AndroidUtilities.dp(80)),
            new int[]{0xEEFFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
    }

    /** The rim: iridescent stroke, top-left highlight and a specular spot. */
    public void drawRim(Canvas canvas, RectF r, float radius, boolean dark, float alpha) {
        if (alpha <= 0) {
            return;
        }
        updateShaders(r, dark);
        final int a = (int) (255 * Math.max(0, Math.min(1, alpha)));

        rimPaint.setStrokeWidth(AndroidUtilities.dpf2(1.4f));
        rimPaint.setAlpha(a);
        tmp.set(r);
        tmp.inset(AndroidUtilities.dpf2(0.7f), AndroidUtilities.dpf2(0.7f));
        canvas.drawRoundRect(tmp, radius, radius, rimPaint);

        highlightPaint.setStrokeWidth(AndroidUtilities.dpf2(1.6f));
        highlightPaint.setAlpha(dark ? a / 2 : a);
        tmp.set(r);
        tmp.inset(AndroidUtilities.dpf2(1.6f), AndroidUtilities.dpf2(1.6f));
        canvas.drawRoundRect(tmp, radius, radius, highlightPaint);

        // small specular spot near the top-left
        final float sx = r.left + Math.min(radius * 0.9f, r.width() * 0.2f) + AndroidUtilities.dp(6);
        final float sy = r.top + AndroidUtilities.dp(7);
        final float rad = AndroidUtilities.dp(9);
        specularPaint.setShader(new RadialGradient(sx, sy, rad, new int[]{Color.argb((int) ((dark ? 90 : 200) * alpha), 255, 255, 255), 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
        canvas.save();
        canvas.scale(1.8f, 0.7f, sx, sy);
        canvas.drawCircle(sx, sy, rad, specularPaint);
        canvas.restore();
    }
}
