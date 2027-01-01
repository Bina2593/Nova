/*
 * Nova: the floating liquid-glass dock that morphs into a panel.
 * Part of Nova, a fork of Telegram for Android, licensed under GNU GPL v. 2 or later.
 */

package org.telegram.ui.Nova;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.TextPaint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.core.content.ContextCompat;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.CallLogActivity;
import org.telegram.ui.ChannelCreateActivity;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.ContactsActivity;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.GroupCreateActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.ui.SettingsActivity;

/**
 * One floating frosted-glass pill at the bottom of the main screen: Chats, Contacts, Calls, Settings and
 * Compose. A soft glass blob marks the current page and slides between icons on a spring. While the finger is
 * on the pill a liquid lens follows it and magnifies / refracts the icons (Android 13+).
 *
 * Long-press the pill or drag it up and it morphs — one shape, its width, height and corner radius driven by
 * one spring — into a large rounded glass panel with quick actions. Drag / fling it down, tap outside or press
 * Back and it melts back into the pill. The glass itself is Telegram's liquid-glass material (real refraction
 * of what is under it on 13+, blur on 12, tint below), with Nova's iridescent rim over it.
 */
public class NovaDock {

    public static final int ITEM_CHATS = 0;
    public static final int ITEM_CONTACTS = 1;
    public static final int ITEM_CALLS = 2;
    public static final int ITEM_SETTINGS = 3;
    public static final int ITEM_COMPOSE = 4;
    private static final int ITEMS = 5;
    private static final int[] ICONS = {R.drawable.msg_discussion, R.drawable.msg_contacts, R.drawable.msg_calls, R.drawable.msg_settings, R.drawable.msg_edit};

    private static final int ACT_MESSAGE = 0, ACT_GROUP = 1, ACT_CHANNEL = 2, ACT_SAVED = 3, ACT_ARCHIVE = 4, ACT_CONTACTS = 5, ACT_CALLS = 6, ACT_SETTINGS = 7;
    private static final int[] ACT_ICONS = {R.drawable.msg_edit, R.drawable.msg_groups_create, R.drawable.msg_channel_create, R.drawable.msg_saved, R.drawable.msg_archive, R.drawable.msg_contacts, R.drawable.msg_calls, R.drawable.msg_settings};
    private static final int[] ACT_LABELS = {R.string.NewMessageTitle, R.string.NewGroup, R.string.NewChannel, R.string.SavedMessages, R.string.ArchivedChats, R.string.Contacts, R.string.Calls, R.string.Settings};

    private static final float PILL_H_DP = 60;
    private static final float PILL_MAX_W_DP = 372;
    private static final float PANEL_H_DP = 292;
    private static final float PANEL_MAX_W_DP = 420;

    final MainTabsActivity fragment;
    final Context context;
    final int currentAccount;
    private final DockView view;
    private BlurredBackgroundDrawable glass;

    private int selected = ITEM_CHATS;
    private int unreadCount;
    private float visibility = 1f;

    // morph: 0 = pill, 1 = panel, driven by a spring
    private final FloatValueHolder morph = new FloatValueHolder(0f);
    private final SpringAnimation morphSpring;
    // the selection blob, in item units
    private final FloatValueHolder blob = new FloatValueHolder(0f);
    private final SpringAnimation blobSpring;
    // the touch lens
    private final FloatValueHolder lens = new FloatValueHolder(0f);
    private final SpringAnimation lensSpring;
    private float lensX;

    public NovaDock(Context context, MainTabsActivity fragment, Theme.ResourcesProvider resourcesProvider) {
        this.context = context;
        this.fragment = fragment;
        this.currentAccount = fragment.getCurrentAccount();
        view = new DockView(context);

        morphSpring = new SpringAnimation(morph);
        morphSpring.setSpring(new SpringForce(0f).setStiffness(520f).setDampingRatio(0.74f));
        morphSpring.setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE);
        morphSpring.addUpdateListener((a, v, vel) -> onMorphChanged());
        morphSpring.addEndListener((a, canceled, v, vel) -> onMorphChanged());

