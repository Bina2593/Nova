/*
 * Nova: floating liquid-glass dock, its pull-up panel and the "Updating…" pill.
 * Part of Nova, a fork of Telegram for Android, licensed under GNU GPL v. 2 or later.
 */

package org.telegram.ui.Nova;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.RequiresApi;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.ContactsActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.ui.SettingsActivity;

/**
 * The Nova dock: five items (Chats, Contacts, News, Settings, Profile) on the same glass as the start dome.
 * Tap switches screens; pulling the dock up on an item grows it into a glass panel (at most ~43% of the
 * screen height) with quick content for that item. It also owns the "Updating…" pill that drops into
 * the dock once the connection is up.
 */
public class NovaDock implements NotificationCenter.NotificationCenterDelegate {

    public static final int ITEM_CHATS = 0;
    public static final int ITEM_CONTACTS = 1;
    public static final int ITEM_NEWS = 2;
    public static final int ITEM_SETTINGS = 3;
    public static final int ITEM_PROFILE = 4;
    public static final int ITEMS_COUNT = 5;

    private static final String[] LABELS = {"Chats", "Contacts", "News", "Settings", "Profile"};
    private static final int[] ICONS = {R.drawable.msg_discussion, R.drawable.msg_contacts, R.drawable.msg_channel, R.drawable.msg_settings, R.drawable.msg_openprofile};

    static final int BAR_HEIGHT_DP = 72;   // same band as the stock tabs
    static final int BAR_PADDING_DP = 8;   // the glass capsule sits inside this padding
    static final int BAR_MAX_WIDTH_DP = 360;

    final MainTabsActivity fragment;
    final Theme.ResourcesProvider resourcesProvider;
    final Context context;
    final int currentAccount;

    private final BarView bar;
    private final PanelView panel;
    private final PillView pill;
    private FrameLayout contentView;

    private int selectedItem = ITEM_CHATS;
    private float visibilityFactor = 1f;
    private float dockReveal = 1f;
    private int unreadCount;

    // panel state
    private float panelHeight;       // px, includes the capsule
    private int panelItem = -1;
    private float pullBase;
    private ValueAnimator panelAnimator;
    private Bitmap backdrop;
    private final RectF capsule = new RectF();

    // pill state
    private static final int PILL_NONE = 0, PILL_TOP = 1, PILL_DROPPING = 2;
    private int pillState = PILL_NONE;
    private float pillDrop;          // 0..1 drop animation
    private float pillAppear;        // 0..1 fade-in at the top
    private ValueAnimator pillAnimator;
    private boolean destroyed;
    private final Runnable revealFallback = this::revealDockWithoutPill;
    private final Runnable showPillDelayed = this::showPillIfStillOffline;

    public NovaDock(Context context, MainTabsActivity fragment, Theme.ResourcesProvider resourcesProvider) {
        this.context = context;
        this.fragment = fragment;
        this.resourcesProvider = resourcesProvider;
        this.currentAccount = fragment.getCurrentAccount();
        bar = new BarView(context);
        panel = new PanelView(context);
        pill = new PillView(context);
    }

    /** The view that carries the glass background (the Telegram glass drawable is set on it by MainTabsActivity). */
    public View getBar() {
        return bar;
    }

