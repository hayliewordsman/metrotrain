package com.metrosuite.metrogram;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaScannerConnection;
import android.os.Bundle;
import android.os.Environment;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * MetroGram — Lightweight Path B Telegram Client for Android 4.2.2 (API 17).
 * Portrait: Windows Phone 8 Messaging Pivot (chats | groups | channels | contacts) + Conversation.
 * Landscape: Windows 8 Two-Pane Master-Detail Split View.
 * Powered by native TDLib 1.8.71 (libtdjson.so) with statically linked OpenSSL.
 */
public class MetroGramActivity extends Activity implements TdBridge.Listener {

    private static final int REQ_PICK_PHOTO = 801;

    private static final int PIVOT_CHATS    = 0;
    private static final int PIVOT_GROUPS   = 1;
    private static final int PIVOT_CHANNELS = 2;
    private static final int PIVOT_CONTACTS = 3;

    private TdBridge td;
    private int activePivot = PIVOT_CHATS;
    private long selectedChatId = 0L;
    private boolean portraitInChat = false;
    private String searchQuery = "";
    private long replyToMsgId = 0L;
    private String replyPreview = "";

    private LinearLayout chatListContainer;
    private LinearLayout msgFeedContainer;
    private ScrollView msgScroll;
    private EditText msgInput;
    private TextView connStatusTv;
    private TextView replyBannerTv;

    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("MMM d", Locale.getDefault());
    private final LruCache<String, Bitmap> bmpCache = new LruCache<String, Bitmap>(48);

    private final BroadcastReceiver themeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            rebuildUi();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        td = TdBridge.getInstance(this);
        td.addListener(this);
        td.ensureStarted();
        startService(new Intent(this, MetroGramService.class));
        registerReceiver(themeReceiver, new IntentFilter(MetroGramThemeReceiver.ACTION_GRAM_REFRESH));

