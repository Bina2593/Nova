/*
 * Nova: the living background — slow glowing orbs behind a white veil.
 * Part of Nova, a fork of Telegram for Android, licensed under GNU GPL v. 2 or later.
 */

package org.telegram.ui.Nova;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LiteMode;

/**
 * Large soft color orbs that drift, breathe and slowly morph through magenta, violet, peach and sky blue,
 * under a white (by night: ink) veil so they only bleed softly through a clean base.
 *
 * Cheap to draw: the four palette shaders are made once; a color change is a cross-fade of two of them by
 * paint alpha, the motion is a local matrix. Nothing is allocated per frame. It animates at the display's
 * rate only while it is shown (attached, visible, window visible) and stops otherwise.
 *
 * {@link #MODE_LIST}: a mesh of orbs across the whole chat list.
 * {@link #MODE_CHAT}: one bright orb behind the header island, faint ones further down.
 */
public class NovaBackdropView extends View {

    public static final int MODE_LIST = 0;
    public static final int MODE_CHAT = 1;

    /** magenta, violet, peach, sky blue */
    private static final int[] PALETTE = {0xFFE04FD0, 0xFF8B5CF6, 0xFFFFA77A, 0xFF5CC8FF};

    private final int mode;
    private final boolean drawBase;
    private final Paint basePaint = new Paint();
    private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RadialGradient[] shaders = new RadialGradient[PALETTE.length];
    private final Matrix matrix = new Matrix();
    private float scrollOffset;
    private final long start = SystemClock.elapsedRealtime() - (long) (Math.random() * 20000);
    private boolean attached;
    private boolean windowVisible = true;
    private boolean paused;

    /**
     * @param drawBase whether the view paints its own base color first (the chat list); in a chat the
     *                 wallpaper under it is the base.
     */
    public NovaBackdropView(Context context, int mode, boolean drawBase) {
        super(context);
        this.mode = mode;
        this.drawBase = drawBase;
        setWillNotDraw(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        for (int i = 0; i < PALETTE.length; i++) {
            // unit gradients: the orb's center and radius come from the matrix
            shaders[i] = new RadialGradient(0, 0, 1f,
                new int[]{PALETTE[i], NovaTheme.withAlpha(PALETTE[i], 0.55f), PALETTE[i] & 0x00FFFFFF},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        }
    }

    public NovaBackdropView(Context context) {
        this(context, MODE_LIST, true);
    }

    /** The list scrolled: the orbs drift a little the other way. */
    public void setScrollOffset(float offset) {
        if (scrollOffset != offset) {
            scrollOffset = offset;
            invalidate();
        }
    }

    /** The screen went under another one (or came back). */
    public void setPaused(boolean paused) {
        if (this.paused != paused) {
            this.paused = paused;
            if (!paused) {
                invalidate();
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        attached = false;
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        windowVisible = visibility == VISIBLE;
        if (windowVisible) {
            invalidate();
        }
    }

    private boolean animating() {
        return attached && windowVisible && !paused && isShown() && getAlpha() > 0
            && LiteMode.isEnabled(LiteMode.FLAG_CHAT_BACKGROUND);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        drawInto(canvas, getWidth(), getHeight());
        if (animating()) {
            postInvalidateOnAnimation();
        }
    }

    /** Draws the backdrop into any canvas (also used when the glass above captures what is under it). */
    public void drawInto(Canvas canvas, int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        final boolean dark = NovaTheme.isDark();
        final int base = dark ? NovaTheme.BG_DARK : NovaTheme.BG_LIGHT;
        if (drawBase) {
            basePaint.setColor(base);
            canvas.drawRect(0, 0, w, h, basePaint);
        }
        final float t = (SystemClock.elapsedRealtime() - start) / 1000f;
        final float m = Math.max(w, h);
        if (mode == MODE_CHAT) {
            final float headerY = AndroidUtilities.statusBarHeight + AndroidUtilities.dp(40);
            orb(canvas, t, 0.00f, w * (0.5f + 0.05f * sin(t * 0.23f)), headerY + AndroidUtilities.dp(34) + AndroidUtilities.dp(10) * sin(t * 0.31f), w * 0.62f, 0.9f);
            orb(canvas, t, 0.37f, w * (0.78f + 0.06f * cos(t * 0.17f)), h * 0.55f + AndroidUtilities.dp(30) * sin(t * 0.13f), m * 0.42f, 0.35f);
            orb(canvas, t, 0.71f, w * (0.18f + 0.07f * sin(t * 0.11f + 2f)), h * 0.88f, m * 0.40f, 0.35f);
        } else {
            final float par = -scrollOffset * 0.06f;
            orb(canvas, t, 0.00f, w * (0.22f + 0.07f * sin(t * 0.19f)), h * 0.14f + par + AndroidUtilities.dp(22) * cos(t * 0.15f), m * 0.50f, 1f);
            orb(canvas, t, 0.27f, w * (0.88f + 0.05f * cos(t * 0.17f)), h * 0.34f + par * 1.5f + AndroidUtilities.dp(26) * sin(t * 0.12f), m * 0.46f, 1f);
            orb(canvas, t, 0.55f, w * (0.30f + 0.09f * sin(t * 0.10f + 1f)), h * 0.66f + par * 2f, m * 0.44f, 0.9f);
            orb(canvas, t, 0.80f, w * (0.80f + 0.06f * sin(t * 0.14f + 3f)), h * 0.95f + par * 2.5f, m * 0.40f, 0.8f);
        }
        if (drawBase) {
            // the veil: the base stays dominant, the orbs only bleed through it
            basePaint.setColor(NovaTheme.withAlpha(base, dark ? 0.52f : 0.66f));
            canvas.drawRect(0, 0, w, h, basePaint);
        }
    }

    /** One orb: it breathes (radius and strength pulse) and cross-fades to the next palette color. */
    private void orb(Canvas canvas, float t, float phase, float cx, float cy, float r, float strength) {
        final float breath = 1f + 0.09f * sin(t * 0.9f + phase * 6.283f);
        final float radius = r * breath;
        final float cycle = (t / 7f + phase * PALETTE.length) % PALETTE.length;
        final int a = (int) cycle;
        final int b = (a + 1) % PALETTE.length;
        final float f = smooth(cycle - a);
        final float pulse = strength * (0.82f + 0.18f * sin(t * 0.7f + phase * 9f)) * (drawBase ? 1f : (NovaTheme.isDark() ? 0.55f : 0.42f));
        matrix.reset();
        matrix.setScale(radius, radius);
        matrix.postTranslate(cx, cy);
        draw(canvas, a, cx, cy, radius, pulse * (1f - f));
        draw(canvas, b, cx, cy, radius, pulse * f);
    }

    private void draw(Canvas canvas, int i, float cx, float cy, float radius, float alpha) {
        if (alpha <= 0.004f) {
            return;
        }
        shaders[i].setLocalMatrix(matrix);
        orbPaint.setShader(shaders[i]);
        orbPaint.setAlpha((int) (255 * Math.min(1f, alpha)));
        canvas.drawCircle(cx, cy, radius, orbPaint);
    }

    private static float smooth(float x) {
        return x * x * (3f - 2f * x);
    }

    private static float sin(float x) {
        return (float) Math.sin(x);
    }

    private static float cos(float x) {
        return (float) Math.cos(x);
    }
}
