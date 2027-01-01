/*
 * Nova: the Nova palette on top of Telegram's theme system.
 * Part of Nova, a fork of Telegram for Android, licensed under GNU GPL v. 2 or later.
 */

package org.telegram.ui.Nova;

import android.graphics.Color;
import android.graphics.drawable.Drawable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeColors;
import org.telegram.utils.wallpaper.drawable.MotionBackgroundDrawable;

/**
 * The Nova look, applied through {@link Theme#getColor}: every built-in theme (day, night, dark blue...)
 * gets Nova's warm off-white / deep ink backgrounds, a violet accent in place of Telegram's blue,
 * lavender (light) or violet-to-magenta (dark) outgoing bubbles and a soft mesh-gradient chat wallpaper.
 * Custom themes a user imported (.attheme files) are left as they are.
 *
 * {@link #filter} runs inside every getColor call, so it only does array lookups and a little arithmetic,
 * with no allocations.
 */
public final class NovaTheme {

    /** The master switch for the whole redesign. */
    public static final boolean ENABLED = true;

    /* ---------------- palette ---------------- */

    public static final int ACCENT_LIGHT = 0xFF7B5CFF;
    public static final int ACCENT_DARK = 0xFF9C7DFF;
    public static final int MAGENTA = 0xFFD94FD6;
    public static final int CORAL = 0xFFFF8F70;
    public static final int LIME = 0xFFC9F23A;

    public static final int BG_LIGHT = 0xFFFEFDFD;
    public static final int BG_DARK = 0xFF0E0D13;

    public static int accent() {
        return isDark() ? ACCENT_DARK : ACCENT_LIGHT;
    }

    public static int background() {
        return isDark() ? BG_DARK : BG_LIGHT;
    }

    public static boolean isDark() {
        final Theme.ThemeInfo t = Theme.getActiveTheme();
        return t != null && t.isDark();
    }

    /** The mesh colors (4 points) of Nova's backgrounds. */
    public static int[] meshColors(boolean dark) {
        if (dark) {
            return new int[]{0xFF0E0C18, 0xFF1C1238, 0xFF26112C, 0xFF0C1226};
        }
        return new int[]{0xFFFFFFFF, 0xFFF7F4FF, 0xFFFFF6F9, 0xFFF4F8FF};
    }

    /** Nova's chat wallpaper: a four-point mesh gradient without a pattern, it flows on every sent message. */
    public static Drawable createWallpaper(boolean dark, int phase) {
        final int[] c = meshColors(dark);
        final MotionBackgroundDrawable d = new MotionBackgroundDrawable(c[0], c[1], c[2], c[3], false);
        d.setPhase(phase);
        return d;
    }

    /** Squircle-like corner radius for an avatar of the given side (px): a rounded square, not a circle. */
    public static int avatarRadius(int sizePx) {
        return Math.round(sizePx * 0.34f);
    }

    public static int avatarRadiusDp(float sizeDp) {
        return AndroidUtilities.dp(sizeDp * 0.34f);
    }

    /* ---------------- color filter ---------------- */

    private static final byte KIND_KEEP = 0;
    private static final byte KIND_ACCENT = 1;
    private static final byte KIND_OUT = 2;

    private static byte[] kind;
    /** Outgoing bubbles are a violet-indigo gradient in both themes: everything on them is white, by role. */
    private static int[] outColor;

    private static int outRule(String name) {
        if (name.contains("Background") || name.contains("Highlight") || name.contains("Placeholder") || name.contains("Selection") || name.contains("Overlay")) {
            return name.contains("Shadow") ? 0 : 0x2EFFFFFF;
        }
        if (name.contains("Shadow")) {
            return 0x00000000;
        }
        if (name.contains("CacheSeekbar") || (name.contains("Seekbar") && !name.contains("Fill"))) {
            return 0x55FFFFFF;
        }
        if (name.contains("Time") || name.contains("Info") || name.contains("Duration") || name.contains("Views") || name.contains("Clock")
            || name.contains("Phone") || name.contains("Performer") || name.contains("Divider") || name.contains("Border") || name.contains("Scrollbar")) {
            return 0xB8FFFFFF;
        }
        if (name.contains("Loader")) {
            return 0x40FFFFFF;
        }
        return 0xFFFFFFFF;
    }
    private static int[] ovLight, ovDark;
    private static boolean[] hasLight, hasDark;
    private static volatile boolean inited;