        handleLaunchIntent(getIntent());
        rebuildUi();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleLaunchIntent(intent);
        rebuildUi();
    }

    private void handleLaunchIntent(Intent intent) {
        if (intent != null && intent.hasExtra(MetroGramService.EXTRA_CHAT_ID)) {
            long cid = intent.getLongExtra(MetroGramService.EXTRA_CHAT_ID, 0L);
            if (cid != 0L) {
                openChat(cid);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (selectedChatId != 0L && (isLandscape() || portraitInChat)) {
            td.setActiveChatId(selectedChatId);
        }
        rebuildUi();
    }

    @Override
    protected void onPause() {
        super.onPause();
        td.setActiveChatId(0L);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        td.removeListener(this);
        try { unregisterReceiver(themeReceiver); } catch (Throwable ignored) {}
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        rebuildUi();
    }

    @Override
    public void onBackPressed() {
        if (!isLandscape() && portraitInChat) {
            if (selectedChatId != 0L) td.closeChat(selectedChatId);
            portraitInChat = false;
            replyToMsgId = 0L;
            replyPreview = "";
            rebuildUi();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_PHOTO && resultCode == RESULT_OK && data != null && data.getData() != null
                && selectedChatId != 0L) {
            try {
                InputStream is = getContentResolver().openInputStream(data.getData());
                if (is != null) {
                    Bitmap bmp = BitmapFactory.decodeStream(is);
                    is.close();
                    if (bmp != null) {
                        File tmp = new File(getCacheDir(), "send_" + System.currentTimeMillis() + ".jpg");
                        FileOutputStream fos = new FileOutputStream(tmp);
                        try {
                            bmp.compress(Bitmap.CompressFormat.JPEG, 88, fos);
                            fos.flush();
                        } finally {
                            fos.close();
                        }
                        String caption = msgInput != null ? msgInput.getText().toString().trim() : "";
                        if (msgInput != null) msgInput.setText("");
                        td.sendPhotoMessage(selectedChatId, tmp.getAbsolutePath(), caption);
                        Toast.makeText(this, "Sending photo...", Toast.LENGTH_SHORT).show();
                    }
                }
            } catch (Exception e) {
                Toast.makeText(this, "Photo error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        }
    }

    private boolean isLandscape() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    // ---- TdBridge.Listener ----

    @Override
    public void onAuthStateChanged(String authState, String extraInfo) {
        rebuildUi();
    }

    @Override
    public void onConnectionStateChanged(String state) {
        if (connStatusTv != null) connStatusTv.setText(state);
    }

    @Override
    public void onChatsUpdated() {
        if ("authorizationStateReady".equals(td.getAuthState())) {
            populateChatList();
        }
    }

    @Override
    public void onMessagesUpdated(long chatId) {
        if ("authorizationStateReady".equals(td.getAuthState()) && chatId == selectedChatId) {
            populateMessageFeed(true);
        }
    }

    @Override
    public void onError(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    // ---- Main UI Builder ----

    private void rebuildUi() {
        String auth = td.getAuthState();
        if (!"authorizationStateReady".equals(auth)) {
            buildAuthUi(auth, td.getAuthExtra());
            return;
        }
        buildMainUi();
    }

    private void buildAuthUi(String auth, String extra) {
        int bg = MetroTheme.getBackgroundColor(this);
        int surface = MetroTheme.getSurfaceColor(this);
        int elevated = MetroTheme.getElevatedSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);

        chatListContainer = null;
        msgFeedContainer = null;
        msgInput = null;
        connStatusTv = null;

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(bg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(20), dp(24), dp(32));
        sv.addView(root);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView kicker = makeText("METROGRAM  |  TDLIB 1.8.71", 13, accent);
        kicker.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(kicker);

        TextView setBtn = makeChip("theme", surface, fgSub);
        setBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MetroGramActivity.this, MetroGramSettingsActivity.class));
            }
        });
        top.addView(setBtn);
        root.addView(top);

        TextView heading = makeText("sign in", 40, fg);
        heading.setPadding(0, dp(4), 0, dp(14));
        root.addView(heading);

        if ("native_error".equals(auth)) {
            root.addView(makeText("Native TDLib Error:\n" + extra, 16, 0xFFE51400));
            setContentView(sv);
            return;
        }

        if ("need_api_credentials".equals(auth) || !MetroGramPrefs.hasApiCredentials(this)) {
            root.addView(makeText(
                    "Step 1: Enter your personal Telegram API credentials.\n"
                            + "Get them free in 60 seconds at https://my.telegram.org (API development tools).",
                    16, fg));

            final EditText idEt = makeEdit("api_id (numbers)", surface, fg, fgSub);
            idEt.setInputType(InputType.TYPE_CLASS_NUMBER);
            if (MetroGramPrefs.getApiId(this) > 0) idEt.setText(String.valueOf(MetroGramPrefs.getApiId(this)));
            root.addView(idEt);

            final EditText hashEt = makeEdit("api_hash (32-char hex string)", surface, fg, fgSub);
            hashEt.setText(MetroGramPrefs.getApiHash(this));
            root.addView(hashEt);

            TextView saveBtn = makeFullBtn("connect to telegram", accent, onAccent);
            saveBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try {
                        int id = Integer.parseInt(idEt.getText().toString().trim());
                        String hash = hashEt.getText().toString().trim();
                        if (id <= 0 || hash.length() < 16) {
                            Toast.makeText(MetroGramActivity.this, "Enter valid api_id and api_hash", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        MetroGramPrefs.saveApiCredentials(MetroGramActivity.this, id, hash);
                        td.submitTdlibParametersIfReady();
                    } catch (Throwable t) {
                        Toast.makeText(MetroGramActivity.this, "api_id must be a number", Toast.LENGTH_SHORT).show();
                    }
                }
            });
            root.addView(saveBtn);
        } else if ("authorizationStateWaitOtherDeviceConfirmation".equals(auth)) {
            root.addView(makeText("Scan this QR code with Telegram on your phone:", 18, fg));
            root.addView(makeText("Telegram > Settings > Devices > Link Desktop Device", 14, fgSub));

            QrCodeView qr = new QrCodeView(this);
            qr.setQrText(extra);
            LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(dp(260), dp(260));
            qLp.topMargin = dp(18);
            qLp.bottomMargin = dp(16);
            qLp.gravity = Gravity.CENTER_HORIZONTAL;
            qr.setLayoutParams(qLp);
            root.addView(qr);

            TextView refreshQr = makeFullBtn("refresh qr code", accent, onAccent);
            refreshQr.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { td.requestQrCodeLogin(); }
            });
            root.addView(refreshQr);

            TextView backPhone = makeFullBtn("use phone number instead", surface, fg);
            backPhone.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { td.logOut(); }
            });
            root.addView(backPhone);
        } else if ("authorizationStateWaitPhoneNumber".equals(auth)) {
            root.addView(makeText(
                    "Recommended on Android 4.2.2: use QR Code login (bypasses SMS / Play Integrity checks), "
                            + "or enter your international phone number below.",
                    15, fgSub));

            TextView qrBtn = makeFullBtn("login with qr code (recommended)", accent, onAccent);
            qrBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { td.requestQrCodeLogin(); }
            });
            root.addView(qrBtn);

            TextView orTv = makeText("or sign in with phone number", 16, fg);
            orTv.setPadding(0, dp(16), 0, dp(4));
            root.addView(orTv);

            final EditText phoneEt = makeEdit("+15551234567", surface, fg, fgSub);
            phoneEt.setInputType(InputType.TYPE_CLASS_PHONE);
            root.addView(phoneEt);

            TextView nextBtn = makeFullBtn("send login code", elevated, fg);
            nextBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    String p = phoneEt.getText().toString().trim();
                    if (p.length() < 5) {
                        Toast.makeText(MetroGramActivity.this, "Enter international phone number (e.g. +1...)", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    td.sendPhoneNumber(p);
                }
            });
            root.addView(nextBtn);
        } else if ("authorizationStateWaitCode".equals(auth)) {
            root.addView(makeText("Enter the Telegram login code sent to your other device or SMS:", 17, fg));
            final EditText codeEt = makeEdit("5-digit login code", surface, fg, fgSub);
            codeEt.setInputType(InputType.TYPE_CLASS_NUMBER);
            root.addView(codeEt);

            TextView okBtn = makeFullBtn("verify code", accent, onAccent);
            okBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { td.sendAuthCode(codeEt.getText().toString()); }
            });
            root.addView(okBtn);
        } else if ("authorizationStateWaitPassword".equals(auth)) {
            root.addView(makeText("Two-Step Verification Password"
                    + (extra != null && extra.length() > 0 ? (" (Hint: " + extra + ")") : ""), 17, fg));
            final EditText pwEt = makeEdit("cloud password", surface, fg, fgSub);
            pwEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            root.addView(pwEt);

            TextView okBtn = makeFullBtn("unlock account", accent, onAccent);
            okBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { td.sendAuthPassword(pwEt.getText().toString()); }
            });
            root.addView(okBtn);
        } else {
            root.addView(makeText("Connecting to Telegram MTProto 2.0 (" + auth + ")...", 17, fgSub));
        }

        setContentView(sv);
    }

    private void buildMainUi() {
        int bg = MetroTheme.getBackgroundColor(this);
        int surface = MetroTheme.getSurfaceColor(this);
        int elevated = MetroTheme.getElevatedSurfaceColor(this);
        int divider = MetroTheme.getDividerColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);

        // Top Metro Chrome
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(18), dp(10), dp(18), dp(4));

        TextView kicker = makeText("METROGRAM", 13, accent);
        top.addView(kicker);

        connStatusTv = makeText("  |  " + td.getConnectionState(), 12, fgSub);
        connStatusTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(connStatusTv);

        TextView findBtn = makeChip("@ find", surface, fg);
        findBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showFindUsernameDialog(); }
        });
        top.addView(findBtn);

        TextView setBtn = makeChip("settings", surface, fgSub);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.leftMargin = dp(8);
        setBtn.setLayoutParams(sbLp);
        setBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MetroGramActivity.this, MetroGramSettingsActivity.class));
            }
        });
        top.addView(setBtn);
        root.addView(top);

        if (isLandscape()) {
            // Windows 8 Landscape Two-Pane Split View
            LinearLayout split = new LinearLayout(this);
            split.setOrientation(LinearLayout.HORIZONTAL);
            split.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            LinearLayout left = buildChatListPane(bg, surface, elevated, fg, fgSub, accent);
            left.setLayoutParams(new LinearLayout.LayoutParams(dp(340), ViewGroup.LayoutParams.MATCH_PARENT));
            split.addView(left);

            View vDiv = new View(this);
            vDiv.setBackgroundColor(divider);
            vDiv.setLayoutParams(new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT));
            split.addView(vDiv);

            LinearLayout right = buildConversationPane(bg, surface, elevated, divider, fg, fgSub, accent, onAccent, false);
            right.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            split.addView(right);

            root.addView(split);
        } else {
            // Windows Phone 8 Portrait Messaging Hub
            if (portraitInChat && selectedChatId != 0L) {
                chatListContainer = null;
                LinearLayout conv = buildConversationPane(bg, surface, elevated, divider, fg, fgSub, accent, onAccent, true);
                conv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
                root.addView(conv);
            } else {
                msgFeedContainer = null;
                msgInput = null;
                LinearLayout listPane = buildChatListPane(bg, surface, elevated, fg, fgSub, accent);
                listPane.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
                root.addView(listPane);
            }
        }

        setContentView(root);
        if (chatListContainer != null) populateChatList();
        if (msgFeedContainer != null && selectedChatId != 0L) populateMessageFeed(true);
    }

    private LinearLayout buildChatListPane(int bg, int surface, int elevated, int fg, int fgSub, int accent) {
        LinearLayout pane = new LinearLayout(this);
        pane.setOrientation(LinearLayout.VERTICAL);
        pane.setBackgroundColor(bg);
        pane.setPadding(dp(16), dp(2), dp(16), dp(10));

        // Top WP8 Pivot tabs
        LinearLayout pivots = new LinearLayout(this);
        pivots.setOrientation(LinearLayout.HORIZONTAL);
        pivots.setPadding(0, 0, 0, dp(8));
        pivots.addView(makePivotTab("chats", PIVOT_CHATS, fg, fgSub, accent));
        pivots.addView(makePivotTab("groups", PIVOT_GROUPS, fg, fgSub, accent));
        pivots.addView(makePivotTab("channels", PIVOT_CHANNELS, fg, fgSub, accent));
        pivots.addView(makePivotTab("contacts", PIVOT_CONTACTS, fg, fgSub, accent));
        pane.addView(pivots);

        EditText search = new EditText(this);
        search.setHint("filter chats or contacts...");
        search.setText(searchQuery);
        search.setSingleLine(true);
        search.setTextColor(fg);
        search.setHintTextColor(fgSub);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        search.setTypeface(MetroFonts.light(this));
        search.setBackgroundColor(surface);
        search.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.bottomMargin = dp(8);
        search.setLayoutParams(sLp);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s != null ? s.toString() : "";
                populateChatList();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        pane.addView(search);

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        chatListContainer = new LinearLayout(this);
        chatListContainer.setOrientation(LinearLayout.VERTICAL);
        sv.addView(chatListContainer);
        pane.addView(sv);

        return pane;
    }

    private View makePivotTab(String title, final int idx, int fg, int fgSub, int accent) {
        boolean sel = (activePivot == idx);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(isLandscape() ? 14 : 18);
        box.setLayoutParams(lp);

        TextView tv = makeText(title, isLandscape() ? 20 : 26, sel ? fg : fgSub);
        box.addView(tv);

        View bar = new View(this);
        bar.setBackgroundColor(sel ? accent : 0x00000000);
        bar.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));
        box.addView(bar);

        box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                activePivot = idx;
                if (idx == PIVOT_CONTACTS) td.loadContacts();
                else td.loadChats(60);
                rebuildUi();
            }
        });
        return box;
    }

    private void populateChatList() {
        if (chatListContainer == null) return;
        chatListContainer.removeAllViews();

        int surface = MetroTheme.getSurfaceColor(this);
        int elevated = MetroTheme.getElevatedSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);

        if (activePivot == PIVOT_CONTACTS) {
            List<TdBridge.UserItem> contacts = td.getContacts(searchQuery);
            if (contacts.isEmpty()) {
                chatListContainer.addView(makeText("No contacts loaded yet — tap @ find above to message any username.", 14, fgSub));
                return;
            }
            for (final TdBridge.UserItem u : contacts) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackgroundColor(surface);
                row.setPadding(dp(10), dp(10), dp(12), dp(10));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(6);
                row.setLayoutParams(lp);

                row.addView(makeAvatarTile(u.fullName(), u.photoPath, accent, onAccent));

                LinearLayout col = new LinearLayout(this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(dp(12), 0, 0, 0);
                col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                col.addView(makeText(u.fullName(), 17, fg));
                String sub = u.online ? "online" : (u.username.length() > 0 ? "@" + u.username : u.phone);
                col.addView(makeText(sub, 12, u.online ? accent : fgSub));
                row.addView(col);

                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        td.createPrivateChat(u.id, new TdBridge.JSONObjectCallback() {
                            @Override public void onResult(final JSONObject obj) {
                                final long cid = obj.optLong("id", 0L);
                                if (cid != 0L) {
                                    runOnUiThread(new Runnable() {
                                        @Override public void run() { openChat(cid); }
                                    });
                                }
                            }
                        });
                    }
                });
                chatListContainer.addView(row);
            }
            return;
        }

        int catFilter = -1;
        if (activePivot == PIVOT_GROUPS) catFilter = TdBridge.CAT_GROUP;
        else if (activePivot == PIVOT_CHANNELS) catFilter = TdBridge.CAT_CHANNEL;

        List<TdBridge.ChatItem> list = td.getSortedChats(catFilter, searchQuery);
        if (list.isEmpty()) {
            chatListContainer.addView(makeText("Loading chats from Telegram...", 15, fgSub));
            return;
        }

        for (final TdBridge.ChatItem c : list) {
            boolean active = isLandscape() && c.id == selectedChatId;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundColor(active ? elevated : surface);
            row.setPadding(dp(10), dp(10), dp(10), dp(10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            row.setLayoutParams(lp);

            row.addView(makeAvatarTile(c.title, c.photoPath, accent, onAccent));

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(10), 0, dp(6), 0);
            col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout topLine = new LinearLayout(this);
            topLine.setOrientation(LinearLayout.HORIZONTAL);
            topLine.setGravity(Gravity.CENTER_VERTICAL);
            TextView titleTv = makeText(c.title, 17, fg);
            titleTv.setSingleLine(true);
            titleTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            topLine.addView(titleTv);
            if (c.lastMessageDate > 0) {
                topLine.addView(makeText(formatTimestamp(c.lastMessageDate), 11, fgSub));
            }
            col.addView(topLine);

            LinearLayout botLine = new LinearLayout(this);
            botLine.setOrientation(LinearLayout.HORIZONTAL);
            botLine.setGravity(Gravity.CENTER_VERTICAL);
            String prev = (c.lastMessageOutgoing ? "You: " : "") + c.lastMessageText.replace('\n', ' ');
            TextView prevTv = makeText(prev, 13, fgSub);
            prevTv.setSingleLine(true);
            prevTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            botLine.addView(prevTv);

            if (c.unreadCount > 0) {
                TextView badge = makeText(String.valueOf(c.unreadCount), 12, onAccent);
                badge.setBackgroundColor(accent);
                badge.setPadding(dp(6), dp(2), dp(6), dp(2));
                botLine.addView(badge);
            }
            col.addView(botLine);
            row.addView(col);

            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openChat(c.id); }
            });
            chatListContainer.addView(row);
        }
    }

    private LinearLayout buildConversationPane(int bg, int surface, int elevated, int divider,
                                               int fg, int fgSub, int accent, int onAccent, boolean showBack) {
        LinearLayout pane = new LinearLayout(this);
        pane.setOrientation(LinearLayout.VERTICAL);
        pane.setBackgroundColor(bg);

        final TdBridge.ChatItem chat = selectedChatId != 0L ? td.getChat(selectedChatId) : null;
        if (chat == null) {
            TextView empty = makeText("Select a chat on the left to start messaging", 20, fgSub);
            empty.setPadding(dp(24), dp(36), dp(24), dp(24));
            pane.addView(empty);
            msgFeedContainer = null;
            msgInput = null;
            return pane;
        }

        // Conversation header
        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setBackgroundColor(surface);
        hdr.setPadding(dp(14), dp(10), dp(14), dp(10));

        if (showBack) {
            TextView back = makeChip("back", elevated, fg);
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bLp.rightMargin = dp(10);
            back.setLayoutParams(bLp);
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { onBackPressed(); }
            });
            hdr.addView(back);
        }

        LinearLayout hCol = new LinearLayout(this);
        hCol.setOrientation(LinearLayout.VERTICAL);
        hCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView titleTv = makeText(chat.title, 20, fg);
        titleTv.setSingleLine(true);
        hCol.addView(titleTv);
        hCol.addView(makeText(td.getChatSubtitle(chat), 12, accent));
        hdr.addView(hCol);

        TextView olderBtn = makeChip("older", elevated, fgSub);
        olderBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                List<TdBridge.MsgItem> cur = td.getMessagesSnapshot(chat.id);
                long oldest = cur.isEmpty() ? 0L : cur.get(0).id;
                td.loadChatHistory(chat.id, oldest, 40);
            }
        });
        hdr.addView(olderBtn);
        pane.addView(hdr);

        View hDiv = new View(this);
        hDiv.setBackgroundColor(accent);
        hDiv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)));
        pane.addView(hDiv);

        // Messages ScrollView
        msgScroll = new ScrollView(this);
        msgScroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        msgFeedContainer = new LinearLayout(this);
        msgFeedContainer.setOrientation(LinearLayout.VERTICAL);
        msgFeedContainer.setPadding(dp(14), dp(12), dp(14), dp(12));
        msgScroll.addView(msgFeedContainer);
        pane.addView(msgScroll);

        // Optional Reply-To Banner
        replyBannerTv = makeText(replyPreview.length() > 0 ? ("Replying to: " + replyPreview + "   [tap to cancel]") : "", 12, onAccent);
        replyBannerTv.setBackgroundColor(MetroTheme.darken(accent, 0.75f));
        replyBannerTv.setPadding(dp(14), dp(6), dp(14), dp(6));
        replyBannerTv.setVisibility(replyToMsgId != 0L ? View.VISIBLE : View.GONE);
        replyBannerTv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                replyToMsgId = 0L;
                replyPreview = "";
                replyBannerTv.setVisibility(View.GONE);
            }
        });
        pane.addView(replyBannerTv);

        // Composer
        LinearLayout comp = new LinearLayout(this);
        comp.setOrientation(LinearLayout.HORIZONTAL);
        comp.setGravity(Gravity.CENTER_VERTICAL);
        comp.setBackgroundColor(surface);
        comp.setPadding(dp(12), dp(8), dp(12), dp(8));

        TextView photoBtn = makeChip("+ photo", elevated, fg);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.rightMargin = dp(8);
        photoBtn.setLayoutParams(pLp);
        photoBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent pick = new Intent(Intent.ACTION_PICK);
                pick.setType("image/*");
                startActivityForResult(Intent.createChooser(pick, "Send photo via MetroGram"), REQ_PICK_PHOTO);
            }
        });
        comp.addView(photoBtn);

        msgInput = new EditText(this);
        msgInput.setHint("type a message...");
        msgInput.setTextColor(fg);
        msgInput.setHintTextColor(fgSub);
        msgInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        msgInput.setTypeface(MetroFonts.light(this));
        msgInput.setBackgroundColor(bg);
        msgInput.setPadding(dp(10), dp(9), dp(10), dp(9));
        msgInput.setMaxLines(4);
        msgInput.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        comp.addView(msgInput);

        TextView sendBtn = makeChip("send", accent, onAccent);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.leftMargin = dp(8);
        sendBtn.setLayoutParams(sLp);
        sendBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String txt = msgInput.getText().toString().trim();
                if (txt.length() == 0) return;
                td.sendTextMessage(chat.id, txt, replyToMsgId);
                msgInput.setText("");
                replyToMsgId = 0L;
                replyPreview = "";
                if (replyBannerTv != null) replyBannerTv.setVisibility(View.GONE);
            }
        });
        comp.addView(sendBtn);
        pane.addView(comp);

        return pane;
    }

    private void populateMessageFeed(boolean scrollToBottom) {
        if (msgFeedContainer == null || selectedChatId == 0L) return;
        msgFeedContainer.removeAllViews();

        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);

        TdBridge.ChatItem chat = td.getChat(selectedChatId);
        boolean showSender = chat != null && chat.category != TdBridge.CAT_PRIVATE;
        List<TdBridge.MsgItem> msgs = td.getMessagesSnapshot(selectedChatId);

        if (msgs.isEmpty()) {
            msgFeedContainer.addView(makeText("Loading messages...", 14, fgSub));
            return;
        }

        for (final TdBridge.MsgItem m : msgs) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(m.outgoing ? Gravity.RIGHT : Gravity.LEFT);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = dp(8);
            row.setLayoutParams(rLp);

            // Sharp-cornered authentic WP8 Metro message block
            LinearLayout bubble = new LinearLayout(this);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setBackgroundColor(m.outgoing ? accent : surface);
            bubble.setPadding(dp(12), dp(9), dp(12), dp(9));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (m.outgoing) bLp.leftMargin = dp(48);
            else bLp.rightMargin = dp(48);
            bubble.setLayoutParams(bLp);

            int textCol = m.outgoing ? onAccent : fg;
            int metaCol = m.outgoing ? MetroTheme.withAlpha(onAccent, 185) : fgSub;

            if (showSender && !m.outgoing && m.senderName.length() > 0) {
                bubble.addView(makeText(m.senderName, 12, accent));
            }

            // Inline photo support (auto-download or tap-to-load & save to Gallery)
            if (m.photoFileId > 0) {
                String path = m.photoPath;
                if (path == null || path.length() == 0) path = td.getFilePath(m.photoFileId);
                if (path != null && path.length() > 0 && new File(path).exists()) {
                    final String finalPath = path;
                    Bitmap bmp = loadThumb(finalPath, 420);
                    if (bmp != null) {
                        ImageView iv = new ImageView(this);
                        iv.setImageBitmap(bmp);
                        iv.setAdjustViewBounds(true);
                        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(220), dp(220));
                        iLp.bottomMargin = dp(6);
                        iv.setLayoutParams(iLp);
                        iv.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) { savePhotoToGallery(finalPath); }
                        });
                        bubble.addView(iv);
                    }
                } else {
                    TextView dlPhoto = makeText("[Tap to load photo]", 14, textCol);
                    dlPhoto.setPadding(0, dp(4), 0, dp(4));
                    dlPhoto.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            td.requestFileDownload(m.photoFileId, 16);
                            Toast.makeText(MetroGramActivity.this, "Downloading photo...", Toast.LENGTH_SHORT).show();
                        }
                    });
                    bubble.addView(dlPhoto);
                }
            } else if (m.mediaLabel.length() > 0) {
                bubble.addView(makeText(m.mediaLabel, 13, metaCol));
            }

            if (m.text.length() > 0) {
                TextView tv = makeText(m.text, 16, textCol);
                bubble.addView(tv);
            }

            TextView ts = makeText(formatTimestamp(m.date), 10, metaCol);
            ts.setGravity(Gravity.RIGHT);
            ts.setPadding(0, dp(3), 0, 0);
            bubble.addView(ts);

            bubble.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    showMessageActions(m);
                    return true;
                }
            });

            row.addView(bubble);
            msgFeedContainer.addView(row);
        }

        if (scrollToBottom && msgScroll != null) {
            msgScroll.post(new Runnable() {
                @Override public void run() { msgScroll.fullScroll(View.FOCUS_DOWN); }
            });
        }
    }

    private void openChat(long chatId) {
        if (selectedChatId != 0L && selectedChatId != chatId) {
            td.closeChat(selectedChatId);
        }
        selectedChatId = chatId;
        portraitInChat = true;
        replyToMsgId = 0L;
        replyPreview = "";
        td.openChat(chatId);
        rebuildUi();
    }

    private void showMessageActions(final TdBridge.MsgItem m) {
        String[] opts = new String[] { "Reply", "Copy text", "Delete message" };
        new AlertDialog.Builder(this)
                .setTitle("Message")
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (w == 0) {
                            replyToMsgId = m.id;
                            String snip = m.text.length() > 0 ? m.text : m.mediaLabel;
                            if (snip.length() > 40) snip = snip.substring(0, 40) + "...";
                            replyPreview = snip;
                            if (replyBannerTv != null) {
                                replyBannerTv.setText("Replying to: " + replyPreview + "   [tap to cancel]");
                                replyBannerTv.setVisibility(View.VISIBLE);
                            }
                        } else if (w == 1) {
                            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(ClipData.newPlainText("MetroGram", m.text));
                            Toast.makeText(MetroGramActivity.this, "Copied", Toast.LENGTH_SHORT).show();
                        } else {
                            td.deleteMessage(m.chatId, m.id);
                        }
                    }
                }).show();
    }

    private void showFindUsernameDialog() {
        final EditText et = new EditText(this);
        et.setHint("@username (user, group, or channel)");
        et.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("Open Public @username")
                .setView(et)
                .setPositiveButton("Open", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String q = et.getText().toString().trim();
                        if (q.length() == 0) return;
                        td.searchPublicChat(q, new TdBridge.JSONObjectCallback() {
                            @Override public void onResult(final JSONObject obj) {
                                final long cid = obj.optLong("id", 0L);
                                if (cid != 0L) {
                                    runOnUiThread(new Runnable() {
                                        @Override public void run() { openChat(cid); }
                                    });
                                }
                            }
                        });
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void savePhotoToGallery(String srcPath) {
        try {
            Bitmap bmp = BitmapFactory.decodeFile(srcPath);
            if (bmp == null) return;
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "MetroGram");
            if (!dir.exists()) dir.mkdirs();
            File out = new File(dir, "MetroGram_" + System.currentTimeMillis() + ".jpg");
            FileOutputStream fos = new FileOutputStream(out);
            try {
                bmp.compress(Bitmap.CompressFormat.JPEG, 95, fos);
                fos.flush();
            } finally {
                fos.close();
            }
            MediaScannerConnection.scanFile(this, new String[] { out.getAbsolutePath() },
                    new String[] { "image/jpeg" }, null);
            Toast.makeText(this, "Saved photo to Pictures/MetroGram/", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private View makeAvatarTile(String title, String photoPath, int accent, int onAccent) {
        int size = dp(44);
        if (photoPath != null && photoPath.length() > 0 && new File(photoPath).exists()) {
            Bitmap bmp = loadThumb(photoPath, 96);
            if (bmp != null) {
                ImageView iv = new ImageView(this);
                iv.setImageBitmap(bmp);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setLayoutParams(new LinearLayout.LayoutParams(size, size));
                return iv;
            }
        }
        String init = "?";
        if (title != null && title.trim().length() > 0) {
            String[] parts = title.trim().split("\\s+");
            init = parts[0].substring(0, 1).toUpperCase(Locale.US);
            if (parts.length > 1 && parts[1].length() > 0) {
                init += parts[1].substring(0, 1).toUpperCase(Locale.US);
            }
        }
        TextView tv = makeText(init, 16, onAccent);
        tv.setGravity(Gravity.CENTER);
        tv.setBackgroundColor(accent);
        tv.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return tv;
    }

    private Bitmap loadThumb(String path, int maxDim) {
        String key = path + "@" + maxDim;
        Bitmap cached = bmpCache.get(key);
        if (cached != null && !cached.isRecycled()) return cached;
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, opts);
            int sample = 1;
            while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) sample *= 2;
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = sample;
            Bitmap bmp = BitmapFactory.decodeFile(path, opts);
            if (bmp != null) bmpCache.put(key, bmp);
            return bmp;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private String formatTimestamp(int unixSec) {
        long ms = unixSec * 1000L;
        long age = System.currentTimeMillis() - ms;
        if (age < 24L * 60L * 60L * 1000L) return timeFmt.format(new Date(ms));
        return dateFmt.format(new Date(ms));
    }

    private EditText makeEdit(String hint, int surface, int fg, int fgSub) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setSingleLine(true);
        et.setTextColor(fg);
        et.setHintTextColor(fgSub);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        et.setTypeface(MetroFonts.light(this));
        et.setBackgroundColor(surface);
        et.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        et.setLayoutParams(lp);
        return et;
    }

    private TextView makeFullBtn(String s, int bg, int fg) {
        TextView tv = makeText(s, 17, fg);
        tv.setGravity(Gravity.CENTER);
        tv.setBackgroundColor(bg);
        tv.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        tv.setLayoutParams(lp);
        return tv;
    }

    private TextView makeChip(String s, int bg, int fg) {
        TextView tv = makeText(s, 14, fg);
        tv.setBackgroundColor(bg);
        tv.setPadding(dp(11), dp(7), dp(11), dp(7));
        return tv;
    }

    private TextView makeText(String s, int sp, int col) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(col);
        tv.setTypeface(MetroFonts.light(this));
        return tv;
    }
}
