/*
 * Nova: pinned chats as a row of large squircle avatar tiles at the top of the chat list.
 * Part of Nova, a fork of Telegram for Android, licensed under GNU GPL v. 2 or later.
 */

package org.telegram.ui.Nova;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.OverScroller;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.CubicBezierInterpolator;

import java.util.ArrayList;

/**
 * Each pinned chat is a big rounded-square avatar with its name under it, a lime dot when the person is online
 * and a glowing gradient counter when there is something unread. The row scrolls sideways when it does not fit,
 * follows RTL, springs under the finger and comes in one tile after another.
 */
public class NovaPinnedTilesView extends View {

    public interface Delegate {
        void onTileClick(long dialogId, View view);

        void onTileLongClick(long dialogId, View view);

        boolean isTileSelected(long dialogId);
    }

    private static final int HEIGHT_DP = 116;
    private static final int TILE_W_DP = 84;
    private static final int AVATAR_DP = 64;

    private final int currentAccount;
    private final Delegate delegate;
    private final ArrayList<Tile> tiles = new ArrayList<>();
    private final TextPaint namePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint countPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF pillRect = new RectF();
    private final OverScroller scroller;
    private final GestureDetector gestures;
    private final NovaMotion.Press press;
    private int pressedIndex = -1;
    private float scrollX;
    private boolean attached;
    private float appear = 0f;
    private boolean appeared;

    private static class Tile {
        long dialogId;
        final ImageReceiver image;
        final AvatarDrawable avatarDrawable = new AvatarDrawable();
        String name;
        CharSequence nameShown;
        int unread;
        boolean muted;
        boolean online;

        Tile(View parent) {
            image = new ImageReceiver(parent);
            image.setRoundRadius(AndroidUtilities.dp(AVATAR_DP * 0.34f));
        }
    }