    private static final String[] EXCLUDE = {
        "avatar_", "color_", "chat_attach", "statistic", "calls_", "voipgroup_", "premium", "stories", "code_",
        "gift", "wallpaper", "paint", "Red", "Green", "Orange", "Yellow", "Purple", "Pink", "Gold", "Cyan",
        "Violet", "Lime", "Star", "emojiStatus"
    };

    private static synchronized void init() {
        if (inited) {
            return;
        }
        final int n = Theme.colorsCount;
        final byte[] k = new byte[n];
        final int[] oc = new int[n];
        for (int i = 0; i < n; i++) {
            String name = null;
            try {
                name = ThemeColors.getStringName(i);
            } catch (Throwable ignore) {
            }
            if (name == null) {
                k[i] = KIND_KEEP;
                continue;
            }
            boolean excluded = false;
            for (String e : EXCLUDE) {
                if (name.contains(e)) {
                    excluded = true;
                    break;
                }
            }
            if (excluded) {
                k[i] = KIND_KEEP;
            } else if (name.startsWith("chat_out") || name.equals("chat_messageTextOut") || name.equals("chat_messageLinkOut")) {
                k[i] = KIND_OUT;
                oc[i] = outRule(name);
            } else {
                k[i] = KIND_ACCENT;
            }
        }
        ovLight = new int[n];
        ovDark = new int[n];
        hasLight = new boolean[n];
        hasDark = new boolean[n];

        // backgrounds
        both(Theme.key_windowBackgroundWhite, BG_LIGHT, BG_DARK);
        both(Theme.key_windowBackgroundGray, 0xFFF4F3F7, 0xFF08080B);
        both(Theme.key_actionBarDefault, BG_LIGHT, BG_DARK);
        both(Theme.key_windowBackgroundWhiteBlackText, 0xFF15141A, 0xFFF3F2F8);
        both(Theme.key_divider, 0x12000000, 0x16FFFFFF);

        // chat list
        both(Theme.key_chats_name, 0xFF15141A, 0xFFF3F2F8);
        both(Theme.key_chats_message, 0xFF86828E, 0xFF8E8B9B);
        both(Theme.key_chats_date, 0xFF9E99A6, 0xFF77748A);
        both(Theme.key_chats_unreadCounter, ACCENT_LIGHT, ACCENT_DARK);
        both(Theme.key_chats_unreadCounterMuted, 0xFFCDC8D4, 0xFF3B3947);
        both(Theme.key_chats_unreadCounterText, 0xFFFFFFFF, 0xFFFFFFFF);
        both(Theme.key_chats_onlineCircle, 0xFFB6E21E, LIME);
        both(Theme.key_chats_pinnedOverlay, 0x00000000, 0x00000000);
        both(Theme.key_chats_actionBackground, ACCENT_LIGHT, ACCENT_DARK);
        both(Theme.key_chats_actionPressedBackground, 0xFF6848F0, 0xFF8466F5);
        both(Theme.key_chats_sentCheck, ACCENT_LIGHT, ACCENT_DARK);
        both(Theme.key_chats_sentReadCheck, ACCENT_LIGHT, ACCENT_DARK);
        both(Theme.key_chats_tabletSelectedOverlay, 0x0F7B5CFF, 0x149C7DFF);

        // chat
        both(Theme.key_chat_inBubble, 0xF2EEEFF4, 0xF21F1E2A);
        both(Theme.key_chat_inBubbleSelected, 0xFFE4E2EE, 0xFF2C2A3A);
        both(Theme.key_chat_inBubbleShadow, 0x10000000, 0x00000000);
        both(Theme.key_chat_outBubble, 0xFF5E5CF0, 0xFF5E5CF0);
        both(Theme.key_chat_outBubbleSelected, 0xFF4B48D8, 0xFF4B48D8);
        both(Theme.key_chat_outBubbleShadow, 0x10000000, 0x00000000);
        both(Theme.key_chat_outBubbleGradient1, 0xFFB458F2, 0xFFB458F2);
        both(Theme.key_chat_outBubbleGradient2, 0, 0);
        both(Theme.key_chat_outBubbleGradient3, 0, 0);
        both(Theme.key_chat_outBubbleGradientAnimated, 0, 0);
        both(Theme.key_chat_messageTextIn, 0xFF15141A, 0xFFF1F0F6);
        both(Theme.key_chat_messageTextOut, 0xFFFFFFFF, 0xFFFFFFFF);
        both(Theme.key_chat_outTimeText, 0xB3FFFFFF, 0xB3FFFFFF);

        outColor = oc;
        kind = k;
        inited = true;
    }

