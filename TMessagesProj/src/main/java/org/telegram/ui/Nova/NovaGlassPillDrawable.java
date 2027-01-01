package org.telegram.ui.Nova;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Nova: a frosted glass pill with a label on the left ("Search"), used as the background of the
 * search button on the chats list. The icon of the button sits on its right end.
 */
public class NovaGlassPillDrawable extends Drawable {

    private final String label;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private int alpha = 255;
    private int lastH = -1;

    public NovaGlassPillDrawable(String label) {
        this.label = label == null ? "" : label;
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(dp(1));
        text.setTextSize(dp(15));
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        final Rect b = getBounds();
        if (b.isEmpty()) {
            return;
        }
        final boolean dark = NovaTheme.isDark();
        final float inset = dp(7);
        rect.set(b.left + dp(2), b.top + inset, b.right - dp(2), b.bottom - inset);
        final float r = rect.height() / 2f;

        if (lastH != b.height()) {
            lastH = b.height();
            rim.setShader(new LinearGradient(0, rect.top, 0, rect.bottom,
                new int[]{dark ? 0x40FFFFFF : 0xF2FFFFFF, dark ? 0x14FFFFFF : 0x33B9B2C8}, null, Shader.TileMode.CLAMP));
        }
        // a soft drop shade under the glass
        shade.setColor(NovaTheme.withAlpha(dark ? 0xFF000000 : 0xFF6B5B95, (dark ? 0.25f : 0.10f) * alpha / 255f));
        canvas.drawRoundRect(rect.left, rect.top + dp(2), rect.right, rect.bottom + dp(2), r, r, shade);

        fill.setColor(NovaTheme.withAlpha(dark ? 0xFF2A2836 : 0xFFFFFFFF, (dark ? 0.70f : 0.72f) * alpha / 255f));
        canvas.drawRoundRect(rect, r, r, fill);
        rim.setAlpha(alpha);
        canvas.drawRoundRect(rect, r, r, rim);

        text.setColor(NovaTheme.withAlpha(dark ? 0xFFB9B6C6 : 0xFF8A8694, alpha / 255f));
        final Paint.FontMetrics fm = text.getFontMetrics();
        final float ty = rect.centerY() - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(label, rect.left + dp(14), ty, text);
    }

    @Override
    public void setAlpha(int alpha) {
        this.alpha = alpha;
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
