/*
 * Nova: start screen with the liquid-glass lens dome.
 * Part of Nova, a fork of Telegram for Android, licensed under GNU GPL v. 2 or later.
 */

package org.telegram.ui.Nova;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.RequiresApi;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.ui.Components.CubicBezierInterpolator;

/**
 * The first thing Nova shows on a cold launch: a white page with "Nova", "Messages, in motion." and a
 * large glass dome half hidden at the bottom. The dome is a lens over the page: it magnifies what is behind it
 * (about 1.2x) and bends it near the rim. Swipe it up (or flick, or tap) to enter.
 *
 * Android 13+: the lens is an AGSL RuntimeShader (magnification, rim bending, slight chromatic split).
 * Older versions: the page is drawn scaled inside the dome's clip, with the same rim and highlights.
 */
public class NovaStartView extends View {

    private static boolean shownInProcess;

    /** Shows the start screen over the activity on the first cold launcher start after install. */
    public static void maybeShow(Activity activity, Intent intent) {
        if (shownInProcess || activity == null) {
            return;
        }
        if (intent != null) {
            final String action = intent.getAction();
            if (action != null && !Intent.ACTION_MAIN.equals(action)) {
                return; // a share, a link, a notification: go straight there
            }
            if (intent.getData() != null) {
                return;
            }
        }
        shownInProcess = true;
        // Only on the very first launch after install: later cold starts go straight to the chats.
        final android.content.SharedPreferences prefs = activity.getSharedPreferences("nova_ui", Activity.MODE_PRIVATE);
        if (prefs.getBoolean("start_seen", false)) {
            return;
        }
        prefs.edit().putBoolean("start_seen", true).apply();
        try {
            final ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
            final NovaStartView view = new NovaStartView(activity);
            decor.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            view.bringToFront();
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private static final String LENS_SHADER =
        "uniform shader scene;\n" +
        "uniform float2 center;\n" +
        "uniform float2 radii;\n" +
        "uniform float zoom;\n" +
        "half4 main(float2 p) {\n" +
        "  float2 q = p - center;\n" +
        "  float2 d = q / radii;\n" +
        "  float r = clamp(length(d), 0.0, 1.0);\n" +
        "  float e = r * r * r * r;\n" +
        "  float s = (1.0 / zoom) * (1.0 - 0.25 * e);\n" +
        "  float ca = 0.02 * e;\n" +
        "  half4 cr = scene.eval(center + q * (s * (1.0 + ca)));\n" +
        "  half4 cg = scene.eval(center + q * s);\n" +
        "  half4 cb = scene.eval(center + q * (s * (1.0 - ca)));\n" +
        "  return half4(cr.r, cg.g, cb.b, 1.0);\n" +
        "}\n";

    private static final float ZOOM = 1.2f;

    private Bitmap scene;
    private BitmapShader sceneShader;
    private Object lensShader; // RuntimeShader on 33+
    private final Paint lensPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint milkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint();
    private final Path clipPath = new Path();
    private final RectF oval = new RectF();

    // geometry
    private float baseRadius, baseCx, baseCy;
    // state
    private float pull;          // rubber-banded upward offset, px
    private float stretch;       // 0..1 stretch while dragging / springing
    private float commit;        // 0..1 commit animation
    private float fadeOut;       // 0..1 overall fade
    private boolean committing;

    private float downX, downY;
    private long downTime;
    private boolean dragging;
    private VelocityTracker velocityTracker;
    private ValueAnimator springAnimator;
    private final int touchSlop;

    public NovaStartView(Context context) {
        super(context);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(true);
        setFocusable(true);
        shadowPaint.setStyle(Paint.Style.FILL);
        milkPaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        highlightPaint.setStyle(Paint.Style.STROKE);
        highlightPaint.setStrokeCap(Paint.Cap.ROUND);
        specPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(0xFFFFFFFF);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) {
            return;
        }
        baseRadius = Math.min(w * 0.46f, h * 0.30f);
        baseCx = w / 2f;
        baseCy = h + baseRadius * 0.02f; // about half of the dome is hidden below the screen
        buildScene(w, h);
    }

    private void buildScene(int w, int h) {
        try {
            if (scene != null) {
                scene.recycle();
            }
            scene = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        } catch (Throwable e) {
            FileLog.e(e);
            scene = null;
            return;
        }
        final Canvas c = new Canvas(scene);
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xFFFFFFFF, 0xFFFBFBFE, 0xFFF4F5FC}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // soft colour behind the dome, so the lens has something to bend
        final float blobY = h - baseRadius * 0.55f;
        p.setShader(new RadialGradient(w * 0.30f, blobY, baseRadius * 0.9f, new int[]{0x2A7F95FF, 0x007F95FF}, null, Shader.TileMode.CLAMP));
        c.drawCircle(w * 0.30f, blobY, baseRadius * 0.9f, p);
        p.setShader(new RadialGradient(w * 0.72f, blobY + baseRadius * 0.15f, baseRadius * 0.8f, new int[]{0x26B18CFF, 0x00B18CFF}, null, Shader.TileMode.CLAMP));
        c.drawCircle(w * 0.72f, blobY + baseRadius * 0.15f, baseRadius * 0.8f, p);
        p.setShader(null);

        // faint message-like lines at the bottom
        p.setColor(0x0F1B2040);
        final float lineH = AndroidUtilities.dp(10);
        final float gap = AndroidUtilities.dp(14);
        float y = h - baseRadius * 1.05f;
        int i = 0;
        while (y < h) {
            final float lw = w * (0.30f + 0.35f * (((i * 37) % 10) / 10f));
            final float x = (i % 2 == 0) ? AndroidUtilities.dp(22) : w - AndroidUtilities.dp(22) - lw;
            oval.set(x, y, x + lw, y + lineH);
            c.drawRoundRect(oval, lineH / 2, lineH / 2, p);
            y += lineH + gap;
            i++;
        }

        final TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        title.setColor(0xFF0C0D14);
        title.setTextSize(AndroidUtilities.dp(56));
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setTextAlign(Paint.Align.CENTER);
        title.setLetterSpacing(-0.02f);
        final float titleY = h * 0.36f;
        c.drawText("Nova", w / 2f, titleY, title);

        final TextPaint sub = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        sub.setColor(0xFF717689);
        sub.setTextSize(AndroidUtilities.dp(17));
        sub.setTextAlign(Paint.Align.CENTER);
        c.drawText("Messages, in motion.", w / 2f, titleY + AndroidUtilities.dp(34), sub);

        final TextPaint hint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        hint.setColor(0xFF8A8FA6);
        hint.setTextSize(AndroidUtilities.dp(13));
        hint.setTextAlign(Paint.Align.CENTER);
        hint.setLetterSpacing(0.04f);
        c.drawText("Swipe up to enter", w / 2f, baseCy - baseRadius * 0.52f, hint);

        sceneShader = new BitmapShader(scene, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        lensShader = null;
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                lensShader = Lens33.create(sceneShader);
            } catch (Throwable e) {
                FileLog.e(e);
                lensShader = null;
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (springAnimator != null) {
            springAnimator.cancel();
        }
        if (scene != null) {
            scene.recycle();
            scene = null;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        final float pageAlpha = 1f - fadeOut;
        // 1. the page
        if (scene != null && !scene.isRecycled()) {
            bitmapPaint.setAlpha((int) (255 * pageAlpha));
            canvas.drawBitmap(scene, 0, 0, bitmapPaint);
        } else {
            bgPaint.setAlpha((int) (255 * pageAlpha));
            canvas.drawRect(0, 0, w, h, bgPaint);
        }

        // 2. the dome geometry
        final float c = CubicBezierInterpolator.EASE_OUT_BACK.getInterpolation(Math.min(1f, commit / 0.6f));
        final float dropletR = AndroidUtilities.dp(22);
        final float targetCy = AndroidUtilities.statusBarHeight + AndroidUtilities.dp(32);
        float radius = AndroidUtilities.lerp(baseRadius, dropletR, c);
        float cy = AndroidUtilities.lerp(baseCy - pull, targetCy, c);
        float cx = baseCx;
        float sy = 1f + 0.13f * stretch;
        float sx = 1f - 0.07f * stretch;
        if (committing) {
            final float wobble = (float) Math.sin(Math.min(1f, commit / 0.6f) * Math.PI) * 0.18f;
            sx = 1f - wobble;
            sy = 1f + wobble;
        }
        final float rx = radius * sx, ry = radius * sy;
        final float domeAlpha = committing ? (commit < 0.75f ? 1f : Math.max(0f, 1f - (commit - 0.75f) / 0.25f)) : 1f;
        if (domeAlpha <= 0f) {
            return;
        }
        oval.set(cx - rx, cy - ry, cx + rx, cy + ry);

        // 3. shadow
        shadowPaint.setShader(new RadialGradient(cx, cy + ry * 0.10f + AndroidUtilities.dp(10), Math.max(1, rx * 1.08f),
            new int[]{Color.argb((int) (40 * domeAlpha), 40, 48, 110), Color.argb(0, 40, 48, 110)}, new float[]{0.82f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy + ry * 0.10f + AndroidUtilities.dp(10), rx * 1.08f, shadowPaint);

        // 4. the lens
        boolean drewLens = false;
        if (Build.VERSION.SDK_INT >= 33 && lensShader != null) {
            try {
                lensPaint.setShader(Lens33.update(lensShader, cx, cy, Math.max(1f, rx), Math.max(1f, ry)));
                lensPaint.setAlpha((int) (255 * domeAlpha));
                canvas.drawOval(oval, lensPaint);
                drewLens = true;
            } catch (Throwable e) {
                FileLog.e(e);
                lensShader = null;
            }
        }
        if (!drewLens && scene != null && !scene.isRecycled()) {
            canvas.save();
            clipPath.rewind();
            clipPath.addOval(oval, Path.Direction.CW);
            canvas.clipPath(clipPath);
            canvas.scale(ZOOM, ZOOM, cx, cy);
            bitmapPaint.setAlpha((int) (255 * domeAlpha));
            canvas.drawBitmap(scene, 0, 0, bitmapPaint);
            canvas.restore();
        }

        // 5. milky glass edge + inner violet shading
        milkPaint.setShader(new RadialGradient(cx, cy, Math.max(1, Math.max(rx, ry)),
            new int[]{0x00FFFFFF, 0x00FFFFFF, Color.argb((int) (70 * domeAlpha), 255, 255, 255), Color.argb((int) (55 * domeAlpha), 120, 118, 230)},
            new float[]{0f, 0.70f, 0.92f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawOval(oval, milkPaint);

        // 6. iridescent rim: blue / violet lower edge, faint warm upper edge
        rimPaint.setStrokeWidth(Math.max(AndroidUtilities.dpf2(1.2f), radius * 0.012f));
        rimPaint.setShader(new SweepGradient(cx, cy,
            new int[]{0xCC7E9BFF, 0xF0A47CFF, 0xCC6F8CFF, 0x66FFFFFF, 0x99FFD9B4, 0x66FFFFFF, 0xCC7E9BFF},
            new float[]{0f, 0.25f, 0.45f, 0.58f, 0.75f, 0.92f, 1f}));
        rimPaint.setAlpha((int) (255 * domeAlpha));
        canvas.drawOval(oval, rimPaint);

        // 7. top-left rim highlight and specular spot
        highlightPaint.setStrokeWidth(Math.max(AndroidUtilities.dpf2(1.5f), radius * 0.018f));
        highlightPaint.setColor(Color.argb((int) (225 * domeAlpha), 255, 255, 255));
        final float inset = radius * 0.06f;
        canvas.drawArc(oval.left + inset, oval.top + inset, oval.right - inset, oval.bottom - inset, 200, 48, false, highlightPaint);
        final float spx = cx - rx * 0.42f, spy = cy - ry * 0.52f, spr = Math.max(1, radius * 0.13f);
        specPaint.setShader(new RadialGradient(spx, spy, spr, new int[]{Color.argb((int) (230 * domeAlpha), 255, 255, 255), 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
        canvas.save();
        canvas.scale(1.6f, 0.75f, spx, spy);
        canvas.drawCircle(spx, spy, spr, specPaint);
        canvas.restore();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (committing) {
            return true;
        }
        final int h = Math.max(1, getHeight());
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (springAnimator != null) {
                    springAnimator.cancel();
                }
                downX = ev.getX();
                downY = ev.getY() + pullToRaw(pull, h);
                downTime = SystemClock.uptimeMillis();
                dragging = false;
                if (velocityTracker != null) {
                    velocityTracker.recycle();
                }
                velocityTracker = VelocityTracker.obtain();
                velocityTracker.addMovement(ev);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (velocityTracker != null) {
                    velocityTracker.addMovement(ev);
                }
                final float raw = Math.max(0, downY - ev.getY());
                if (!dragging && (raw > touchSlop || Math.abs(ev.getX() - downX) > touchSlop)) {
                    dragging = true;
                }
                if (dragging) {
                    pull = rubber(raw, h);
                    stretch = Math.min(1f, raw / (h * 0.5f));
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                float vy = 0;
                if (velocityTracker != null) {
                    velocityTracker.addMovement(ev);
                    velocityTracker.computeCurrentVelocity(1000);
                    vy = velocityTracker.getYVelocity();
                    velocityTracker.recycle();
                    velocityTracker = null;
                }
                final float raw = Math.max(0, downY - ev.getY());
                final boolean tap = !dragging && SystemClock.uptimeMillis() - downTime < 400;
                if (tap || raw > h * 0.35f || vy < -AndroidUtilities.dp(900)) {
                    startCommit();
                } else {
                    springBack();
                }
                dragging = false;
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                if (velocityTracker != null) {
                    velocityTracker.recycle();
                    velocityTracker = null;
                }
                dragging = false;
                springBack();
                return true;
            }
        }
        return super.onTouchEvent(ev);
    }

    /** Rubber band: the dome follows the finger with growing resistance. */
    private static float rubber(float raw, float h) {
        final float limit = h * 0.75f;
        return raw / (1f + raw / limit);
    }

    private static float pullToRaw(float pull, float h) {
        final float limit = h * 0.75f;
        if (pull >= limit * 0.999f) {
            return pull;
        }
        return pull / (1f - pull / limit);
    }

    private void springBack() {
        if (springAnimator != null) {
            springAnimator.cancel();
        }
        final float fromPull = pull, fromStretch = stretch;
        springAnimator = ValueAnimator.ofFloat(0f, 1f);
        springAnimator.setDuration(480);
        springAnimator.setInterpolator(new OvershootInterpolator(1.8f));
        springAnimator.addUpdateListener(a -> {
            final float t = (float) a.getAnimatedValue();
            pull = fromPull * (1f - t);
            stretch = fromStretch * (1f - t);
            invalidate();
        });
        springAnimator.start();
    }

    private void startCommit() {
        if (committing) {
            return;
        }
        committing = true;
        if (springAnimator != null) {
            springAnimator.cancel();
        }
        final float fromStretch = stretch;
        springAnimator = ValueAnimator.ofFloat(0f, 1f);
        springAnimator.setDuration(760);
        springAnimator.setInterpolator(CubicBezierInterpolator.DEFAULT);
        springAnimator.addUpdateListener(a -> {
            commit = (float) a.getAnimatedValue();
            stretch = fromStretch * Math.max(0, 1f - commit * 3f);
            fadeOut = Math.max(0f, Math.min(1f, (commit - 0.45f) / 0.45f));
            invalidate();
        });
        springAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                remove();
            }
        });
        springAnimator.start();
    }

    private void remove() {
        try {
            final ViewGroup parent = (ViewGroup) getParent();
            if (parent != null) {
                parent.removeView(this);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (event.getKeyCode() == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == android.view.KeyEvent.ACTION_UP) {
                startCommit();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @RequiresApi(33)
    private static final class Lens33 {
        static Object create(Shader scene) {
            final android.graphics.RuntimeShader rs = new android.graphics.RuntimeShader(LENS_SHADER);
            rs.setInputShader("scene", scene);
            rs.setFloatUniform("zoom", ZOOM);
            return rs;
        }

        static Shader update(Object shader, float cx, float cy, float rx, float ry) {
            final android.graphics.RuntimeShader rs = (android.graphics.RuntimeShader) shader;
            rs.setFloatUniform("center", cx, cy);
            rs.setFloatUniform("radii", rx, ry);
            return rs;
        }
    }
}