        blobSpring = new SpringAnimation(blob);
        blobSpring.setSpring(new SpringForce(0f).setStiffness(620f).setDampingRatio(0.62f));
        blobSpring.setMinimumVisibleChange(0.002f);
        blobSpring.addUpdateListener((a, v, vel) -> view.invalidate());

        lensSpring = new SpringAnimation(lens);
        lensSpring.setSpring(new SpringForce(0f).setStiffness(700f).setDampingRatio(0.6f));
        lensSpring.setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE);
        lensSpring.addUpdateListener((a, v, vel) -> view.invalidate());
    }

    /** The view the glass drawable is created for. */
    public View getView() {
        return view;
    }

    public void setGlass(BlurredBackgroundDrawable glass) {
        this.glass = glass;
        if (glass != null) {
            glass.setCallback(view);
        }
        view.invalidate();
    }

    /** Adds the dock over the pages (under the update banner). */
    public void attach(FrameLayout contentView, View above) {
        int index = above != null ? contentView.indexOfChild(above) + 1 : contentView.getChildCount();
        if (index <= 0 || index > contentView.getChildCount()) {
            index = contentView.getChildCount();
        }
        contentView.addView(view, index, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    public void destroy() {
        morphSpring.cancel();
        blobSpring.cancel();
        lensSpring.cancel();
    }

    public void setVisibilityFactor(float factor) {
        visibility = factor;
        if (factor < 0.5f && isOpen()) {
            collapse(false);
        }
        view.setVisibility(factor > 0 ? View.VISIBLE : View.GONE);
        view.invalidate();
    }

    public void setUnreadCount(int count) {
        if (unreadCount != count) {
            unreadCount = count;
            view.layerDirty = true;
            view.invalidate();
        }
    }

    public void onThemeChanged() {
        view.layerDirty = true;
        view.rimShader = null;
        view.invalidate();
    }

    /** The pager moved: the blob follows. */
    public void onPagerPosition(int position, boolean animated) {
        int item = -1;
        if (position == fragment.novaPositionChats()) {
            item = ITEM_CHATS;
        } else if (position == fragment.novaPositionNewsOrContacts() && !fragment.novaNewsTabShown()) {
            item = ITEM_CONTACTS;
        } else if (position == fragment.novaPositionSettingsOrCalls()) {
            item = fragment.novaCallsTabShown() ? ITEM_CALLS : ITEM_SETTINGS;
        }
        if (item >= 0) {
            select(item, animated);
        }
    }

    private void select(int item, boolean animated) {
        if (selected == item && (blobSpring.isRunning() || blob.getValue() == item)) {
            return;
        }
        selected = item;
        view.layerDirty = true;
        if (animated) {
            blobSpring.animateToFinalPosition(item);
        } else {
            blobSpring.cancel();
            blob.setValue(item);
        }
        view.invalidate();
    }

    public boolean isOpen() {
        return morphSpring.getSpring().getFinalPosition() > 0.5f || morph.getValue() > 0.02f;
    }

    public void collapse(boolean animated) {
        if (animated) {
            animateMorph(0f, 0f);
        } else {
            morphSpring.cancel();
            morph.setValue(0f);
            onMorphChanged();
        }
    }

    public void open() {
        animateMorph(1f, 0f);
    }

    private void animateMorph(float to, float velocity) {
        final SpringForce f = morphSpring.getSpring();
        if (to > 0.5f) {
            f.setStiffness(430f).setDampingRatio(0.68f);
        } else {
            f.setStiffness(560f).setDampingRatio(0.80f);
        }
        morphSpring.setStartVelocity(velocity);
        morphSpring.animateToFinalPosition(to);
    }

    private void onMorphChanged() {
        view.invalidate();
        fragment.novaInvalidateGlass();
    }

    /** The height of the glass from the bottom of the dock band, for the capture of what is under it. */
    public int getGlassHeight() {
        view.computeShape();
        return (int) Math.ceil(view.shape.height()) + AndroidUtilities.dp(8);
    }

    /* ---------------- actions ---------------- */

    private void onItemTap(int item) {
        try {
            switch (item) {
                case ITEM_CHATS:
                    select(ITEM_CHATS, true);
                    fragment.novaScrollToPosition(fragment.novaPositionChats());
                    break;
                case ITEM_CONTACTS:
                    if (!fragment.novaNewsTabShown()) {
                        select(ITEM_CONTACTS, true);
                        fragment.novaScrollToPosition(fragment.novaPositionNewsOrContacts());
                    } else {
                        present(new ContactsActivity(new Bundle()));
                    }
                    break;
                case ITEM_CALLS:
                    if (fragment.novaCallsTabShown()) {
                        select(ITEM_CALLS, true);
                        fragment.novaScrollToPosition(fragment.novaPositionSettingsOrCalls());
                    } else {
                        present(new CallLogActivity());
                    }
                    break;
                case ITEM_SETTINGS:
                    if (!fragment.novaCallsTabShown()) {
                        select(ITEM_SETTINGS, true);
                        fragment.novaScrollToPosition(fragment.novaPositionSettingsOrCalls());
                    } else {
                        present(new SettingsActivity(new Bundle()));
                    }
                    break;
                case ITEM_COMPOSE: {
                    final Bundle args = new Bundle();
                    args.putBoolean("destroyAfterSelect", true);
                    present(new ContactsActivity(args));
                    break;
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private void onAction(int act) {
        collapse(true);
        try {
            switch (act) {
                case ACT_MESSAGE: {
                    final Bundle args = new Bundle();
                    args.putBoolean("destroyAfterSelect", true);
                    present(new ContactsActivity(args));
                    break;
                }
                case ACT_GROUP:
                    present(new GroupCreateActivity(new Bundle()));
                    break;
                case ACT_CHANNEL: {
                    final Bundle args = new Bundle();
                    args.putInt("step", 0);
                    present(new ChannelCreateActivity(args));
                    break;
                }
                case ACT_SAVED: {
                    final Bundle args = new Bundle();
                    args.putLong("user_id", UserConfig.getInstance(currentAccount).getClientUserId());
                    present(new ChatActivity(args));
                    break;
                }
                case ACT_ARCHIVE: {
                    final Bundle args = new Bundle();
                    args.putInt("folderId", 1);
                    present(new DialogsActivity(args));
                    break;
                }
                case ACT_CONTACTS:
                    present(new ContactsActivity(new Bundle()));
                    break;
                case ACT_CALLS:
                    present(new CallLogActivity());
                    break;
                case ACT_SETTINGS:
                    present(new SettingsActivity(new Bundle()));
                    break;
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private void present(BaseFragment f) {
        if (f != null) {
            fragment.presentFragment(f);
        }
    }

    /* ---------------- the view ---------------- */

    private class DockView extends View {

        final RectF shape = new RectF();
        final RectF pill = new RectF();
        final RectF tmp = new RectF();
        final Paint scrimPaint = new Paint();
        final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint blobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint lensPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        final TextPaint labelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        final NovaGlass glassRim = new NovaGlass();
        final NovaLens lensShader = new NovaLens();
        final Matrix rimMatrix = new Matrix();
        SweepGradient rimShader;
        boolean rimDark;
        float rimAngle;

        final Drawable[] icons = new Drawable[ITEMS];
        final Drawable[] actIcons = new Drawable[ACT_ICONS.length];
        final String[] actLabels = new String[ACT_LABELS.length];
        Bitmap layer;
        boolean layerDirty = true;

        // touch
        private static final int T_NONE = 0, T_PILL = 1, T_MORPH = 2, T_PANEL = 3, T_OUTSIDE = 4;
        int touchMode = T_NONE;
        float downX, downY, downMorph;
        boolean moved;
        VelocityTracker velocity;
        final int touchSlop;
        int pressedAction = -1;
        final Runnable longPress = () -> {
            if (touchMode == T_PILL && !moved) {
                try {
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                } catch (Exception ignore) {
                }
                touchMode = T_NONE;
                lensSpring.animateToFinalPosition(0f);
                open();
            }
        };

        DockView(Context context) {
            super(context);
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
            rimPaint.setStyle(Paint.Style.STROKE);
            labelPaint.setTextSize(AndroidUtilities.dp(11.5f));
            labelPaint.setTextAlign(Paint.Align.CENTER);
            badgePaint.setColor(NovaTheme.MAGENTA);
            for (int i = 0; i < ITEMS; i++) {
                icons[i] = ContextCompat.getDrawable(context, ICONS[i]).mutate();
            }
            for (int i = 0; i < ACT_ICONS.length; i++) {
                actIcons[i] = ContextCompat.getDrawable(context, ACT_ICONS[i]).mutate();
                actLabels[i] = LocaleController.getString(ACT_LABELS[i]);
            }
        }

        float bottomInset() {
            return fragment.novaBottomInset() + AndroidUtilities.dp(DialogsActivity.MAIN_TABS_MARGIN);
        }

        void computeShape() {
            final float w = getWidth(), h = getHeight();
            final float bottom = h - bottomInset();
            final float pw = Math.min(w - AndroidUtilities.dp(32), AndroidUtilities.dp(PILL_MAX_W_DP));
            final float ph = AndroidUtilities.dp(PILL_H_DP);
            pill.set((w - pw) / 2f, bottom - ph, (w + pw) / 2f, bottom);
            final float m = Math.max(-0.08f, Math.min(1.08f, morph.getValue()));
            final float qw = Math.min(w - AndroidUtilities.dp(20), AndroidUtilities.dp(PANEL_MAX_W_DP));
            final float qh = Math.min(AndroidUtilities.dp(PANEL_H_DP), h * 0.6f);
            final float sw = AndroidUtilities.lerp(pw, qw, m);
            // the height leads and the width follows a little later: it reads as liquid, not as a scale
            final float mh = Math.max(-0.08f, Math.min(1.08f, m * 1.12f - 0.04f));
            final float sh = AndroidUtilities.lerp(ph, qh, mh);
            shape.set((w - sw) / 2f, bottom - sh, (w + sw) / 2f, bottom);
        }

        float radius() {
            final float m = Math.max(0f, Math.min(1f, morph.getValue()));
            return AndroidUtilities.lerp(AndroidUtilities.dp(PILL_H_DP) / 2f, AndroidUtilities.dp(34), m);
        }

        float itemCenter(float i) {
            final float iw = pill.width() / ITEMS;
            final float x = pill.left + iw * (i + 0.5f);
            return LocaleController.isRTL ? pill.left + pill.right - x : x;
        }

        int itemAt(float x) {
            final float iw = pill.width() / ITEMS;
            float lx = LocaleController.isRTL ? pill.left + pill.right - x : x;
            int i = (int) ((lx - pill.left) / iw);
            return Math.max(0, Math.min(ITEMS - 1, i));
        }

        void buildIconLayer() {
            final int w = (int) Math.ceil(pill.width());
            final int h = (int) Math.ceil(pill.height());
            if (w <= 0 || h <= 0) {
                return;
            }
            if (layer == null || layer.getWidth() != w || layer.getHeight() != h) {
                layer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                lensShader.setLayer(layer);
            }
            layer.eraseColor(Color.TRANSPARENT);
            final Canvas c = new Canvas(layer);
            final boolean dark = NovaTheme.isDark();
            final int normal = dark ? 0xCCF1F0F6 : 0xCC2A2833;
            final int active = NovaTheme.accent();
            final float iw = pill.width() / ITEMS;
            final int size = AndroidUtilities.dp(26);
            for (int i = 0; i < ITEMS; i++) {
                final Drawable d = icons[i];
                final float lx = iw * (i + 0.5f);
                final float cx = LocaleController.isRTL ? w - lx : lx;
                d.setColorFilter(new PorterDuffColorFilter(i == selected ? active : normal, PorterDuff.Mode.SRC_IN));
                d.setBounds((int) (cx - size / 2f), (int) (h / 2f - size / 2f), (int) (cx + size / 2f), (int) (h / 2f + size / 2f));
                d.draw(c);
                if (i == ITEM_CHATS && unreadCount > 0) {
                    c.drawCircle(cx + size * 0.42f, h / 2f - size * 0.38f, AndroidUtilities.dp(4.5f), badgePaint);
                }
            }
            lensShader.setLayer(layer);
            layerDirty = false;
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            layerDirty = true;
        }

        @Override
        protected boolean verifyDrawable(Drawable who) {
            return who == glass || super.verifyDrawable(who);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (getWidth() <= 0) {
                return;
            }
            computeShape();
            final boolean dark = NovaTheme.isDark();
            final float m = morph.getValue();
            final float mc = Math.max(0f, Math.min(1f, m));
            final float vis = visibility;
            if (vis <= 0f) {
                return;
            }

            // scrim over the pages while the panel is out
            if (mc > 0.001f) {
                scrimPaint.setColor(Color.argb((int) ((dark ? 110 : 46) * mc), 8, 6, 20));
                canvas.drawRect(0, 0, getWidth(), getHeight(), scrimPaint);
            }

            final float r = radius();
            canvas.save();
            if (vis < 1f) {
                canvas.translate(0, (1f - vis) * AndroidUtilities.dp(40));
                canvas.scale(0.85f + 0.15f * vis, 0.85f + 0.15f * vis, shape.centerX(), shape.bottom);
            }

            // shadow, glass, tint
            glassRim.drawShadow(canvas, shape, r, vis * (0.8f + 0.6f * mc));
            if (glass != null) {
                glass.setBounds((int) shape.left, (int) shape.top, (int) shape.right, (int) shape.bottom);
                glass.setRadius(r);
                glass.setAlpha((int) (255 * vis));
                glass.draw(canvas);
            }
            glassRim.drawTint(canvas, shape, r, dark, (dark ? 0.35f : 0.42f) + 0.25f * mc);

            // the selection blob (a small glass bead under the current icon)
            final float iconsAlpha = vis * Math.max(0f, 1f - mc * 2.6f);
            if (iconsAlpha > 0f) {
                final float bx = itemCenter(blob.getValue());
                final float bw = AndroidUtilities.dp(50), bh = AndroidUtilities.dp(44);
                tmp.set(bx - bw / 2f, pill.centerY() - bh / 2f, bx + bw / 2f, pill.centerY() + bh / 2f);
                tmp.offset(0, shape.bottom - pill.bottom);
                blobPaint.setColor(dark ? 0x26FFFFFF : 0xB3FFFFFF);
                blobPaint.setAlpha((int) ((dark ? 0x26 : 0xB3) * iconsAlpha));
                canvas.drawRoundRect(tmp, bh / 2f, bh / 2f, blobPaint);
                blobPaint.setColor(NovaTheme.accent());
                blobPaint.setAlpha((int) (22 * iconsAlpha));
                canvas.drawRoundRect(tmp, bh / 2f, bh / 2f, blobPaint);

                // icons, through the lens on 13+
                if (layerDirty || layer == null) {
                    buildIconLayer();
                }
                if (layer != null) {
                    final float ls = lens.getValue();
                    final float lr = AndroidUtilities.dp(34);
                    lensShader.setLens(lensX - pill.left, pill.height() / 2f, lr, ls);
                    final Paint p = lensShader.getPaint();
                    p.setAlpha((int) (255 * iconsAlpha));
                    canvas.save();
                    canvas.translate(pill.left, shape.bottom - pill.height());
                    canvas.drawRect(0, 0, layer.getWidth(), layer.getHeight(), p);
                    canvas.restore();
                    if (ls > 0.01f) {
                        drawLensGlass(canvas, lensX, shape.bottom - pill.height() / 2f, lr * (0.85f + 0.15f * ls), ls * iconsAlpha, dark);
                    }
                }
            }

            // panel content
            final float contentAlpha = vis * Math.max(0f, Math.min(1f, (m - 0.45f) / 0.5f));
            if (contentAlpha > 0f) {
                drawPanel(canvas, contentAlpha, dark);
            }

            // iridescent rim, slowly turning while anything moves
            drawRim(canvas, r, vis, dark, mc);
            canvas.restore();

            if (morphSpring.isRunning() || touchMode != T_NONE || lens.getValue() > 0.01f) {
                rimAngle = (rimAngle + 1.2f) % 360f;
                postInvalidateOnAnimation();
            }
        }

        void drawLensGlass(Canvas canvas, float cx, float cy, float r, float a, boolean dark) {
            lensPaint.setStyle(Paint.Style.FILL);
            lensPaint.setShader(null);
            lensPaint.setColor(dark ? 0x14FFFFFF : 0x30FFFFFF);
            lensPaint.setAlpha((int) ((dark ? 0x14 : 0x30) * a));
            canvas.drawCircle(cx, cy, r, lensPaint);
            lensPaint.setStyle(Paint.Style.STROKE);
            lensPaint.setStrokeWidth(AndroidUtilities.dp(1.6f));
            lensPaint.setColor(0x66FFFFFF);
            lensPaint.setAlpha((int) (0x99 * a));
            canvas.drawCircle(cx, cy, r, lensPaint);
            lensPaint.setStrokeWidth(AndroidUtilities.dp(2.4f));
            lensPaint.setColor(0xFF6F8CFF);
            lensPaint.setAlpha((int) (0x59 * a));
            canvas.drawArc(cx - r, cy - r, cx + r, cy + r, 20, 140, false, lensPaint);
            lensPaint.setColor(NovaTheme.MAGENTA);
            lensPaint.setAlpha((int) (0x40 * a));
            canvas.drawArc(cx - r + AndroidUtilities.dp(1.5f), cy - r + AndroidUtilities.dp(1.5f), cx + r - AndroidUtilities.dp(1.5f), cy + r - AndroidUtilities.dp(1.5f), 40, 110, false, lensPaint);
        }

        void drawRim(Canvas canvas, float r, float vis, boolean dark, float mc) {
            if (rimShader == null || rimDark != dark) {
                rimDark = dark;
                final int a = dark ? 0xCC : 0xE6;
                rimShader = new SweepGradient(0, 0,
                    new int[]{
                        (a << 24) | (NovaTheme.MAGENTA & 0xFFFFFF),
                        (a << 24) | 0x8B5CF6,
                        (a << 24) | 0x5CC8FF,
                        (a << 24) | 0xC9F23A,
                        (a << 24) | 0xFFA77A,
                        (a << 24) | (NovaTheme.MAGENTA & 0xFFFFFF)
                    }, null);
            }
            rimMatrix.reset();
            rimMatrix.setRotate(rimAngle);
            rimMatrix.postTranslate(shape.centerX(), shape.centerY());
            rimShader.setLocalMatrix(rimMatrix);
            rimPaint.setShader(rimShader);
            rimPaint.setStrokeWidth(AndroidUtilities.dpf2(1.8f));
            rimPaint.setAlpha((int) (255 * vis * (dark ? 0.75f : 0.85f)));
            tmp.set(shape);
            tmp.inset(AndroidUtilities.dpf2(0.9f), AndroidUtilities.dpf2(0.9f));
            canvas.drawRoundRect(tmp, r, r, rimPaint);
            glassRim.drawRim(canvas, shape, r, dark, vis * 0.55f);
        }

        void panelCell(int i, RectF out) {
            final float top = shape.top + AndroidUtilities.dp(34);
            final float cols = 4f;
            final float cw = (shape.width() - AndroidUtilities.dp(24)) / cols;
            final float ch = (shape.bottom - AndroidUtilities.dp(16) - top) / 2f;
            int col = i % 4;
            if (LocaleController.isRTL) {
                col = 3 - col;
            }
            final int row = i / 4;
            final float l = shape.left + AndroidUtilities.dp(12) + col * cw;
            out.set(l, top + row * ch, l + cw, top + (row + 1) * ch);
        }

        void drawPanel(Canvas canvas, float alpha, boolean dark) {
            // the grab handle
            blobPaint.setColor(dark ? 0x59FFFFFF : 0x40000000);
            blobPaint.setAlpha((int) ((dark ? 0x59 : 0x40) * alpha));
            tmp.set(shape.centerX() - AndroidUtilities.dp(18), shape.top + AndroidUtilities.dp(10), shape.centerX() + AndroidUtilities.dp(18), shape.top + AndroidUtilities.dp(14));
            canvas.drawRoundRect(tmp, AndroidUtilities.dp(2), AndroidUtilities.dp(2), blobPaint);

            labelPaint.setColor(dark ? 0xFFF1F0F6 : 0xFF15141A);
            final int iconSize = AndroidUtilities.dp(26);
            final float bubble = AndroidUtilities.dp(54);
            for (int i = 0; i < actIcons.length; i++) {
                panelCell(i, tmp);
                // each cell rises in a beat after the one before
                final float local = Math.max(0f, Math.min(1f, alpha * 1.5f - i * 0.06f));
                if (local <= 0f) {
                    continue;
                }
                final float cx = tmp.centerX();
                final float cy = tmp.top + bubble / 2f + AndroidUtilities.dp(6) + (1f - local) * AndroidUtilities.dp(14);
                float s = i == pressedAction ? 0.9f : 1f;
                canvas.save();
                canvas.scale(s, s, cx, cy);
                blobPaint.setColor(dark ? 0x1FFFFFFF : 0xCCFFFFFF);
                blobPaint.setAlpha((int) ((dark ? 0x1F : 0xCC) * local));
                canvas.drawCircle(cx, cy, bubble / 2f, blobPaint);
                blobPaint.setColor(NovaTheme.accent());
                blobPaint.setAlpha((int) (26 * local));
                canvas.drawCircle(cx, cy, bubble / 2f, blobPaint);
                final Drawable d = actIcons[i];
                d.setColorFilter(new PorterDuffColorFilter(NovaTheme.accent(), PorterDuff.Mode.SRC_IN));
                d.setAlpha((int) (255 * local));
                d.setBounds((int) (cx - iconSize / 2f), (int) (cy - iconSize / 2f), (int) (cx + iconSize / 2f), (int) (cy + iconSize / 2f));
                d.draw(canvas);
                labelPaint.setAlpha((int) (255 * local));
                final CharSequence label = android.text.TextUtils.ellipsize(actLabels[i], labelPaint, tmp.width() - AndroidUtilities.dp(4), android.text.TextUtils.TruncateAt.END);
                canvas.drawText(label, 0, label.length(), cx, cy + bubble / 2f + AndroidUtilities.dp(18), labelPaint);
                canvas.restore();
            }
        }

        int actionAt(float x, float y) {
            for (int i = 0; i < actIcons.length; i++) {
                panelCell(i, tmp);
                if (tmp.contains(x, y)) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (visibility < 0.5f || getWidth() <= 0) {
                return false;
            }
            computeShape();
            final float x = e.getX(), y = e.getY();
            final boolean open = morph.getValue() > 0.5f || morphSpring.getSpring().getFinalPosition() > 0.5f;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    moved = false;
                    downX = x;
                    downY = y;
                    downMorph = morph.getValue();
                    if (velocity != null) {
                        velocity.recycle();
                    }
                    velocity = VelocityTracker.obtain();
                    velocity.addMovement(e);
                    tmp.set(shape);
                    tmp.inset(-AndroidUtilities.dp(4), -AndroidUtilities.dp(6));
                    if (open) {
                        if (tmp.contains(x, y)) {
                            touchMode = T_PANEL;
                            pressedAction = actionAt(x, y);
                        } else {
                            touchMode = T_OUTSIDE;
                        }
                        invalidate();
                        return true;
                    }
                    if (!tmp.contains(x, y)) {
                        touchMode = T_NONE;
                        return false;
                    }
                    touchMode = T_PILL;
                    lensX = Math.max(pill.left, Math.min(pill.right, x));
                    lensSpring.animateToFinalPosition(1f);
                    postDelayed(longPress, ViewConfiguration.getLongPressTimeout() + 80);
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (velocity != null) {
                        velocity.addMovement(e);
                    }
                    final float dx = x - downX, dy = y - downY;
                    if (!moved && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                        moved = true;
                        removeCallbacks(longPress);
                        if (touchMode == T_PILL && -dy > Math.abs(dx)) {
                            touchMode = T_MORPH;
                            lensSpring.animateToFinalPosition(0f);
                            morphSpring.cancel();
                        } else if (touchMode == T_PANEL && dy > Math.abs(dx)) {
                            touchMode = T_MORPH;
                            pressedAction = -1;
                            morphSpring.cancel();
                        } else if (touchMode == T_PANEL) {
                            pressedAction = -1;
                        }
                    }
                    if (touchMode == T_PILL) {
                        lensX = Math.max(pill.left, Math.min(pill.right, x));
                        invalidate();
                    } else if (touchMode == T_MORPH) {
                        final float range = AndroidUtilities.dp(PANEL_H_DP - PILL_H_DP);
                        float v = downMorph - dy / range;
                        if (v > 1f) {
                            v = 1f + (v - 1f) * 0.25f; // rubber band past the end
                        } else if (v < 0f) {
                            v = v * 0.25f;
                        }
                        morph.setValue(v);
                        onMorphChanged();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    removeCallbacks(longPress);
                    final boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                    float vy = 0;
                    if (velocity != null) {
                        velocity.computeCurrentVelocity(1000);
                        vy = velocity.getYVelocity();
                        velocity.recycle();
                        velocity = null;
                    }
                    final int mode = touchMode;
                    touchMode = T_NONE;
                    lensSpring.animateToFinalPosition(0f);
                    if (mode == T_PILL && up) {
                        final int item = itemAt(moved ? lensX : x);
                        blobSpring.animateToFinalPosition(item == ITEM_COMPOSE ? blob.getValue() : item);
                        onItemTap(item);
                    } else if (mode == T_MORPH) {
                        final float range = AndroidUtilities.dp(PANEL_H_DP - PILL_H_DP);
                        final float vel = -vy / range; // morph units per second
                        final boolean toOpen = vel > 1.2f || (vel > -1.2f && morph.getValue() > 0.5f);
                        animateMorph(toOpen ? 1f : 0f, vel);
                    } else if (mode == T_PANEL && up) {
                        final int act = actionAt(x, y);
                        if (act >= 0 && act == pressedAction) {
                            onAction(act);
                        }
                    } else if (mode == T_OUTSIDE && up) {
                        collapse(true);
                    }
                    pressedAction = -1;
                    invalidate();
                    return true;
                }
            }
            return touchMode != T_NONE;
        }
    }
}
