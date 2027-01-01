/*
 * Nova: quick content shown in the expanded dock panel.
 * Part of Nova, a fork of Telegram for Android, licensed under GNU GPL v. 2 or later.
 */

package org.telegram.ui.Nova;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tlgen.*;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.MediaActivity;
import org.telegram.ui.Components.SharedMediaLayout;
import org.telegram.ui.DataSettingsActivity;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.PrivacySettingsActivity;
import org.telegram.ui.Stories.StoriesController;
import org.telegram.ui.Stories.StoriesUtilities;

import java.util.ArrayList;

/** Builds the views inside the expanded dock panel, one layout per dock item. */
final class NovaPanelContent {

    private NovaPanelContent() {
    }

    static View build(NovaDock dock, int item) {
        final Context context = dock.context;
        final ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setFillViewport(false);
        final LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(root, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        try {
            switch (item) {
                case NovaDock.ITEM_CHATS:
                    buildChats(dock, root);
                    break;
                case NovaDock.ITEM_CONTACTS:
                    buildContacts(dock, root);
                    break;
                case NovaDock.ITEM_NEWS:
                    buildNews(dock, root);
                    break;
                case NovaDock.ITEM_SETTINGS:
                    buildSettings(dock, root);
                    break;
                case NovaDock.ITEM_PROFILE:
                    buildProfile(dock, root);
                    break;
            }
        } catch (Throwable e) {
            FileLog.e(e);
            root.addView(emptyText(dock, "Nothing to show yet"));
        }
        return scroll;
    }

    /* ---------------- Chats ---------------- */

    private static void buildChats(NovaDock dock, LinearLayout root) {
        final Context context = dock.context;
        final MessagesController mc = MessagesController.getInstance(dock.currentAccount);

        // header: title + small stories in the corner
        final LinearLayout header = headerRow(dock, "Chats");
        try {
            final StoriesController sc = mc.getStoriesController();
            final ArrayList<TLGen_PeerStories> stories = sc.getDialogListStories();
            int added = 0;
            if (stories != null) {
                for (int i = 0; i < stories.size() && added < 5; i++) {
                    final TLGen_PeerStories ps = stories.get(i);
                    if (ps == null || ps.peer == null) {
                        continue;
                    }
                    final long dialogId = DialogObject.getPeerDialogId(ps.peer);
                    final TLObject obj = mc.getUserOrChat(dialogId);
                    if (obj == null) {
                        continue;
                    }
                    final FrameLayout ring = storyRing(dock, obj, 28);
                    ring.setOnClickListener(v -> {
                        dock.collapse(true);
                        try {
                            dock.fragment.getOrCreateStoryViewer().open(context, dialogId, null);
                        } catch (Throwable e) {
                            FileLog.e(e);
                        }
                    });
                    final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(AndroidUtilities.dp(32), AndroidUtilities.dp(32));
                    lp.leftMargin = added == 0 ? 0 : -AndroidUtilities.dp(8);
                    header.addView(ring, lp);
                    added++;
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        root.addView(header);

        // four folders in a row
        final ArrayList<MessagesController.DialogFilter> filters = mc.getDialogFilters();
        if (filters != null && !filters.isEmpty()) {
            final LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            final int count = Math.min(4, filters.size());
            for (int i = 0; i < count; i++) {
                final MessagesController.DialogFilter folder = filters.get(i);
                final String name = folder.isDefault() ? "All" : (folder.name == null ? "" : folder.name);
                final TextView chip = chip(dock, name);
                final int folderId = folder.id;
                chip.setOnClickListener(v -> dock.openFolder(folderId));
                final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, AndroidUtilities.dp(34), 1f);
                lp.leftMargin = i == 0 ? 0 : AndroidUtilities.dp(6);
                row.addView(chip, lp);
            }
            final LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = AndroidUtilities.dp(10);
            root.addView(row, rlp);
        }

        // pinned / top chats
        root.addView(sectionLabel(dock, "Pinned"));
        final ArrayList<Long> ids = new ArrayList<>();
        final ArrayList<TLGen_Dialog> dialogs = mc.getDialogs(0);
        if (dialogs != null) {
            for (int i = 0; i < dialogs.size() && ids.size() < 5; i++) {
                final TLGen_Dialog d = dialogs.get(i);
                if (d != null && d.pinned && !DialogObject.isFolderDialogId(d.id) && !DialogObject.isEncryptedDialog(d.id)) {
                    ids.add(d.id);
                }
            }
            for (int i = 0; i < dialogs.size() && ids.size() < 5; i++) {
                final TLGen_Dialog d = dialogs.get(i);
                if (d != null && !ids.contains(d.id) && !DialogObject.isFolderDialogId(d.id) && !DialogObject.isEncryptedDialog(d.id)) {
                    ids.add(d.id);
                }
            }
        }
        if (ids.isEmpty()) {
            root.addView(emptyText(dock, "Your chats will appear here"));
            return;
        }
        final LinearLayout avatars = new LinearLayout(context);
        avatars.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < ids.size(); i++) {
            final long dialogId = ids.get(i);
            final View cell = avatarTile(dock, dialogId, 46);
            cell.setOnClickListener(v -> dock.present(ChatActivity.of(dialogId)));
            avatars.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        for (int i = ids.size(); i < 5; i++) {
            avatars.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1f));
        }
        root.addView(avatars);
    }

    /* ---------------- Contacts ---------------- */

    private static void buildContacts(NovaDock dock, LinearLayout root) {
        final MessagesController mc = MessagesController.getInstance(dock.currentAccount);
        final long selfId = UserConfig.getInstance(dock.currentAccount).getClientUserId();
        root.addView(headerRow(dock, "Contacts"));
        root.addView(sectionLabel(dock, "Pinned"));

        final ArrayList<Long> ids = new ArrayList<>();
        try {
            final ArrayList<TLGen_TopPeer> hints = MediaDataController.getInstance(dock.currentAccount).hints;
            if (hints != null) {
                for (int i = 0; i < hints.size() && ids.size() < 6; i++) {
                    final TLGen_TopPeer tp = hints.get(i);
                    if (tp != null && tp.peer != null && tp.peer.user_id != 0 && tp.peer.user_id != selfId && !ids.contains(tp.peer.user_id)) {
                        ids.add(tp.peer.user_id);
                    }
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        if (ids.size() < 6) {
            try {
                final ArrayList<TLGen_Contact> contacts = ContactsController.getInstance(dock.currentAccount).contacts;
                if (contacts != null) {
                    for (int i = 0; i < contacts.size() && ids.size() < 6; i++) {
                        final TLGen_Contact c = contacts.get(i);
                        if (c != null && c.user_id != selfId && !ids.contains(c.user_id)) {
                            ids.add(c.user_id);
                        }
                    }
                }
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
        if (ids.isEmpty()) {
            root.addView(emptyText(dock, "No contacts yet"));
            return;
        }
        for (int i = 0; i < ids.size(); i++) {
            final long userId = ids.get(i);
            final TLGen_User user = mc.getUser(userId);
            if (user == null) {
                continue;
            }
            final View row = personRow(dock, user, UserObject.getUserName(user), null);
            row.setOnClickListener(v -> dock.present(ChatActivity.of(userId)));
            root.addView(row);
        }
    }

    /* ---------------- News ---------------- */

    private static void buildNews(NovaDock dock, LinearLayout root) {
        final MessagesController mc = MessagesController.getInstance(dock.currentAccount);
        root.addView(headerRow(dock, "News"));
        int added = 0;
        final ArrayList<TLGen_Dialog> dialogs = mc.getAllDialogs();
        if (dialogs != null) {
            for (int i = 0; i < dialogs.size() && added < 5; i++) {
                final TLGen_Dialog d = dialogs.get(i);
                if (d == null || !DialogObject.isChatDialog(d.id) || DialogObject.isFolderDialogId(d.id)) {
                    continue;
                }
                final TLGen_Chat chat = mc.getChat(-d.id);
                if (chat == null || !ChatObject.isChannelAndNotMegaGroup(chat)) {
                    continue;
                }
                CharSequence snippet = null;
                try {
                    final ArrayList<MessageObject> msgs = mc.dialogMessage.get(d.id);
                    if (msgs != null && !msgs.isEmpty() && msgs.get(0) != null) {
                        snippet = msgs.get(0).messageText;
                    }
                } catch (Throwable e) {
                    FileLog.e(e);
                }
                final long dialogId = d.id;
                final View row = personRow(dock, chat, chat.title, snippet);
                row.setOnClickListener(v -> dock.present(ChatActivity.of(dialogId)));
                root.addView(row);
                added++;
            }
        }
        if (added == 0) {
            root.addView(emptyText(dock, "Posts from your channels will appear here"));
        }
    }

    /* ---------------- Settings ---------------- */

    private static void buildSettings(NovaDock dock, LinearLayout root) {
        root.addView(headerRow(dock, "Settings"));
        final long selfId = UserConfig.getInstance(dock.currentAccount).getClientUserId();
        root.addView(settingsRow(dock, R.drawable.msg_archive, "Archived Chats", () -> {
            final Bundle args = new Bundle();
            args.putInt("folderId", 1);
            dock.present(new DialogsActivity(args));
        }));
        root.addView(settingsRow(dock, R.drawable.msg_saved, "Saved Messages", () -> dock.present(ChatActivity.of(selfId))));
        root.addView(settingsRow(dock, R.drawable.msg_secret, "Privacy & Security", () -> dock.present(new PrivacySettingsActivity())));
        root.addView(settingsRow(dock, R.drawable.msg2_data, "Data and Storage", () -> dock.present(new DataSettingsActivity())));
    }

    /* ---------------- Profile ---------------- */

    private static void buildProfile(NovaDock dock, LinearLayout root) {
        final Context context = dock.context;
        final long selfId = UserConfig.getInstance(dock.currentAccount).getClientUserId();
        final TLGen_User me = UserConfig.getInstance(dock.currentAccount).getCurrentUser();
        if (me != null) {
            final View row = personRow(dock, me, UserObject.getUserName(me), "Your archived stories");
            row.setOnClickListener(v -> openStoriesArchive(dock, selfId));
            root.addView(row);
        } else {
            root.addView(headerRow(dock, "Profile"));
        }

        StoriesController.StoriesList list = null;
        try {
            list = MessagesController.getInstance(dock.currentAccount).getStoriesController().getStoriesList(selfId, StoriesController.StoriesList.TYPE_ARCHIVE);
        } catch (Throwable e) {
            FileLog.e(e);
        }
        final ArrayList<MessageObject> items = new ArrayList<>();
        if (list != null) {
            if (list.messageObjects.isEmpty()) {
                try {
                    list.load(false, 20);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
            for (int i = 0; i < list.messageObjects.size() && items.size() < 20; i++) {
                final MessageObject mo = list.messageObjects.get(i);
                if (mo != null && mo.storyItem != null) {
                    items.add(mo);
                }
            }
        }
        if (items.isEmpty()) {
            root.addView(emptyText(dock, "No archived stories yet"));
            root.addView(settingsRow(dock, R.drawable.msg_stories_archive, "Open stories archive", () -> openStoriesArchive(dock, selfId)));
            return;
        }
        final HorizontalScrollView hs = new HorizontalScrollView(context);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        final LinearLayout cards = new LinearLayout(context);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(cards, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final StoriesController.StoriesList storiesList = list;
        for (int i = 0; i < items.size(); i++) {
            final MessageObject mo = items.get(i);
            final BackupImageView card = new BackupImageView(context);
            card.setRoundRadius(AndroidUtilities.dp(14));
            try {
                StoriesUtilities.setImage(card.getImageReceiver(), mo.storyItem);
            } catch (Throwable e) {
                FileLog.e(e);
            }
            final GradientDrawable placeholder = new GradientDrawable();
            placeholder.setCornerRadius(AndroidUtilities.dp(14));
            placeholder.setColor(dock.isDark() ? 0x22FFFFFF : 0x14000000);
            card.setBackground(placeholder);
            final int storyId = mo.getId();
            card.setOnClickListener(v -> {
                dock.collapse(true);
                try {
                    dock.fragment.getOrCreateStoryViewer().open(context, storyId, storiesList, null);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            });
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(AndroidUtilities.dp(78), AndroidUtilities.dp(124));
            lp.rightMargin = AndroidUtilities.dp(8);
            cards.addView(card, lp);
        }
        final LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = AndroidUtilities.dp(8);
        root.addView(hs, hlp);
    }

    private static void openStoriesArchive(NovaDock dock, long selfId) {
        final Bundle args = new Bundle();
        args.putLong("dialog_id", selfId);
        args.putInt("type", MediaActivity.TYPE_STORIES);
        args.putInt("start_from", SharedMediaLayout.TAB_ARCHIVED_STORIES);
        dock.present(new MediaActivity(args, null));
    }

    /* ---------------- building blocks ---------------- */

    private static LinearLayout headerRow(NovaDock dock, String title) {
        final LinearLayout row = new LinearLayout(dock.context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final TextView tv = new TextView(dock.context);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 19);
        tv.setTypeface(AndroidUtilities.bold());
        tv.setTextColor(dock.textColor());
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setMinimumHeight(AndroidUtilities.dp(36));
        return row;
    }

    private static TextView sectionLabel(NovaDock dock, String text) {
        final TextView tv = new TextView(dock.context);
        tv.setText(text.toUpperCase());
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        tv.setLetterSpacing(0.06f);
        tv.setTypeface(AndroidUtilities.bold());
        tv.setTextColor(dock.secondaryTextColor());
        tv.setPadding(AndroidUtilities.dp(2), AndroidUtilities.dp(12), 0, AndroidUtilities.dp(6));
        return tv;
    }

    private static TextView emptyText(NovaDock dock, String text) {
        final TextView tv = new TextView(dock.context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        tv.setTextColor(dock.secondaryTextColor());
        tv.setPadding(AndroidUtilities.dp(2), AndroidUtilities.dp(10), 0, AndroidUtilities.dp(10));
        return tv;
    }

    private static TextView chip(NovaDock dock, String text) {
        final TextView tv = new TextView(dock.context);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        tv.setTypeface(AndroidUtilities.bold());
        tv.setTextColor(dock.accentColor());
        tv.setPadding(AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8), 0);
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(17));
        bg.setColor(dock.isDark() ? 0x1AFFFFFF : ColorUtils.setAlphaComponent(dock.accentColor(), 24));
        bg.setStroke(AndroidUtilities.dp(1), dock.isDark() ? 0x26FFFFFF : 0x99FFFFFF);
        tv.setBackground(bg);
        return tv;
    }

    private static Drawable rowSelector(NovaDock dock) {
        final GradientDrawable pressed = new GradientDrawable();
        pressed.setCornerRadius(AndroidUtilities.dp(14));
        pressed.setColor(dock.isDark() ? 0x14FFFFFF : 0x0F000000);
        final android.graphics.drawable.StateListDrawable sld = new android.graphics.drawable.StateListDrawable();
        sld.addState(new int[]{android.R.attr.state_pressed}, pressed);
        return sld;
    }

    private static BackupImageView avatar(NovaDock dock, TLObject obj, int sizeDp, long dialogId) {
        final BackupImageView iv = new BackupImageView(dock.context);
        iv.setRoundRadius(AndroidUtilities.dp(sizeDp / 2f));
        final AvatarDrawable ad = new AvatarDrawable();
        final long selfId = UserConfig.getInstance(dock.currentAccount).getClientUserId();
        if (dialogId != 0 && dialogId == selfId) {
            ad.setAvatarType(AvatarDrawable.AVATAR_TYPE_SAVED);
            iv.setImageDrawable(ad);
        } else if (obj != null) {
            ad.setInfo(dock.currentAccount, obj);
            iv.setForUserOrChat(obj, ad);
        } else {
            iv.setImageDrawable(ad);
        }
        return iv;
    }

    private static FrameLayout storyRing(NovaDock dock, TLObject obj, int sizeDp) {
        final FrameLayout ring = new FrameLayout(dock.context) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF r = new RectF();

            @Override
            protected void dispatchDraw(Canvas canvas) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(AndroidUtilities.dp(1.6f));
                p.setShader(new android.graphics.SweepGradient(getWidth() / 2f, getHeight() / 2f, new int[]{NovaGlass.BLUE, NovaGlass.VIOLET, 0xFF5AD1FF, NovaGlass.BLUE}, null));
                r.set(AndroidUtilities.dp(1), AndroidUtilities.dp(1), getWidth() - AndroidUtilities.dp(1), getHeight() - AndroidUtilities.dp(1));
                canvas.drawOval(r, p);
                super.dispatchDraw(canvas);
            }
        };
        ring.setWillNotDraw(false);
        final BackupImageView iv = avatar(dock, obj, sizeDp - 4, 0);
        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(AndroidUtilities.dp(sizeDp - 4), AndroidUtilities.dp(sizeDp - 4), Gravity.CENTER);
        ring.addView(iv, lp);
        return ring;
    }

    private static String dialogName(NovaDock dock, long dialogId, TLObject obj) {
        final long selfId = UserConfig.getInstance(dock.currentAccount).getClientUserId();
        if (dialogId == selfId) {
            return "Saved";
        }
        if (obj instanceof TLGen_User) {
            return UserObject.getFirstName((TLGen_User) obj);
        } else if (obj instanceof TLGen_Chat) {
            return ((TLGen_Chat) obj).title;
        }
        return "";
    }

    private static View avatarTile(NovaDock dock, long dialogId, int sizeDp) {
        final MessagesController mc = MessagesController.getInstance(dock.currentAccount);
        final TLObject obj = mc.getUserOrChat(dialogId);
        final LinearLayout cell = new LinearLayout(dock.context);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(0, AndroidUtilities.dp(4), 0, AndroidUtilities.dp(4));
        cell.setBackground(rowSelector(dock));
        cell.addView(avatar(dock, obj, sizeDp, dialogId), new LinearLayout.LayoutParams(AndroidUtilities.dp(sizeDp), AndroidUtilities.dp(sizeDp)));
        final TextView name = new TextView(dock.context);
        name.setText(dialogName(dock, dialogId, obj));
        name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11.5f);
        name.setTextColor(dock.textColor());
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = AndroidUtilities.dp(5);
        lp.leftMargin = AndroidUtilities.dp(2);
        lp.rightMargin = AndroidUtilities.dp(2);
        cell.addView(name, lp);
        return cell;
    }

    private static View personRow(NovaDock dock, TLObject obj, CharSequence title, CharSequence subtitle) {
        final LinearLayout row = new LinearLayout(dock.context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(AndroidUtilities.dp(4), AndroidUtilities.dp(6), AndroidUtilities.dp(4), AndroidUtilities.dp(6));
        row.setBackground(rowSelector(dock));
        row.addView(avatar(dock, obj, 38, 0), new LinearLayout.LayoutParams(AndroidUtilities.dp(38), AndroidUtilities.dp(38)));
        final LinearLayout texts = new LinearLayout(dock.context);
        texts.setOrientation(LinearLayout.VERTICAL);
        final TextView t = new TextView(dock.context);
        t.setText(title == null ? "" : title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        t.setTypeface(AndroidUtilities.bold());
        t.setTextColor(dock.textColor());
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(t);
        if (!TextUtils.isEmpty(subtitle)) {
            final TextView s = new TextView(dock.context);
            s.setText(subtitle.toString().replace('\n', ' '));
            s.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            s.setTextColor(dock.secondaryTextColor());
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(s);
        }
        final LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = AndroidUtilities.dp(12);
        row.addView(texts, tlp);
        return row;
    }

    private static View settingsRow(NovaDock dock, int iconRes, String text, Runnable onClick) {
        final LinearLayout row = new LinearLayout(dock.context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(AndroidUtilities.dp(4), AndroidUtilities.dp(6), AndroidUtilities.dp(4), AndroidUtilities.dp(6));
        row.setBackground(rowSelector(dock));
        row.setMinimumHeight(AndroidUtilities.dp(50));

        final FrameLayout iconBox = new FrameLayout(dock.context);
        final GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(dock.isDark() ? 0x1FFFFFFF : ColorUtils.setAlphaComponent(dock.accentColor(), 26));
        circle.setStroke(AndroidUtilities.dp(1), dock.isDark() ? 0x22FFFFFF : 0xAAFFFFFF);
        iconBox.setBackground(circle);
        final ImageView icon = new ImageView(dock.context);
        final Drawable d = ContextCompat.getDrawable(dock.context, iconRes);
        if (d != null) {
            final Drawable m = d.mutate();
            m.setColorFilter(new PorterDuffColorFilter(dock.accentColor(), PorterDuff.Mode.SRC_IN));
            icon.setImageDrawable(m);
        }
        icon.setScaleType(ImageView.ScaleType.CENTER);
        iconBox.addView(icon, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        row.addView(iconBox, new LinearLayout.LayoutParams(AndroidUtilities.dp(38), AndroidUtilities.dp(38)));

        final TextView tv = new TextView(dock.context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        tv.setTextColor(dock.textColor());
        tv.setSingleLine(true);
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = AndroidUtilities.dp(14);
        row.addView(tv, lp);
        row.setOnClickListener(v -> onClick.run());
        return row;
    }
}