    /** Puts the bar into the tabs wrapper and the panel and pill into the content view. */
    public void attach(FrameLayout contentView, FrameLayout tabsWrapper) {
        this.contentView = contentView;
        tabsWrapper.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(BAR_HEIGHT_DP), android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL));
        int wrapperIndex = contentView.indexOfChild(tabsWrapper);
        if (wrapperIndex < 0) {
            wrapperIndex = contentView.getChildCount();
        }
        panel.setVisibility(View.GONE);
        contentView.addView(panel, wrapperIndex, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        contentView.addView(pill, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.didUpdateConnectionState);
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.storiesListUpdated);

        final int state = ConnectionsManager.getInstance(currentAccount).getConnectionState();
        if (state != ConnectionsManager.ConnectionStateConnected) {
            pillState = PILL_TOP;
            pillAppear = 1f;
            dockReveal = 0f;
            AndroidUtilities.runOnUIThread(revealFallback, 6000);
        }
        applyBarAlpha();
    }

    public void destroy() {
        destroyed = true;
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.didUpdateConnectionState);
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.storiesListUpdated);
        AndroidUtilities.cancelRunOnUIThread(revealFallback);
        AndroidUtilities.cancelRunOnUIThread(showPillDelayed);
        if (panelAnimator != null) {
            panelAnimator.cancel();
        }
        if (pillAnimator != null) {
            pillAnimator.cancel();
        }
        backdrop = null;
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (destroyed) {
            return;
        }
        if (id == NotificationCenter.didUpdateConnectionState) {
            final int state = ConnectionsManager.getInstance(currentAccount).getConnectionState();
            if (state == ConnectionsManager.ConnectionStateConnected) {
                AndroidUtilities.cancelRunOnUIThread(showPillDelayed);
                if (pillState == PILL_TOP) {
                    dropPill();
                }
            } else if (pillState == PILL_NONE) {
                AndroidUtilities.cancelRunOnUIThread(showPillDelayed);
                AndroidUtilities.runOnUIThread(showPillDelayed, 1200);
            }
        } else if (id == NotificationCenter.storiesListUpdated) {
            if (isOpen() && panelItem == ITEM_PROFILE) {
                rebuildPanelContent();
            }
        }
    }

    /* ---------------- public hooks from MainTabsActivity ---------------- */

    /** The stock tabs' show/hide factor (search, action mode...). */
    public void setVisibilityFactor(float factor) {
        visibilityFactor = factor;
        applyBarAlpha();
        if (factor < 0.5f && isOpen()) {
            collapse(false);
        }
    }

    public void setUnreadCount(int count) {
        if (unreadCount != count) {
            unreadCount = count;
            bar.invalidate();
        }
    }

    /** The pager moved to a page: the dock highlights its item. */
    public void onPagerPosition(int position, boolean animated) {
        final int item;
        if (position == fragment.novaPositionChats()) {
            item = ITEM_CHATS;
        } else if (position == fragment.novaPositionNewsOrContacts()) {
            item = fragment.novaNewsTabShown() ? ITEM_NEWS : ITEM_CONTACTS;
        } else if (position == fragment.novaPositionSettingsOrCalls()) {
            item = fragment.novaCallsTabShown() ? -1 : ITEM_SETTINGS;
        } else if (position == fragment.novaPositionProfile()) {
            item = ITEM_PROFILE;
        } else {
            item = -1;
        }
        if (item >= 0) {
            setSelected(item, animated);
        }
    }

    public boolean isOpen() {
        return panel.getVisibility() == View.VISIBLE && panelHeight > capsuleHeight() + 0.5f;
    }

    public void collapse(boolean animated) {
        if (!animated) {
            if (panelAnimator != null) {
                panelAnimator.cancel();
            }
            setPanelHeight(capsuleHeight());
            onCollapsed();
            return;
        }
        animatePanelTo(capsuleHeight(), false, 0);
    }

    /* ---------------- items ---------------- */

    private void setSelected(int item, boolean animated) {
        if (selectedItem == item) {
            return;
        }
        selectedItem = item;
        bar.animateSelection(item, animated);
    }

    void onItemTap(int item) {
        if (item < 0 || item >= ITEMS_COUNT) {
            return;
        }
        if (isOpen()) {
            collapse(true);
        }
        switch (item) {
            case ITEM_CHATS:
                setSelected(ITEM_CHATS, true);
                fragment.novaScrollToPosition(fragment.novaPositionChats());
                break;
            case ITEM_CONTACTS:
                if (!fragment.novaNewsTabShown()) {
                    setSelected(ITEM_CONTACTS, true);
                    fragment.novaScrollToPosition(fragment.novaPositionNewsOrContacts());
                } else {
                    Bundle args = new Bundle();
                    args.putBoolean("needPhonebook", true);
                    args.putBoolean("needFinishFragment", false);
                    present(new ContactsActivity(args));
                }
                break;
            case ITEM_NEWS:
                if (fragment.novaNewsTabShown()) {
                    setSelected(ITEM_NEWS, true);
                    fragment.novaScrollToPosition(fragment.novaPositionNewsOrContacts());
                } else {
                    // no News page for this account: the News panel is the news view
                    expand(ITEM_NEWS);
                }
                break;
            case ITEM_SETTINGS:
                if (!fragment.novaCallsTabShown()) {
                    setSelected(ITEM_SETTINGS, true);
                    fragment.novaScrollToPosition(fragment.novaPositionSettingsOrCalls());
                } else {
                    present(new SettingsActivity(new Bundle()));
                }
                break;
            case ITEM_PROFILE:
                setSelected(ITEM_PROFILE, true);
                fragment.novaScrollToPosition(fragment.novaPositionProfile());
                break;
        }
    }

    /** Opens a screen from the dock or its panel. */
    void present(BaseFragment f) {
        if (f == null) {
            return;
        }
        if (isOpen()) {
            collapse(true);
        }
        try {
            fragment.presentFragment(f);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    void openFolder(int folderId) {
        if (isOpen()) {
            collapse(true);
        }
        setSelected(ITEM_CHATS, true);
        fragment.novaOpenFolder(folderId);
    }

    /* ---------------- panel ---------------- */

    private float capsuleHeight() {
        return AndroidUtilities.dp(BAR_HEIGHT_DP - BAR_PADDING_DP * 2);
    }

    private float maxPanelHeight() {
        final int h = contentView != null ? contentView.getHeight() : AndroidUtilities.displaySize.y;
        float max = Math.max(capsuleHeight() + AndroidUtilities.dp(150), h * 0.43f);
        updateCapsule();
        final float limit = capsule.bottom - AndroidUtilities.statusBarHeight - AndroidUtilities.dp(12);
        if (limit > capsuleHeight()) {
            max = Math.min(max, limit);
        }
        return max;
    }

    private void updateCapsule() {
        try {
            final int[] a = new int[2];
            final int[] b = new int[2];
            bar.getLocationInWindow(a);
            panel.getLocationInWindow(b);
            final float x = a[0] - b[0];
            final float y = a[1] - b[1];
            final float pad = AndroidUtilities.dp(BAR_PADDING_DP);
            capsule.set(x + pad, y + pad, x + bar.getWidth() - pad, y + bar.getHeight() - pad);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private void expand(int item) {
        beginPull(item);
        animatePanelTo(maxPanelHeight(), true, 0);
    }

    void beginPull(int item) {
        if (item < 0) {
            item = selectedItem;
        }
        if (panelAnimator != null) {
            panelAnimator.cancel();
        }
        final boolean wasOpen = isOpen();
        if (!wasOpen) {
            panelHeight = capsuleHeight();
            panel.setVisibility(View.VISIBLE);
            captureBackdrop();
        }
        if (!wasOpen || panelItem != item) {
            panelItem = item;
            rebuildPanelContent();
        }
        pullBase = panelHeight;
    }

    void updatePull(float dy) {
        final float max = maxPanelHeight();
        float h = pullBase + dy;
        if (h > max) {
            h = max + (h - max) * 0.22f; // rubber band past the top
        }
        h = Math.max(capsuleHeight(), h);
        setPanelHeight(h);
    }

    void endPull(float velocityY) {
        final float max = maxPanelHeight();
        final float min = capsuleHeight();
        final boolean open;
        if (velocityY < -AndroidUtilities.dp(700)) {
            open = true;
        } else if (velocityY > AndroidUtilities.dp(700)) {
            open = false;
        } else {
            open = panelHeight > min + (max - min) * 0.3f;
        }
        animatePanelTo(open ? max : min, open, velocityY);
    }

    private void animatePanelTo(float target, boolean opening, float velocity) {
        if (panelAnimator != null) {
            panelAnimator.cancel();
        }
        final float from = panelHeight;
        if (Math.abs(from - target) < 1f) {
            setPanelHeight(target);
            if (!opening) {
                onCollapsed();
            }
            return;
        }
        panelAnimator = ValueAnimator.ofFloat(0f, 1f);
        panelAnimator.setDuration(opening ? 460 : 320);
        panelAnimator.setInterpolator(opening ? new OvershootInterpolator(1.15f) : CubicBezierInterpolator.EASE_OUT_QUINT);
        panelAnimator.addUpdateListener(a -> setPanelHeight(AndroidUtilities.lerp(from, target, (float) a.getAnimatedValue())));
        panelAnimator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (!cancelled && !opening) {
                    onCollapsed();
                }
            }
        });
        panelAnimator.start();
    }

    private void setPanelHeight(float h) {
        panelHeight = h;
        panel.onHeightChanged();
        bar.invalidate();
    }

    private void onCollapsed() {
        panelHeight = capsuleHeight();
        panel.setVisibility(View.GONE);
        panel.removeContent();
        panelItem = -1;
        backdrop = null;
    }

    private void rebuildPanelContent() {
        View content = null;
        try {
            content = NovaPanelContent.build(this, panelItem);
        } catch (Throwable e) {
            FileLog.e(e);
        }
        panel.setContent(content);
    }

    float panelProgress() {
        final float min = capsuleHeight();
        final float max = Math.max(min + 1, maxPanelHeight());
        return Math.max(0f, Math.min(1f, (panelHeight - min) / (max - min)));
    }

    private void captureBackdrop() {
        backdrop = null;
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        final Activity activity = fragment.getParentActivity();
        if (activity == null || contentView == null || contentView.getWidth() <= 0 || contentView.getHeight() <= 0) {
            return;
        }
        try {
            Copy26.capture(activity.getWindow(), contentView, bitmap -> {
                if (destroyed || bitmap == null) {
                    return;
                }
                try {
                    Utilities.stackBlurBitmap(bitmap, 7);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
                if (panel.getVisibility() == View.VISIBLE) {
                    backdrop = bitmap;
                    panel.invalidate();
                }
            });
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    interface BitmapCallback {
        void onBitmap(Bitmap bitmap);
    }

    @RequiresApi(26)
    private static final class Copy26 {
        static void capture(Window window, View view, BitmapCallback callback) {
            final int scale = 6;
            final int w = Math.max(1, view.getWidth() / scale);
            final int h = Math.max(1, view.getHeight() / scale);
            final Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            final int[] loc = new int[2];
            view.getLocationInWindow(loc);
            final Rect src = new Rect(loc[0], loc[1], loc[0] + view.getWidth(), loc[1] + view.getHeight());
            PixelCopy.request(window, src, bitmap, result -> callback.onBitmap(result == PixelCopy.SUCCESS ? bitmap : null), new Handler(Looper.getMainLooper()));
        }
    }

    /* ---------------- pill ---------------- */

    private void applyBarAlpha() {
        final float a = visibilityFactor * dockReveal;
        bar.setAlpha(a);
        bar.setVisibility(a > 0.01f ? View.VISIBLE : View.INVISIBLE);
    }

    private void revealDockWithoutPill() {
        if (destroyed || dockReveal >= 1f) {
            return;
        }
        final float from = dockReveal;
        final ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(260);
        a.addUpdateListener(v -> {
            dockReveal = AndroidUtilities.lerp(from, 1f, (float) v.getAnimatedValue());
            applyBarAlpha();
        });
        a.start();
    }

    private void showPillIfStillOffline() {
        if (destroyed || pillState != PILL_NONE) {
            return;
        }
        if (ConnectionsManager.getInstance(currentAccount).getConnectionState() == ConnectionsManager.ConnectionStateConnected) {
            return;
        }
        pillState = PILL_TOP;
        pillDrop = 0f;
        if (pillAnimator != null) {
            pillAnimator.cancel();
        }
        pillAnimator = ValueAnimator.ofFloat(0f, 1f);
        pillAnimator.setDuration(260);
        pillAnimator.addUpdateListener(v -> {
            pillAppear = (float) v.getAnimatedValue();
            pill.invalidate();
        });
        pillAnimator.start();
    }

    private void dropPill() {
        AndroidUtilities.cancelRunOnUIThread(revealFallback);
        pillState = PILL_DROPPING;
        if (pillAnimator != null) {
            pillAnimator.cancel();
        }
        pillAppear = 1f;
        final float revealFrom = dockReveal;
        pillAnimator = ValueAnimator.ofFloat(0f, 1f);
        pillAnimator.setDuration(820);
        pillAnimator.setInterpolator(null);
        pillAnimator.addUpdateListener(v -> {
            pillDrop = (float) v.getAnimatedValue();
            if (pillDrop > 0.72f) {
                final float g = (pillDrop - 0.72f) / 0.28f;
                dockReveal = Math.max(revealFrom, g);
                applyBarAlpha();
                bar.setLandingSquash(g);
            }
            pill.invalidate();
        });
        pillAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                pillState = PILL_NONE;
                pillDrop = 0f;
                dockReveal = 1f;
                applyBarAlpha();
                bar.setLandingSquash(1f);
                pill.invalidate();
            }
        });
        pillAnimator.start();
    }

    /* ---------------- colors ---------------- */

    boolean isDark() {
        return Theme.isCurrentThemeDark();
    }

    int textColor() {
        return Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
    }

    int secondaryTextColor() {
        return Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider);
    }

    int accentColor() {
        return Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider);
    }

    /* ================================================================== */

    /** The dock bar: draws its five items on top of the glass background. */
    private class BarView extends View {

        private final NovaGlass glass = new NovaGlass();
        private final Drawable[] icons = new Drawable[ITEMS_COUNT];
        private final TextPaint labelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint badgeTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint selPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint selRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final RectF tmp = new RectF();

        private float selPos = ITEM_CHATS;
        private float selStretch;
        private ValueAnimator selAnimator;
        private float landing = 1f;

        private float downX, downY;
        private int downItem = -1;
        private boolean dragging;
        private VelocityTracker velocityTracker;
        private final int touchSlop;

        BarView(Context context) {
            super(context);
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
            for (int i = 0; i < ITEMS_COUNT; i++) {
                final Drawable d = ContextCompat.getDrawable(context, ICONS[i]);
                icons[i] = d != null ? d.mutate() : null;
            }
            labelPaint.setTextSize(AndroidUtilities.dp(10.5f));
            labelPaint.setTextAlign(Paint.Align.CENTER);
            badgeTextPaint.setTextSize(AndroidUtilities.dp(10));
            badgeTextPaint.setTypeface(AndroidUtilities.bold());
            badgeTextPaint.setTextAlign(Paint.Align.CENTER);
            badgeTextPaint.setColor(0xFFFFFFFF);
            selRimPaint.setStyle(Paint.Style.STROKE);
            selRimPaint.setStrokeWidth(AndroidUtilities.dpf2(1f));
            setContentDescription("Nova dock");
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int w = Math.min(View.MeasureSpec.getSize(widthMeasureSpec), AndroidUtilities.dp(BAR_MAX_WIDTH_DP));
            setMeasuredDimension(w, AndroidUtilities.dp(BAR_HEIGHT_DP));
        }

        void setLandingSquash(float g) {
            landing = g;
            invalidate();
        }

        void animateSelection(int item, boolean animated) {
            if (selAnimator != null) {
                selAnimator.cancel();
            }
            if (!animated) {
                selPos = item;
                selStretch = 0;
                invalidate();
                return;
            }
            final float from = selPos;
            selAnimator = ValueAnimator.ofFloat(0f, 1f);
            selAnimator.setDuration(420);
            selAnimator.setInterpolator(new OvershootInterpolator(1.3f));
            selAnimator.addUpdateListener(a -> {
                final float t = (float) a.getAnimatedValue();
                selPos = AndroidUtilities.lerp(from, item, t);
                selStretch = (float) Math.sin(Math.min(1f, Math.max(0f, t)) * Math.PI) * Math.min(1f, Math.abs(item - from));
                invalidate();
            });
            selAnimator.start();
        }

        private float itemWidth() {
            return (rect.width() - AndroidUtilities.dp(8)) / ITEMS_COUNT;
        }

        private float itemCenterX(float pos) {
            return rect.left + AndroidUtilities.dp(4) + itemWidth() * (pos + 0.5f);
        }

        private int itemAt(float x) {
            final float w = itemWidth();
            if (w <= 0) {
                return -1;
            }
            final int i = (int) Math.floor((x - rect.left - AndroidUtilities.dp(4)) / w);
            return Math.max(0, Math.min(ITEMS_COUNT - 1, i));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final float pad = AndroidUtilities.dp(BAR_PADDING_DP);
            rect.set(pad, pad, getWidth() - pad, getHeight() - pad);
            final boolean dark = isDark();

            // a squash pulse when the pill lands into the dock
            final float squash = landing < 1f ? (float) Math.sin(landing * Math.PI) * 0.06f : 0f;
            canvas.save();
            canvas.scale(1f + squash, 1f - squash * 1.4f, rect.centerX(), rect.bottom);

            if (getBackground() == null) {
                glass.drawShadow(canvas, rect, rect.height() / 2f, 1f);
                glass.drawTint(canvas, rect, rect.height() / 2f, dark, 0.9f);
            }
            glass.drawRim(canvas, rect, rect.height() / 2f, dark, 1f);

            // the selection droplet
            final float iw = itemWidth();
            final float cx = itemCenterX(selPos);
            final float selW = iw * 0.94f + selStretch * iw * 0.45f;
            final float selH = rect.height() - AndroidUtilities.dp(8) - selStretch * AndroidUtilities.dp(4);
            tmp.set(cx - selW / 2f, rect.centerY() - selH / 2f, cx + selW / 2f, rect.centerY() + selH / 2f);
            selPaint.setColor(dark ? 0x1FFFFFFF : ColorUtils.setAlphaComponent(accentColor(), 30));
            canvas.drawRoundRect(tmp, selH / 2f, selH / 2f, selPaint);
            selRimPaint.setColor(dark ? 0x33FFFFFF : 0x99FFFFFF);
            canvas.drawRoundRect(tmp, selH / 2f, selH / 2f, selRimPaint);

            // items
            final int accent = accentColor();
            final int normal = dark ? 0xCCFFFFFF : ColorUtils.setAlphaComponent(textColor(), 190);
            final float iconSize = AndroidUtilities.dp(24);
            for (int i = 0; i < ITEMS_COUNT; i++) {
                final float x = itemCenterX(i);
                final float sel = Math.max(0f, 1f - Math.abs(selPos - i));
                final int color = ColorUtils.blendARGB(normal, accent, sel);
                final Drawable d = icons[i];
                final float iconTop = rect.centerY() - AndroidUtilities.dp(17);
                if (d != null) {
                    d.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
                    d.setBounds((int) (x - iconSize / 2f), (int) iconTop, (int) (x + iconSize / 2f), (int) (iconTop + iconSize));
                    d.draw(canvas);
                }
                labelPaint.setColor(color);
                labelPaint.setTypeface(sel > 0.5f ? AndroidUtilities.bold() : null);
                canvas.drawText(LABELS[i], x, rect.centerY() + AndroidUtilities.dp(18), labelPaint);

                if (i == ITEM_CHATS && unreadCount > 0) {
                    final String s = unreadCount > 99 ? "99+" : String.valueOf(unreadCount);
                    final float bw = Math.max(AndroidUtilities.dp(16), badgeTextPaint.measureText(s) + AndroidUtilities.dp(8));
                    final float bh = AndroidUtilities.dp(16);
                    final float bx = x + AndroidUtilities.dp(8);
                    final float by = iconTop - AndroidUtilities.dp(3);
                    tmp.set(bx, by, bx + bw, by + bh);
                    badgePaint.setColor(accent);
                    canvas.drawRoundRect(tmp, bh / 2f, bh / 2f, badgePaint);
                    canvas.drawText(s, tmp.centerX(), tmp.centerY() + AndroidUtilities.dp(3.5f), badgeTextPaint);
                }
            }
            canvas.restore();
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (getAlpha() < 0.5f) {
                return false;
            }
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    downX = ev.getX();
                    downY = ev.getY();
                    final float pad = AndroidUtilities.dp(BAR_PADDING_DP);
                    rect.set(pad, pad, getWidth() - pad, getHeight() - pad);
                    downItem = itemAt(downX);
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
                    final float dy = downY - ev.getY();
                    if (!dragging && Math.abs(dy) > touchSlop && Math.abs(dy) > Math.abs(ev.getX() - downX)) {
                        if (dy > 0 || isOpen()) {
                            dragging = true;
                            if (getParent() != null) {
                                getParent().requestDisallowInterceptTouchEvent(true);
                            }
                            beginPull(isOpen() ? panelItem : downItem);
                            downY = ev.getY();
                        }
                    }
                    if (dragging) {
                        updatePull(downY - ev.getY());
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
                    if (dragging) {
                        endPull(vy);
                    } else if (Math.abs(ev.getX() - downX) < touchSlop * 2 && Math.abs(ev.getY() - downY) < touchSlop * 2) {
                        playSoundEffect(android.view.SoundEffectConstants.CLICK);
                        onItemTap(downItem);
                    }
                    dragging = false;
                    return true;
                }
                case MotionEvent.ACTION_CANCEL: {
                    if (velocityTracker != null) {
                        velocityTracker.recycle();
                        velocityTracker = null;
                    }
                    if (dragging) {
                        endPull(0);
                    }
                    dragging = false;
                    return true;
                }
            }
            return super.onTouchEvent(ev);
        }
    }

    /* ================================================================== */

    /** The expanded dock: a glass panel that grows from the dock, with the item's quick content. */
    private class PanelView extends FrameLayout {

        private final NovaGlass glass = new NovaGlass();
        private final Paint scrimPaint = new Paint();
        private final Paint backdropPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Path clip = new Path();
        private final RectF rect = new RectF();
        private final Rect full = new Rect();
        private View content;

        private float downY, startHeight;
        private boolean downOutside, draggingDown;
        private VelocityTracker velocityTracker;
        private final int touchSlop;

        PanelView(Context context) {
            super(context);
            setWillNotDraw(false);
            setClipChildren(true);
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        void setContent(View view) {
            removeContent();
            content = view;
            if (content != null) {
                addView(content, new FrameLayout.LayoutParams(0, 0));
                layoutContent();
            }
        }

        void removeContent() {
            if (content != null) {
                removeView(content);
                content = null;
            }
        }

        private void layoutContent() {
            if (content == null) {
                return;
            }
            updateCapsule();
            final float max = maxPanelHeight();
            final int side = AndroidUtilities.dp(12);
            final int top = AndroidUtilities.dp(14);
            final int gap = AndroidUtilities.dp(8);
            final FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) content.getLayoutParams();
            lp.width = Math.max(1, (int) (capsule.width() - side * 2));
            lp.height = Math.max(1, (int) (max - capsuleHeight() - top - gap));
            lp.leftMargin = (int) (capsule.left + side);
            lp.topMargin = (int) (capsule.bottom - max + top);
            lp.gravity = android.view.Gravity.TOP | android.view.Gravity.LEFT;
            content.setLayoutParams(lp);
        }

        void onHeightChanged() {
            if (content != null) {
                final float p = panelProgress();
                content.setAlpha(Math.max(0f, Math.min(1f, (p - 0.15f) / 0.6f)));
                content.setTranslationY((1f - p) * AndroidUtilities.dp(18));
            }
            invalidate();
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            updateCapsule();
            final float p = panelProgress();
            final boolean dark = isDark();
            scrimPaint.setColor(((int) (0x48 * p) << 24));
            canvas.drawRect(0, 0, getWidth(), getHeight(), scrimPaint);

            rect.set(capsule.left, capsule.bottom - panelHeight, capsule.right, capsule.bottom);
            final float radius = AndroidUtilities.lerp(capsule.height() / 2f, AndroidUtilities.dp(30), p);
            glass.drawShadow(canvas, rect, radius, p);

            canvas.save();
            clip.rewind();
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
            canvas.clipPath(clip);
            final Bitmap b = backdrop;
            if (b != null && !b.isRecycled()) {
                full.set(0, 0, getWidth(), getHeight());
                canvas.drawBitmap(b, null, full, backdropPaint);
                glass.drawTint(canvas, rect, radius, dark, dark ? 0.74f : 0.70f);
            } else {
                glass.drawTint(canvas, rect, radius, dark, 0.95f);
            }
            super.dispatchDraw(canvas);
            canvas.restore();

            glass.drawRim(canvas, rect, radius, dark, 1f);
        }

        private boolean inPanel(float x, float y) {
            return x >= capsule.left && x <= capsule.right && y >= capsule.bottom - panelHeight && y <= capsule.bottom;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (!isOpen()) {
                return false;
            }
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downY = ev.getY();
                    startHeight = panelHeight;
                    downOutside = !inPanel(ev.getX(), ev.getY());
                    draggingDown = false;
                    if (velocityTracker != null) {
                        velocityTracker.recycle();
                    }
                    velocityTracker = VelocityTracker.obtain();
                    velocityTracker.addMovement(ev);
                    return downOutside;
                case MotionEvent.ACTION_MOVE:
                    if (velocityTracker != null) {
                        velocityTracker.addMovement(ev);
                    }
                    if (ev.getY() - downY > touchSlop && (content == null || !content.canScrollVertically(-1))) {
                        draggingDown = true;
                        downY = ev.getY();
                        if (panelAnimator != null) {
                            panelAnimator.cancel();
                        }
                        return true;
                    }
                    return false;
            }
            return false;
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (!isOpen() && !draggingDown) {
                return false;
            }
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (velocityTracker != null) {
                        velocityTracker.addMovement(ev);
                    }
                    if (!draggingDown && ev.getY() - downY > touchSlop) {
                        draggingDown = true;
                        downY = ev.getY();
                        if (panelAnimator != null) {
                            panelAnimator.cancel();
                        }
                    }
                    if (draggingDown) {
                        final float h = Math.max(capsuleHeight(), Math.min(maxPanelHeight(), startHeight - (ev.getY() - downY)));
                        setPanelHeight(h);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    float vy = 0;
                    if (velocityTracker != null) {
                        velocityTracker.addMovement(ev);
                        velocityTracker.computeCurrentVelocity(1000);
                        vy = velocityTracker.getYVelocity();
                        velocityTracker.recycle();
                        velocityTracker = null;
                    }
                    if (draggingDown) {
                        endPull(vy);
                    } else if (downOutside) {
                        collapse(true);
                    }
                    draggingDown = false;
                    return true;
                }
            }
            return true;
        }
    }

    /* ================================================================== */

    /** The "Updating…" glass pill, and its drop into the dock once connected. */
    private class PillView extends View {

        private final NovaGlass glass = new NovaGlass();
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        PillView(Context context) {
            super(context);
            textPaint.setTextSize(AndroidUtilities.dp(14));
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(AndroidUtilities.bold());
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            return false;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (pillState == PILL_NONE || pillAppear <= 0f) {
                return;
            }
            final boolean dark = isDark();
            final float pillW = AndroidUtilities.dp(136);
            final float pillH = AndroidUtilities.dp(36);
            final float topCy = AndroidUtilities.statusBarHeight + AndroidUtilities.dp(32);
            updateCapsule();
            // the dock's capsule in this view's coordinates (pill and panel both fill the content view)
            final float targetCx = capsule.centerX();
            final float targetCy = capsule.centerY();
            final float targetW = Math.max(pillW, capsule.width());
            final float targetH = Math.max(pillH, capsule.height());

            float cx = getWidth() / 2f, cy = topCy, w = pillW, h = pillH, alpha = pillAppear, textAlpha = pillAppear;
            if (pillState == PILL_DROPPING) {
                final float t = pillDrop;
                if (t < 0.72f) {
                    final float f = t / 0.72f;
                    final float fall = f * f;          // accelerating fall
                    cy = AndroidUtilities.lerp(topCy, targetCy, fall);
                    cx = AndroidUtilities.lerp(getWidth() / 2f, targetCx, fall);
                    // stretch along the fall
                    w = pillW * (1f - 0.42f * f);
                    h = pillH * (1f + 0.55f * f);
                    textAlpha = Math.max(0f, 1f - f * 2.5f);
                } else {
                    final float g = (t - 0.72f) / 0.28f;
                    cy = targetCy;
                    cx = targetCx;
                    final float spread = CubicBezierInterpolator.EASE_OUT_BACK.getInterpolation(g);
                    // squash on landing, spreading into the dock
                    w = AndroidUtilities.lerp(pillW * 0.58f, targetW, spread);
                    h = AndroidUtilities.lerp(pillH * 1.55f, targetH * 0.9f, Math.min(1f, g * 1.6f));
                    if (g < 0.35f) {
                        h *= 1f - 0.35f * (float) Math.sin(g / 0.35f * Math.PI);
                    }
                    alpha = 1f - g;
                    textAlpha = 0f;
                }
            }
            if (alpha <= 0f) {
                return;
            }
            rect.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
            final float r = Math.min(w, h) / 2f;
            canvas.saveLayerAlpha(rect.left - AndroidUtilities.dp(16), rect.top - AndroidUtilities.dp(16), rect.right + AndroidUtilities.dp(16), rect.bottom + AndroidUtilities.dp(24), (int) (255 * alpha));
            glass.drawShadow(canvas, rect, r, 1f);
            glass.drawTint(canvas, rect, r, dark, 0.92f);
            glass.drawRim(canvas, rect, r, dark, 1f);
            if (textAlpha > 0f) {
                textPaint.setColor(ColorUtils.setAlphaComponent(textColor(), (int) (255 * textAlpha)));
                canvas.drawText("Updating\u2026", cx, cy + AndroidUtilities.dp(5), textPaint);
            }
            canvas.restore();
        }
    }
}