    public NovaPinnedTilesView(Context context, int currentAccount, Delegate delegate) {
        super(context);
        this.currentAccount = currentAccount;
        this.delegate = delegate;
        namePaint.setTextSize(AndroidUtilities.dp(12.5f));
        namePaint.setTypeface(AndroidUtilities.bold());
        countPaint.setTextSize(AndroidUtilities.dp(11));
        countPaint.setTypeface(AndroidUtilities.bold());
        countPaint.setColor(0xFFFFFFFF);
        countPaint.setTextAlign(Paint.Align.CENTER);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(AndroidUtilities.dp(2.5f));
        scroller = new OverScroller(context);
        press = new NovaMotion.Press(this);
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                scroller.forceFinished(true);
                pressedIndex = indexAt(e.getX(), e.getY());
                if (pressedIndex >= 0) {
                    press.setTouch(e.getX(), e.getY());
                    press.setPressed(true);
                }
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                final int i = indexAt(e.getX(), e.getY());
                press.setPressed(false);
                if (i >= 0 && i < tiles.size() && delegate != null) {
                    delegate.onTileClick(tiles.get(i).dialogId, NovaPinnedTilesView.this);
                    invalidate();
                }
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                final int i = indexAt(e.getX(), e.getY());
                press.setPressed(false);
                if (i >= 0 && i < tiles.size() && delegate != null) {
                    try {
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    } catch (Exception ignore) {
                    }
                    delegate.onTileLongClick(tiles.get(i).dialogId, NovaPinnedTilesView.this);
                    invalidate();
                }
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                press.setPressed(false);
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(maxScroll() > 0);
                }
                scrollBy(LocaleController.isRTL ? -dx : dx);
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                scroller.fling((int) scrollX, 0, (int) (LocaleController.isRTL ? vx : -vx), 0, 0, (int) maxScroll(), 0, 0, AndroidUtilities.dp(24), 0);
                postInvalidateOnAnimation();
                return true;
            }
        });
    }

    /** The pinned chats to show, in order. */
    public void setDialogs(ArrayList<Long> dialogIds) {
        boolean same = dialogIds.size() == tiles.size();
        if (same) {
            for (int i = 0; i < tiles.size(); i++) {
                if (tiles.get(i).dialogId != dialogIds.get(i)) {
                    same = false;
                    break;
                }
            }
        }
        if (!same) {
            for (Tile t : tiles) {
                t.image.onDetachedFromWindow();
            }
            tiles.clear();
            for (int i = 0; i < dialogIds.size(); i++) {
                final Tile t = new Tile(this);
                t.dialogId = dialogIds.get(i);
                tiles.add(t);
                if (attached) {
                    t.image.onAttachedToWindow();
                }
            }
        }
        refresh();
        scrollX = Math.min(scrollX, maxScroll());
    }

    /** Names, avatars, unread counters and online dots again (after an update of the list). */
    public void refresh() {
        final MessagesController mc = MessagesController.getInstance(currentAccount);
        final int now = ConnectionsManager.getInstance(currentAccount).getCurrentTime();
        for (Tile t : tiles) {
            TLObject obj;
            if (DialogObject.isUserDialog(t.dialogId)) {
                obj = mc.getUser(t.dialogId);
            } else {
                obj = mc.getChat(-t.dialogId);
            }
            if (obj != null) {
                t.avatarDrawable.setInfo(currentAccount, obj);
                t.image.setForUserOrChat(obj, t.avatarDrawable);
            }
            String name;
            if (DialogObject.isUserDialog(t.dialogId) && mc.getUser(t.dialogId) != null) {
                name = UserObject.isUserSelf(mc.getUser(t.dialogId)) ? LocaleController.getString(org.telegram.messenger.R.string.SavedMessages) : UserObject.getFirstName(mc.getUser(t.dialogId));
                t.online = mc.getUser(t.dialogId).status != null && mc.getUser(t.dialogId).status.expires > now && !UserObject.isUserSelf(mc.getUser(t.dialogId));
            } else {
                name = DialogObject.getName(currentAccount, t.dialogId);
                t.online = false;
            }
            t.name = name == null ? "" : name;
            t.nameShown = null;
            final Object dialog = mc.dialogs_dict.get(t.dialogId);
            t.unread = dialog != null ? mc.dialogs_dict.get(t.dialogId).unread_count : 0;
            t.muted = mc.isDialogMuted(t.dialogId, 0);
        }
        invalidate();
    }

    private float tileWidth() {
        final float w = getWidth() - AndroidUtilities.dp(16);
        final int n = Math.max(1, tiles.size());
        final float ideal = AndroidUtilities.dp(TILE_W_DP);
        if (n * ideal <= w) {
            return Math.max(ideal, w / Math.max(4, n));
        }
        return ideal;
    }

    private float maxScroll() {
        return Math.max(0, tiles.size() * tileWidth() + AndroidUtilities.dp(16) - getWidth());
    }

    private void scrollBy(float dx) {
        scrollX = Math.max(0, Math.min(maxScroll(), scrollX + dx));
        invalidate();
    }

    private float tileLeft(int i) {
        final float tw = tileWidth();
        final float ltr = AndroidUtilities.dp(8) + i * tw - scrollX;
        return LocaleController.isRTL ? getWidth() - ltr - tw : ltr;
    }

    private int indexAt(float x, float y) {
        final float tw = tileWidth();
        for (int i = 0; i < tiles.size(); i++) {
            final float l = tileLeft(i);
            if (x >= l && x < l + tw) {
                return i;
            }
        }
        return -1;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), AndroidUtilities.dp(HEIGHT_DP));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        for (Tile t : tiles) {
            t.nameShown = null;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        for (Tile t : tiles) {
            t.image.onAttachedToWindow();
        }
        if (!appeared) {
            appeared = true;
            final ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.addUpdateListener(an -> {
                appear = (float) an.getAnimatedValue();
                invalidate();
            });
            a.setDuration(700);
            a.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            a.start();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        attached = false;
        for (Tile t : tiles) {
            t.image.onDetachedFromWindow();
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final boolean r = gestures.onTouchEvent(event);
        if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
            press.setPressed(false);
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(false);
            }
        }
        return r;
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollX = Math.max(0, Math.min(maxScroll(), scroller.getCurrX()));
            postInvalidateOnAnimation();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final boolean dark = NovaTheme.isDark();
        final float tw = tileWidth();
        final float avatar = AndroidUtilities.dp(AVATAR_DP);
        final float top = AndroidUtilities.dp(10);
        final float radius = avatar * 0.34f;
        namePaint.setColor(dark ? 0xFFF1F0F6 : 0xFF15141A);
        boolean anySelected = false;
        for (int i = 0; i < tiles.size(); i++) {
            final Tile t = tiles.get(i);
            final float left = tileLeft(i);
            if (left > getWidth() || left + tw < 0) {
                continue;
            }
            // staggered spring-ish entrance: each tile rises and scales in a beat after the one before
            final float local = Math.max(0f, Math.min(1f, appear * 1.6f - i * 0.12f));
            if (local <= 0f) {
                continue;
            }
            final float cx = left + tw / 2f;
            canvas.save();
            final float enter = 0.6f + 0.4f * overshoot(local);
            canvas.translate(0, (1f - local) * AndroidUtilities.dp(18));
            float s = enter;
            if (i == pressedIndex) {
                s *= press.getScale(0.08f);
            }
            canvas.scale(s, s, cx, top + avatar / 2f);

            rect.set(cx - avatar / 2f, top, cx + avatar / 2f, top + avatar);
            // soft colored shadow under the tile
            shadowPaint.setColor(NovaTheme.withAlpha(NovaTheme.accent(), dark ? 0.30f : 0.16f));
            for (int k = 3; k >= 1; k--) {
                final float g = AndroidUtilities.dp(2.5f) * k;
                canvas.drawRoundRect(rect.left - g * 0.4f, rect.top + g * 0.8f, rect.right + g * 0.4f, rect.bottom + g * 1.2f, radius + g, radius + g, shadowPaint);
                shadowPaint.setAlpha(shadowPaint.getAlpha() / 2);
            }
            t.image.setImageCoords(rect.left, rect.top, avatar, avatar);
            t.image.setAlpha(local);
            t.image.draw(canvas);

            if (delegate != null && delegate.isTileSelected(t.dialogId)) {
                anySelected = true;
                ringPaint.setColor(NovaTheme.accent());
                rect.inset(-AndroidUtilities.dp(3.5f), -AndroidUtilities.dp(3.5f));
                canvas.drawRoundRect(rect, radius + AndroidUtilities.dp(3.5f), radius + AndroidUtilities.dp(3.5f), ringPaint);
                rect.inset(AndroidUtilities.dp(3.5f), AndroidUtilities.dp(3.5f));
            }

            if (t.online) {
                final float dx = rect.right - AndroidUtilities.dp(5);
                final float dy = rect.bottom - AndroidUtilities.dp(5);
                dotPaint.setColor(dark ? NovaTheme.BG_DARK : 0xFFFFFFFF);
                canvas.drawCircle(dx, dy, AndroidUtilities.dp(7.5f), dotPaint);
                dotPaint.setColor(NovaTheme.LIME);
                canvas.drawCircle(dx, dy, AndroidUtilities.dp(5.5f), dotPaint);
            }
            if (t.unread > 0) {
                final String text = t.unread > 99 ? "99+" : String.valueOf(t.unread);
                final float textW = countPaint.measureText(text);
                final float h = AndroidUtilities.dp(20);
                final float w = Math.max(h, textW + AndroidUtilities.dp(12));
                final RectF pill = pillRect;
                pill.set(rect.right - w + AndroidUtilities.dp(6), rect.top - AndroidUtilities.dp(5), rect.right + AndroidUtilities.dp(6), rect.top - AndroidUtilities.dp(5) + h);
                final Paint p;
                if (t.muted) {
                    p = dotPaint;
                    dotPaint.setColor(dark ? 0xFF3B3947 : 0xFFBDB8C6);
                } else {
                    p = NovaCells.counterPaint();
                    p.setAlpha(255);
                    NovaCells.prepareCounter(canvas, pill, p);
                }
                canvas.drawRoundRect(pill, h / 2f, h / 2f, p);
                canvas.drawText(text, pill.centerX(), pill.centerY() + AndroidUtilities.dp(4), countPaint);
            }

            if (t.nameShown == null) {
                t.nameShown = TextUtils.ellipsize(t.name, namePaint, tw - AndroidUtilities.dp(8), TextUtils.TruncateAt.END);
            }
            final float nw = namePaint.measureText(t.nameShown, 0, t.nameShown.length());
            namePaint.setAlpha((int) (255 * local));
            canvas.drawText(t.nameShown, 0, t.nameShown.length(), cx - nw / 2f, top + avatar + AndroidUtilities.dp(22), namePaint);
            canvas.restore();
        }
        if (anySelected) {
            // the selection can end outside of us (action mode closed): look again soon
            postInvalidateDelayed(300);
        }
    }

    private static float overshoot(float x) {
        final float c = 1.70158f;
        final float y = x - 1f;
        return 1f + (c + 1f) * y * y * y + c * y * y;
    }
}
