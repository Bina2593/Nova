/*
 * Nova: drawing helpers for the restyled chat list cells.
 * Part of Nova, a fork of Telegram for Android, licensed under GNU GPL v. 2 or later.
 */

package org.telegram.ui.Nova;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import org.telegram.messenger.AndroidUtilities;

/** The glowing gradient unread pill and the soft pressed light of a chat row. */
public final class NovaCells {

    private static Paint counterPaint;
    private static LinearGradient counterShader;
    private static int counterShaderAccent;
    private static final Matrix matrix = new Matrix();
    private static final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF tmp = new RectF();

    private static Paint pressPaint;
    private static RadialGradient pressShader;
    private static int pressShaderColor;

    /** The paint of an unmuted unread counter: a violet-to-magenta gradient, positioned by {@link #prepareCounter}. */
    public static Paint counterPaint() {
        if (counterPaint == null) {
            counterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        }
        final int accent = NovaTheme.accent();
        if (counterShader == null || counterShaderAccent != accent) {
            counterShaderAccent = accent;
            // unit gradient, mapped to the pill with a matrix: no allocation while drawing
            counterShader = new LinearGradient(0, 0, 1, 0, new int[]{accent, NovaTheme.MAGENTA}, null, Shader.TileMode.CLAMP);
            counterPaint.setShader(counterShader);
        }
        counterPaint.setColor(0xFFFFFFFF);
        return counterPaint;
    }

    public static boolean isCounterPaint(Paint p) {
        return p != null && p == counterPaint;
    }

    /** Maps the gradient to the pill and lays a soft glow under it. */
    public static void prepareCounter(Canvas canvas, RectF rect, Paint paint) {
        if (!isCounterPaint(paint) || counterShader == null) {
            return;
        }
        matrix.reset();
        matrix.setScale(Math.max(1f, rect.width()), 1f);
        matrix.postTranslate(rect.left, 0);
        counterShader.setLocalMatrix(matrix);

        final int alpha = paint.getAlpha();
        if (alpha <= 0) {
            return;
        }
        final int accent = counterShaderAccent;
        final float step = AndroidUtilities.dp(2.2f);
        final float r = rect.height() / 2f;
        for (int i = 3; i >= 1; i--) {
            tmp.set(rect);
            tmp.inset(-step * i, -step * i);
            tmp.offset(0, AndroidUtilities.dp(1.5f));
            glowPaint.setColor(accent);
            glowPaint.setAlpha((int) ((i == 3 ? 14 : i == 2 ? 22 : 34) * (alpha / 255f) * (NovaTheme.isDark() ? 1.6f : 1f)));
            canvas.drawRoundRect(tmp, r + step * i, r + step * i, glowPaint);
        }
    }

    /** A soft light that blooms from the finger inside a rounded card while a row is pressed. */
    public static void drawPressLight(Canvas canvas, float width, float height, float touchX, float touchY, float progress) {
        if (progress <= 0.01f) {
            return;
        }
        if (pressPaint == null) {
            pressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        }
        final int color = NovaTheme.accent();
        final float radius = AndroidUtilities.dp(220);
        if (pressShader == null || pressShaderColor != color) {
            pressShaderColor = color;
            pressShader = new RadialGradient(0, 0, radius,
                new int[]{NovaTheme.withAlpha(color, 0.22f), NovaTheme.withAlpha(color, 0.08f), NovaTheme.withAlpha(color, 0.03f)},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
            pressPaint.setShader(pressShader);
        }
        matrix.reset();
        matrix.setTranslate(touchX, touchY);
        pressShader.setLocalMatrix(matrix);
        pressPaint.setAlpha((int) (255 * Math.min(1f, progress)));
        final float inset = AndroidUtilities.dp(8);
        tmp.set(inset, AndroidUtilities.dp(2), width - inset, height - AndroidUtilities.dp(2));
        final float cr = AndroidUtilities.dp(22);
        canvas.drawRoundRect(tmp, cr, cr, pressPaint);
    }

    private NovaCells() {
    }
}
