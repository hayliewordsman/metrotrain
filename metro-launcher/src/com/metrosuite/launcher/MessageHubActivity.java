package com.metrosuite.launcher;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Windows Phone 8 / Metro Messaging Hub for Android 4.2.2 (API 17).
 * - Pivot 0: Captured Notifications (via 4.2.2 AccessibilityService) with inline SMS/Quick Reply & PendingIntent actions
 * - Pivot 1: Native SMS Threads with full Metro speech-bubble conversation view & direct inline SMS reply
 * - Pivot 2: Compose new SMS message
 */
public class MessageHubActivity extends Activity {

    private static final int TAB_NOTIFICATIONS = 0;
    private static final int TAB_SMS = 1;
    private static final int TAB_COMPOSE = 2;

    private int currentTab = TAB_NOTIFICATIONS;
    private String expandedNotifId = null;
    private String openSmsAddress = null;
    private String openSmsName = null;

    private LinearLayout rootLayout;
    private LinearLayout contentContainer;
    private TextView tabNotif, tabSms, tabCompose;
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("MMM d, HH:mm", Locale.getDefault());

    private final BroadcastReceiver updateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            renderContent();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildChrome();
        renderContent();
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter();
        filter.addAction(NotificationStore.ACTION_NOTIFICATIONS_UPDATED);
        filter.addAction(LauncherThemeReceiver.ACTION_LOCAL_REFRESH);
        registerReceiver(updateReceiver, filter);
        buildChrome();
        renderContent();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            unregisterReceiver(updateReceiver);
        } catch (Throwable ignored) {}
    }

    @Override
    public void onBackPressed() {
        if (openSmsAddress != null) {
            openSmsAddress = null;
            openSmsName = null;
            renderContent();
            return;
        }
        super.onBackPressed();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void buildChrome() {
        int bg = MetroTheme.getBackgroundColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);

        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setBackgroundColor(bg);
        rootLayout.setPadding(dp(18), dp(14), dp(18), dp(12));

        // Top bar: WP8 small uppercase header + back/clear controls
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);

        TextView appHeader = makeText("MESSAGE HUB", 13, accent);
        LinearLayout.LayoutParams ahLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        appHeader.setLayoutParams(ahLp);
        topBar.addView(appHeader);

        TextView closeBtn = makeText("close", 15, MetroTheme.getSecondaryTextColor(this));
        closeBtn.setPadding(dp(12), dp(4), dp(4), dp(4));
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        topBar.addView(closeBtn);
        rootLayout.addView(topBar);

        // WP8 Pivot Tabs
        LinearLayout pivotRow = new LinearLayout(this);
        pivotRow.setOrientation(LinearLayout.HORIZONTAL);
        pivotRow.setPadding(0, dp(4), 0, dp(12));

        tabNotif = makePivotTab("notifications", TAB_NOTIFICATIONS);
        tabSms = makePivotTab("sms threads", TAB_SMS);
        tabCompose = makePivotTab("compose", TAB_COMPOSE);
        pivotRow.addView(tabNotif);
        pivotRow.addView(tabSms);
        pivotRow.addView(tabCompose);
        rootLayout.addView(pivotRow);

        contentContainer = new LinearLayout(this);
        contentContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        rootLayout.addView(contentContainer);

        setContentView(rootLayout);
        updatePivotStyles();
    }

    private TextView makePivotTab(String title, final int index) {
        TextView tv = makeText(title, 26, MetroTheme.getSecondaryTextColor(this));
        tv.setPadding(0, 0, dp(22), dp(4));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                currentTab = index;
                openSmsAddress = null;
                openSmsName = null;
                updatePivotStyles();
                renderContent();
            }
        });
        return tv;
    }

    private void updatePivotStyles() {
        int active = MetroTheme.getPrimaryTextColor(this);
        int inactive = MetroTheme.withAlpha(active, 95);
        tabNotif.setTextColor(currentTab == TAB_NOTIFICATIONS ? active : inactive);
        tabSms.setTextColor(currentTab == TAB_SMS ? active : inactive);
        tabCompose.setTextColor(currentTab == TAB_COMPOSE ? active : inactive);
    }

    private void renderContent() {
        if (contentContainer == null) return;
        contentContainer.removeAllViews();
        if (openSmsAddress != null) {
            renderSmsConversation(openSmsAddress, openSmsName);
            return;
        }
        if (currentTab == TAB_NOTIFICATIONS) {
            renderNotificationsTab();
        } else if (currentTab == TAB_SMS) {
            renderSmsThreadsTab();
        } else {
            renderComposeTab();
        }
    }

    private void renderNotificationsTab() {
        int accent = MetroTheme.getAccentColor(this);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        contentContainer.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 4.2.2 Accessibility Service prompt banner if not enabled
        if (!MetroNotificationService.isServiceEnabled(this)) {
            LinearLayout banner = new LinearLayout(this);
            banner.setOrientation(LinearLayout.VERTICAL);
            banner.setBackgroundColor(accent);
            banner.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.bottomMargin = dp(14);
            banner.setLayoutParams(blp);

            int onAccent = MetroTheme.contrastTextColor(accent);
            banner.addView(makeText("Enable Notification Capture (Android 4.2.2)", 17, onAccent));
            TextView desc = makeText(
                    "Android 4.2.2 uses an Accessibility Service to feed app notifications into the Message Hub. Tap here to enable 'Metro Message Hub Notifications'.",
                    13, MetroTheme.withAlpha(onAccent, 220));
            desc.setPadding(0, dp(4), 0, 0);
            banner.addView(desc);

            banner.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    } catch (Throwable t) {
                        Toast.makeText(MessageHubActivity.this, "Open Android Settings -> Accessibility", Toast.LENGTH_LONG).show();
                    }
                }
            });
            list.addView(banner);
        }

        List<NotificationStore.CapturedNotification> items = NotificationStore.getNotifications(this);
        if (!items.isEmpty()) {
            LinearLayout bar = new LinearLayout(this);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setPadding(0, 0, 0, dp(8));
            TextView countTv = makeText(items.size() + " captured notifications", 13, fgSub);
            countTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            bar.addView(countTv);

            TextView clearBtn = makeText("clear all", 14, accent);
            clearBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    NotificationStore.clearAll(MessageHubActivity.this);
                    renderContent();
                }
            });
            bar.addView(clearBtn);
            list.addView(bar);
        }

        if (items.isEmpty()) {
            TextView empty = makeText(
                    "No notifications captured yet.\nIncoming notifications from messaging, email, and other apps will appear here automatically.",
                    16, fgSub);
            empty.setPadding(0, dp(24), 0, 0);
            list.addView(empty);
            return;
        }

        for (final NotificationStore.CapturedNotification n : items) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundColor(surface);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.bottomMargin = dp(10);
            card.setLayoutParams(clp);

            // Accent left stripe for unread notifications
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);

            View stripe = new View(this);
            stripe.setBackgroundColor(n.read ? MetroTheme.getDividerColor(this) : accent);
            stripe.setLayoutParams(new LinearLayout.LayoutParams(dp(5), ViewGroup.LayoutParams.MATCH_PARENT));
            row.addView(stripe);

            LinearLayout bodyCol = new LinearLayout(this);
            bodyCol.setOrientation(LinearLayout.VERTICAL);
            bodyCol.setPadding(dp(12), dp(10), dp(12), dp(10));
            bodyCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout headerRow = new LinearLayout(this);
            headerRow.setOrientation(LinearLayout.HORIZONTAL);
            TextView appTv = makeText(n.appName.toUpperCase(Locale.getDefault()), 11, accent);
            appTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            headerRow.addView(appTv);
            headerRow.addView(makeText(timeFmt.format(new Date(n.timestamp)), 11, fgSub));
            bodyCol.addView(headerRow);

            TextView titleTv = makeText(n.title, 18, fg);
            titleTv.setPadding(0, dp(2), 0, dp(2));
            bodyCol.addView(titleTv);

            if (n.text != null && n.text.length() > 0) {
                bodyCol.addView(makeText(n.text, 14, fgSub));
            }

            row.addView(bodyCol);
            card.addView(row);

            final boolean isExpanded = n.id.equals(expandedNotifId);
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    NotificationStore.markRead(MessageHubActivity.this, n.id);
                    expandedNotifId = isExpanded ? null : n.id;
                    renderContent();
                }
            });

            if (isExpanded) {
                card.addView(buildNotificationReplyDrawer(n));
            }

            list.addView(card);
        }
    }

    private View buildNotificationReplyDrawer(final NotificationStore.CapturedNotification n) {
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int elevated = MetroTheme.getElevatedSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);

        LinearLayout drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setBackgroundColor(elevated);
        drawer.setPadding(dp(14), dp(10), dp(14), dp(12));

        final boolean isDirectSms = n.packageName != null && n.packageName.startsWith("sms:");
        final String smsTarget = isDirectSms ? n.packageName.substring(4) : null;
        final boolean isMetroGram = n.packageName != null && n.packageName.startsWith("metrogram:");
        final long mgChatId = isMetroGram ? parseLongSafe(n.packageName.substring(10)) : 0L;
        final boolean isReplyable = isDirectSms || isMetroGram || isMessagingNotification(n);

        final EditText replyBox;
        if (isReplyable) {
            replyBox = new EditText(this);
            replyBox.setHint(isDirectSms ? "Type inline SMS reply..."
                    : (isMetroGram ? "Type inline Telegram reply..." : "Type quick reply (copied & opens thread)..."));
            replyBox.setTextColor(fg);
            replyBox.setHintTextColor(MetroTheme.getSecondaryTextColor(this));
            replyBox.setTypeface(MetroFonts.light(this));
            replyBox.setBackgroundColor(MetroTheme.getBackgroundColor(this));
            replyBox.setPadding(dp(10), dp(8), dp(10), dp(8));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(8);
            replyBox.setLayoutParams(rlp);
            drawer.addView(replyBox);
        } else {
            replyBox = null;
        }

        LinearLayout actionsRow = new LinearLayout(this);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);

        // Primary Action Button
        String primaryLabel = isDirectSms ? "send sms"
                : (isMetroGram ? "send telegram" : (isReplyable ? "open & reply" : "open app"));
        TextView sendBtn = makeMetroButton(primaryLabel, accent, onAccent);
        sendBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String text = replyBox != null ? replyBox.getText().toString().trim() : "";
                if (isMetroGram && mgChatId != 0L) {
                    if (text.length() == 0) {
                        Toast.makeText(MessageHubActivity.this, "Enter a reply first", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Intent ri = new Intent(MetroGramHubReceiver.ACTION_SEND_REPLY);
                    ri.putExtra("chat_id", mgChatId);
                    ri.putExtra("text", text);
                    sendBroadcast(ri);
                    Toast.makeText(MessageHubActivity.this, "Telegram reply sent via MetroGram", Toast.LENGTH_SHORT).show();
                    replyBox.setText("");
                    expandedNotifId = null;
                    renderContent();
                    return;
                }
                if (isDirectSms && smsTarget != null) {
                    if (text.length() == 0) {
                        Toast.makeText(MessageHubActivity.this, "Enter a reply first", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    boolean ok = NotificationStore.sendSmsReply(MessageHubActivity.this, smsTarget, text);
                    Toast.makeText(MessageHubActivity.this, ok ? "SMS sent" : "Could not send SMS", Toast.LENGTH_SHORT).show();
                    if (ok) {
                        replyBox.setText("");
                        expandedNotifId = null;
                        renderContent();
                    }
                    return;
                }
                if (text.length() > 0) {
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("MetroReply", text));
                    }
                    Toast.makeText(MessageHubActivity.this, "Reply copied — paste in thread", Toast.LENGTH_SHORT).show();
                }
                if (n.contentIntent != null) {
                    try {
                        n.contentIntent.send();
                        return;
                    } catch (Throwable ignored) {}
                }
                // Fallback: launch source package
                try {
                    Intent launch = getPackageManager().getLaunchIntentForPackage(n.packageName);
                    if (launch != null) {
                        startActivity(launch);
                    } else {
                        Toast.makeText(MessageHubActivity.this, "Unable to open source app", Toast.LENGTH_SHORT).show();
                    }
                } catch (Throwable ignored) {}
            }
        });
        actionsRow.addView(sendBtn);

        // Captured Jelly Bean notification actions (e.g. Reply / Mark Read)
        if (n.actions != null) {
            for (final NotificationStore.ActionItem act : n.actions) {
                View gap = new View(this);
                gap.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
                actionsRow.addView(gap);
                TextView ab = makeMetroButton(act.title.toLowerCase(Locale.getDefault()),
                        MetroTheme.getSurfaceColor(this), fg);
                ab.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        try {
                            act.intent.send();
                        } catch (Throwable ignored) {}
                    }
                });
                actionsRow.addView(ab);
            }
        }

        View gap = new View(this);
        gap.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        actionsRow.addView(gap);

        TextView dismissBtn = makeMetroButton("dismiss", MetroTheme.getSurfaceColor(this), fg);
        dismissBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                NotificationStore.dismiss(MessageHubActivity.this, n.id);
                expandedNotifId = null;
                renderContent();
            }
        });
        actionsRow.addView(dismissBtn);

        drawer.addView(actionsRow);
        return drawer;
    }

    private boolean isMessagingNotification(NotificationStore.CapturedNotification n) {
        if (n == null) return false;
        if (n.actions != null && !n.actions.isEmpty()) return true;
        String pkg = n.packageName != null ? n.packageName.toLowerCase(Locale.US) : "";
        String[] keywords = new String[] {
            "mms", "sms", "messaging", "messenger", "whatsapp", "telegram", "thunder",
            "discord", "signal", "slack", "skype", "viber", "line", "wechat", "talk",
            "hangout", "chat", "mail", "gmail", "email", "inbox", "k9", "element",
            "matrix", "irc", "twitter", "bluesky", "mastodon", "reddit", "snapchat",
            "instagram", "facebook", "orca", "kik", "bbm", "aim", "icq", "xmpp"
        };
        for (String kw : keywords) {
            if (pkg.contains(kw)) return true;
        }
        return false;
    }

    private void renderSmsThreadsTab() {
        int accent = MetroTheme.getAccentColor(this);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        contentContainer.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        List<NotificationStore.SmsThreadSummary> threads = NotificationStore.loadSmsThreads(this);
        if (threads.isEmpty()) {
            TextView empty = makeText(
                    "No SMS conversations found on this device.\nUse the 'notifications' tab for messaging apps or 'compose' to send an SMS.",
                    16, fgSub);
            empty.setPadding(0, dp(24), 0, 0);
            list.addView(empty);
            return;
        }

        for (final NotificationStore.SmsThreadSummary t : threads) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setBackgroundColor(surface);
            item.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            item.setLayoutParams(lp);

            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            TextView nameTv = makeText(t.displayName, 20, t.unreadCount > 0 ? accent : fg);
            nameTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(nameTv);
            if (t.date > 0) {
                head.addView(makeText(timeFmt.format(new Date(t.date)), 12, fgSub));
            }
            item.addView(head);

            TextView snip = makeText(t.snippet, 14, fgSub);
            snip.setMaxLines(2);
            snip.setPadding(0, dp(4), 0, 0);
            item.addView(snip);

            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openSmsAddress = t.address;
                    openSmsName = t.displayName;
                    renderContent();
                }
            });
            list.addView(item);
        }
    }

    private void renderSmsConversation(final String address, final String displayName) {
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);

        // Thread Header
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, 0, 0, dp(10));

        TextView back = makeText("< back", 16, accent);
        back.setPadding(0, dp(4), dp(16), dp(4));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSmsAddress = null;
                openSmsName = null;
                renderContent();
            }
        });
        head.addView(back);
        head.addView(makeText(displayName != null ? displayName : address, 22, fg));
        contentContainer.addView(head);

        final ScrollView scroll = new ScrollView(this);
        LinearLayout msgList = new LinearLayout(this);
        msgList.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(msgList);
        contentContainer.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        List<NotificationStore.SmsMessageItem> msgs = NotificationStore.loadSmsMessagesForAddress(this, address);
        for (NotificationStore.SmsMessageItem m : msgs) {
            LinearLayout bubbleWrap = new LinearLayout(this);
            bubbleWrap.setOrientation(LinearLayout.VERTICAL);
            bubbleWrap.setGravity(m.incoming ? Gravity.LEFT : Gravity.RIGHT);
            LinearLayout.LayoutParams bwLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bwLp.bottomMargin = dp(8);
            bubbleWrap.setLayoutParams(bwLp);

            LinearLayout bubble = new LinearLayout(this);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setBackgroundColor(m.incoming ? accent : surface);
            bubble.setPadding(dp(12), dp(8), dp(12), dp(8));
            bubble.addView(makeText(m.body, 16, m.incoming ? onAccent : fg));
            bubble.addView(makeText(timeFmt.format(new Date(m.date)), 11,
                    m.incoming ? MetroTheme.withAlpha(onAccent, 200) : fgSub));
            bubbleWrap.addView(bubble);
            msgList.addView(bubbleWrap);
        }

        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.fullScroll(View.FOCUS_DOWN);
            }
        });

        // Inline Metro Reply Bar
        LinearLayout replyBar = new LinearLayout(this);
        replyBar.setOrientation(LinearLayout.HORIZONTAL);
        replyBar.setPadding(0, dp(8), 0, 0);

        final EditText input = new EditText(this);
        input.setHint("type a reply");
        input.setTextColor(fg);
        input.setHintTextColor(fgSub);
        input.setTypeface(MetroFonts.light(this));
        input.setBackgroundColor(surface);
        input.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.rightMargin = dp(8);
        input.setLayoutParams(ilp);
        replyBar.addView(input);

        TextView send = makeMetroButton("send", accent, onAccent);
        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String text = input.getText().toString().trim();
                if (text.length() == 0) return;
                boolean ok = NotificationStore.sendSmsReply(MessageHubActivity.this, address, text);
                if (ok) {
                    input.setText("");
                    renderContent();
                } else {
                    Toast.makeText(MessageHubActivity.this, "Unable to send SMS on this device", Toast.LENGTH_SHORT).show();
                }
            }
        });
        replyBar.addView(send);
        contentContainer.addView(replyBar);
    }

    private void renderComposeTab() {
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);

        form.addView(makeText("TO (PHONE NUMBER)", 12, fgSub));
        final EditText toInput = new EditText(this);
        toInput.setHint("+1 555 0100");
        toInput.setTextColor(fg);
        toInput.setHintTextColor(fgSub);
        toInput.setTypeface(MetroFonts.light(this));
        toInput.setBackgroundColor(surface);
        toInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(6);
        tlp.bottomMargin = dp(16);
        toInput.setLayoutParams(tlp);
        form.addView(toInput);

        form.addView(makeText("MESSAGE", 12, fgSub));
        final EditText bodyInput = new EditText(this);
        bodyInput.setHint("Write your message...");
        bodyInput.setMinLines(4);
        bodyInput.setGravity(Gravity.TOP | Gravity.LEFT);
        bodyInput.setTextColor(fg);
        bodyInput.setHintTextColor(fgSub);
        bodyInput.setTypeface(MetroFonts.light(this));
        bodyInput.setBackgroundColor(surface);
        bodyInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(6);
        blp.bottomMargin = dp(16);
        bodyInput.setLayoutParams(blp);
        form.addView(bodyInput);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView sendSmsBtn = makeMetroButton("send sms", accent, onAccent);
        sendSmsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String to = toInput.getText().toString().trim();
                String body = bodyInput.getText().toString().trim();
                if (to.length() == 0 || body.length() == 0) {
                    Toast.makeText(MessageHubActivity.this, "Enter recipient and message", Toast.LENGTH_SHORT).show();
                    return;
                }
                boolean ok = NotificationStore.sendSmsReply(MessageHubActivity.this, to, body);
                Toast.makeText(MessageHubActivity.this, ok ? "SMS sent" : "SMS failed (check cellular/SIM)", Toast.LENGTH_SHORT).show();
                if (ok) {
                    bodyInput.setText("");
                    openSmsAddress = to;
                    openSmsName = NotificationStore.lookupContactName(MessageHubActivity.this, to);
                    currentTab = TAB_SMS;
                    updatePivotStyles();
                    renderContent();
                }
            }
        });
        btnRow.addView(sendSmsBtn);

        View gap = new View(this);
        gap.setLayoutParams(new LinearLayout.LayoutParams(dp(10), 1));
        btnRow.addView(gap);

        TextView sendOtherBtn = makeMetroButton("share via app", surface, fg);
        sendOtherBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String to = toInput.getText().toString().trim();
                String body = bodyInput.getText().toString().trim();
                Intent share = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + to));
                share.putExtra("sms_body", body);
                try {
                    startActivity(Intent.createChooser(share, "Send message with"));
                } catch (Throwable t) {
                    Intent fallback = new Intent(Intent.ACTION_SEND);
                    fallback.setType("text/plain");
                    fallback.putExtra(Intent.EXTRA_TEXT, body);
                    startActivity(Intent.createChooser(fallback, "Share message"));
                }
            }
        });
        btnRow.addView(sendOtherBtn);

        form.addView(btnRow);
        contentContainer.addView(form);
    }

    private TextView makeText(String text, int sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(MetroFonts.light(this));
        return tv;
    }

    private TextView makeMetroButton(String text, int bg, int fg) {
        TextView btn = makeText(text, 16, fg);
        btn.setBackgroundColor(bg);
        btn.setPadding(dp(16), dp(10), dp(16), dp(10));
        btn.setGravity(Gravity.CENTER);
        return btn;
    }

    private long parseLongSafe(String s) {
        try { return Long.parseLong(s.trim()); } catch (Throwable t) { return 0L; }
    }
}