    private static void both(int key, int light, int dark) {
        if (key < 0 || key >= ovLight.length) {
            return;
        }
        ovLight[key] = light;
        ovDark[key] = dark;
        hasLight[key] = true;
        hasDark[key] = true;
    }

    private static boolean isBuiltIn(Theme.ThemeInfo t) {
        return t.pathToFile == null || t.assetName != null;
    }

    /** Called from {@link Theme#getColor}: the Nova color for a key of the current (built-in) theme. */
    public static int filter(int key, int color) {
        if (!ENABLED) {
            return color;
        }
        if (!inited) {
            init();
        }
        final byte[] k = kind;
        if (key < 0 || k == null || key >= k.length) {
            return color;
        }
        final Theme.ThemeInfo t = Theme.getActiveTheme();
        if (t == null || !isBuiltIn(t)) {
            return color;
        }
        final boolean dark = t.isDark();
        if (dark ? hasDark[key] : hasLight[key]) {
            return dark ? ovDark[key] : ovLight[key];
        }
        final byte kk = k[key];
        if (kk == KIND_KEEP) {
            return color;
        }
        if (kk == KIND_OUT) {
            return outColor[key];
        }
        return remap(color, false);
    }

    /** Moves Telegram's blue (and, in outgoing bubbles, green) hues to Nova's violet, keeping lightness and alpha. */
    private static int remap(int color, boolean out) {
        final int a = color >>> 24;
        if (a == 0) {
            return color;
        }
        final float r = ((color >> 16) & 0xFF) / 255f;
        final float g = ((color >> 8) & 0xFF) / 255f;
        final float b = (color & 0xFF) / 255f;
        final float max = Math.max(r, Math.max(g, b));
        final float min = Math.min(r, Math.min(g, b));
        final float d = max - min;
        if (d < 0.07f) {
            return color;
        }
        final float l = (max + min) / 2f;
        final float s = d / (1f - Math.abs(2f * l - 1f));
        if (s < 0.14f) {
            return color;
        }
        float h;
        if (max == r) {
            h = 60f * (((g - b) / d) % 6f);
        } else if (max == g) {
            h = 60f * (((b - r) / d) + 2f);
        } else {
            h = 60f * (((r - g) / d) + 4f);
        }
        if (h < 0) {
            h += 360f;
        }
        final boolean blue = h >= 172f && h <= 242f;
        final boolean green = out && h >= 62f && h < 172f;
        if (!blue && !green) {
            return color;
        }
        final float nh = blue ? 256f + (h - 207f) * 0.3f : 258f + (h - 117f) * 0.15f;
        final float ns = Math.min(1f, s * (green ? 0.9f : 1.05f));
        return (a << 24) | hsl(nh, ns, l);
    }

    private static int hsl(float h, float s, float l) {
        final float c = (1f - Math.abs(2f * l - 1f)) * s;
        final float hh = ((h % 360f) + 360f) % 360f / 60f;
        final float x = c * (1f - Math.abs(hh % 2f - 1f));
        float r, g, b;
        if (hh < 1) {
            r = c; g = x; b = 0;
        } else if (hh < 2) {
            r = x; g = c; b = 0;
        } else if (hh < 3) {
            r = 0; g = c; b = x;
        } else if (hh < 4) {
            r = 0; g = x; b = c;
        } else if (hh < 5) {
            r = x; g = 0; b = c;
        } else {
            r = c; g = 0; b = x;
        }
        final float m = l - c / 2f;
        final int ri = clamp((int) ((r + m) * 255f + 0.5f));
        final int gi = clamp((int) ((g + m) * 255f + 0.5f));
        final int bi = clamp((int) ((b + m) * 255f + 0.5f));
        return (ri << 16) | (gi << 8) | bi;
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    /** Whether the chat wallpaper of a built-in theme with the default background should be Nova's. */
    public static boolean useNovaWallpaper(Theme.ThemeInfo theme, Theme.OverrideWallpaperInfo overrideWallpaper) {
        return ENABLED && theme != null && isBuiltIn(theme) && (overrideWallpaper == null || overrideWallpaper.isDefault());
    }

    public static int withAlpha(int color, float alpha) {
        final int a = Math.max(0, Math.min(255, (int) (Color.alpha(color) * alpha)));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private NovaTheme() {
    }
}
