/*
 * Nova: the glowing rim of the message input pill.
 * Part of Nova, a fork of Telegram for Android, licensed under GNU GPL v. 2 or later.
 */

package org.telegram.ui.Nova;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.view.View;

import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import org.telegram.messenger.AndroidUtilities;

/**
 * A soft violet / magenta halo under the input's glass and a gradient rim over it. Both are faint at rest and
 * bloom on a spring when the field takes focus; while focused the rim's colors slowly travel around it.
 */
public class NovaInputGlow {

    private final View parent;
    private final FloatValueHolder focus = new FloatValueHolder(0f);
    private final SpringAnimation spring;
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Matrix matrix = new Matrix();
    private SweepGradient rim;
    private float angle;
    private boolean focused;
    private long focusTime;

    public NovaInputGlow(View parent) {
        this.parent = parent;
        spring = new SpringAnimation(focus);
        spring.setSpring(new SpringForce(0f).setStiffness(260f).setDampingRatio(0.62f));
        spring.setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE);
        spring.addUpdateListener((a, v, vel) -> parent.invalidate());
        rimPaint.setStyle(Paint.Style.STROKE);
    }

    public void setFocused(boolean focused) {
        if (this.focused != focused) {
            this.focused = focused;
            focusTime = android.os.SystemClock.elapsedRealtime();
            spring.animateToFinalPosition(focused ? 1f : 0f);
            parent.invalidate();
        }
    }

    private float radius(Rect b) {
        return Math.min(b.height() / 2f, AndroidUtilities.dp(24));
    }

    /** Under the glass. */
    public void drawHalo(Canvas canvas, Rect b, float alpha) {
        if (b.isEmpty() || alpha <= 0) {
            return;
        }
        final float f = Math.max(0f, focus.getValue());
        final boolean dark = NovaTheme.isDark();
        final float r = radius(b);
        final float strength = (0.35f + 0.65f * f) * alpha * (dark ? 1.3f : 1f);
        final int[] colors = {NovaTheme.accent(), NovaTheme.MAGENTA, 0xFF5CC8FF};
        for (int i = 4; i >= 1; i--) {
            final float g = AndroidUtilities.dp(3.2f) * i * (0.7f + 0.5f * f);
            rect.set(b.left - g, b.top - g * 0.6f, b.right + g, b.bottom + g * 1.1f);
            haloPaint.setColor(colors[i % colors.length]);
            haloPaint.setAlpha((int) Math.min(255, (i == 4 ? 10 : i == 3 ? 16 : i == 2 ? 22 : 30) * strength));
            canvas.drawRoundRect(rect, r + g, r + g, haloPaint);
        }
    }

    /** Over the glass, under the content. */
    public void drawRim(Canvas canvas, Rect b, float alpha) {
        if (b.isEmpty() || alpha <= 0) {
            return;
        }
        final float f = Math.max(0f, focus.getValue());
        if (rim == null) {
            rim = new SweepGradient(0, 0,
                new int[]{NovaTheme.ACCENT_LIGHT, NovaTheme.MAGENTA, 0xFF5CC8FF, 0xFFFFA77A, NovaTheme.ACCENT_LIGHT}, null);
        }
        matrix.reset();
        matrix.setRotate(angle);
        matrix.postTranslate(b.exactCenterX(), b.exactCenterY());
        rim.setLocalMatrix(matrix);
        rimPaint.setShader(rim);
        rimPaint.setStrokeWidth(AndroidUtilities.dpf2(1.2f + 0.8f * f));
        rimPaint.setAlpha((int) (255 * alpha * (0.45f + 0.55f * f)));
        final float r = radius(b);
        rect.set(b);
        rect.inset(AndroidUtilities.dpf2(0.8f), AndroidUtilities.dpf2(0.8f));
        canvas.drawRoundRect(rect, r, r, rimPaint);
        if (spring.isRunning() || focused && android.os.SystemClock.elapsedRealtime() - focusTime < 2600) {
            angle = (angle + 0.9f) % 360f;
            parent.postInvalidateOnAnimation();
        }
    }
}
