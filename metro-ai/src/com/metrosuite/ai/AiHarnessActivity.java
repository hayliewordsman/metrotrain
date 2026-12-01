package com.metrosuite.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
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
import android.graphics.Typeface;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroHttp;
import com.metrosuite.theme.MetroTheme;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Metro AI Harness for Android 4.2.2 tablets.
 * Top Metro Pivot: chat | code | limits
 * Supports ChatGPT Plus, Claude Pro, and Gemini subscription/harness tokens & API keys,
 * 5-hour rolling & weekly usage tracking, image/video generation, gallery image upload/edit,
 * save generated images to gallery, GitHub repository selector in Code tab, and direct
 * app/APK downloads from model replies.
 */
public class AiHarnessActivity extends Activity {

    private static final int REQ_PICK_IMAGE = 701;
    private static final int TAB_CHAT = 0;
    private static final int TAB_CODE = 1;
    private static final int TAB_LIMITS = 2;

    private static final Pattern URL_PATTERN = Pattern.compile("(https?://[^\\s\\)\\]>\"']+)");

    private int activeTab = TAB_CHAT;
    private String activeProvider = UsageTracker.PROVIDER_CHATGPT;
    private String activeMode = AiProviderClient.MODE_CHAT;

    private final List<AiProviderClient.ChatTurn> chatHistory = new ArrayList<AiProviderClient.ChatTurn>();
    private final List<AiProviderClient.ChatTurn> codeHistory = new ArrayList<AiProviderClient.ChatTurn>();

    private Bitmap pendingImage = null;
    private String attachedRepoFilePath = "";
    private String attachedRepoFileContent = "";
    private boolean requestInFlight = false;

    private EditText promptInput;
    private ScrollView chatScroll;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final BroadcastReceiver themeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            rebuildUi();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        registerReceiver(themeReceiver, new IntentFilter(AiThemeReceiver.ACTION_AI_REFRESH));
        rebuildUi();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(themeReceiver); } catch (Throwable ignored) {}
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        rebuildUi();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_IMAGE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            try {
                InputStream is = getContentResolver().openInputStream(data.getData());
                if (is != null) {
                    Bitmap bmp = BitmapFactory.decodeStream(is);
                    is.close();
                    if (bmp != null) {
                        pendingImage = bmp;
                        Toast.makeText(this, "Image attached — type your edit or question", Toast.LENGTH_SHORT).show();
                        rebuildUi();
                    }
                }
            } catch (Exception e) {
                Toast.makeText(this, "Could not load image: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        }
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void rebuildUi() {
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

        // Top kicker + theme link
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(18), dp(12), dp(18), dp(2));

        TextView kicker = makeText("METRO AI HARNESS", 13, accent);
        kicker.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(kicker);

        TextView themeBtn = makeChip("theme", surface, fgSub);
        themeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(AiHarnessActivity.this, AiSettingsActivity.class));
            }
        });
        top.addView(themeBtn);
        root.addView(top);

        // Metro Pivot Header Tabs (top, following Windows Phone / Metro principles)
        LinearLayout pivotRow = new LinearLayout(this);
        pivotRow.setOrientation(LinearLayout.HORIZONTAL);
        pivotRow.setPadding(dp(18), dp(0), dp(18), dp(8));

        pivotRow.addView(makePivotTab("chat", TAB_CHAT, fg, fgSub, accent));
        pivotRow.addView(makePivotTab("code", TAB_CODE, fg, fgSub, accent));
        pivotRow.addView(makePivotTab("limits", TAB_LIMITS, fg, fgSub, accent));
        root.addView(pivotRow);

        View div = new View(this);
        div.setBackgroundColor(divider);
        div.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        root.addView(div);

        if (activeTab == TAB_LIMITS) {
            root.addView(buildLimitsTab(bg, surface, elevated, fg, fgSub, accent, onAccent));
        } else {
            root.addView(buildWorkspaceTab(activeTab == TAB_CODE, bg, surface, elevated, divider, fg, fgSub, accent, onAccent));
        }

        setContentView(root);
        if (chatScroll != null) {
            chatScroll.post(new Runnable() {
                @Override public void run() { chatScroll.fullScroll(View.FOCUS_DOWN); }
            });
        }
    }

    private View makePivotTab(String title, final int tabIndex, int fg, int fgSub, int accent) {
        boolean sel = (activeTab == tabIndex);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(24);
        box.setLayoutParams(lp);

        TextView tv = makeText(title, 30, sel ? fg : fgSub);
        box.addView(tv);

        View bar = new View(this);
        bar.setBackgroundColor(sel ? accent : 0x00000000);
        bar.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));
        box.addView(bar);

        box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                activeTab = tabIndex;
                rebuildUi();
            }
        });
        return box;
    }

    private View buildWorkspaceTab(final boolean isCodeTab, int bg, int surface, int elevated,
                                   int divider, int fg, int fgSub, int accent, int onAccent) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Provider + Model + Mode bar
        HorizontalScrollView barScroll = new HorizontalScrollView(this);
        barScroll.setHorizontalScrollBarEnabled(false);
        barScroll.setBackgroundColor(surface);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), dp(8), dp(14), dp(8));
        barScroll.addView(bar);

        bar.addView(makeProviderChip(UsageTracker.PROVIDER_CHATGPT, "ChatGPT Plus", elevated, fg, accent, onAccent));
        bar.addView(makeProviderChip(UsageTracker.PROVIDER_CLAUDE, "Claude Pro", elevated, fg, accent, onAccent));
        bar.addView(makeProviderChip(UsageTracker.PROVIDER_GEMINI, "Gemini", elevated, fg, accent, onAccent));

        TextView modelChip = makeBarChip("model: " + AiProviderClient.getModel(this, activeProvider), elevated, fg);
        modelChip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showModelPicker(); }
        });
        bar.addView(modelChip);

        if (!isCodeTab) {
            bar.addView(makeModeChip(AiProviderClient.MODE_CHAT, "text", elevated, fg, accent, onAccent));
            bar.addView(makeModeChip(AiProviderClient.MODE_IMAGE, "image", elevated, fg, accent, onAccent));
            bar.addView(makeModeChip(AiProviderClient.MODE_VIDEO, "video", elevated, fg, accent, onAccent));
        }

        TextView clearBtn = makeBarChip("clear", elevated, fgSub);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (isCodeTab) codeHistory.clear(); else chatHistory.clear();
                pendingImage = null;
                rebuildUi();
            }
        });
        bar.addView(clearBtn);
        wrap.addView(barScroll);

        // Live 5h / weekly mini-quota ribbon
        UsageTracker.UsageSnapshot snap = UsageTracker.getSnapshot(this, activeProvider);
        boolean connected = AiProviderClient.getToken(this, activeProvider).length() > 0;
        TextView quotaStrip = makeText(
                AiProviderClient.providerLabel(activeProvider)
                        + "  |  5h: " + snap.used5h + "/" + snap.limit5h
                        + " (" + UsageTracker.formatCountdown(snap.reset5hMs) + ")"
                        + "  |  7d: " + snap.usedWeekly + "/" + snap.limitWeekly
                        + (connected ? "" : "  |  [Tap to connect token]"),
                12, connected ? fgSub : accent);
        quotaStrip.setBackgroundColor(elevated);
        quotaStrip.setPadding(dp(16), dp(6), dp(16), dp(6));
        quotaStrip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!connected) showProviderConfigDialog(activeProvider);
                else { activeTab = TAB_LIMITS; rebuildUi(); }
            }
        });
        wrap.addView(quotaStrip);

        // Code Tab: GitHub Repository & File Context Bar
        if (isCodeTab) {
            LinearLayout repoBar = new LinearLayout(this);
            repoBar.setOrientation(LinearLayout.HORIZONTAL);
            repoBar.setGravity(Gravity.CENTER_VERTICAL);
            repoBar.setBackgroundColor(surface);
            repoBar.setPadding(dp(16), dp(8), dp(16), dp(8));

            String selRepo = AiProviderClient.getSelectedRepo(this);
            String selBranch = AiProviderClient.getSelectedBranch(this);
            String repoTxt = selRepo.length() > 0
                    ? ("GitHub: " + selRepo + " (" + selBranch + ")"
                            + (attachedRepoFilePath.length() > 0 ? ("  +  " + attachedRepoFilePath) : ""))
                    : "GitHub: No repository selected";
            TextView repoLabel = makeText(repoTxt, 13, selRepo.length() > 0 ? fg : fgSub);
            repoLabel.setSingleLine(true);
            repoLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            repoBar.addView(repoLabel);

            TextView pickRepoBtn = makeChip("select repo", accent, onAccent);
            pickRepoBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openGithubRepoPicker(); }
            });
            repoBar.addView(pickRepoBtn);

            if (selRepo.length() > 0) {
                TextView pickFileBtn = makeChip("attach file", elevated, fg);
                LinearLayout.LayoutParams pfLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                pfLp.leftMargin = dp(6);
                pickFileBtn.setLayoutParams(pfLp);
                pickFileBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { openRepoFilePicker(); }
                });
                repoBar.addView(pickFileBtn);
            }
            wrap.addView(repoBar);
        }

        // Conversation feed
        chatScroll = new ScrollView(this);
        chatScroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout feed = new LinearLayout(this);
        feed.setOrientation(LinearLayout.VERTICAL);
        feed.setPadding(dp(16), dp(12), dp(16), dp(16));
        chatScroll.addView(feed);

        List<AiProviderClient.ChatTurn> list = isCodeTab ? codeHistory : chatHistory;
        if (list.isEmpty()) {
            TextView empty = makeText(
                    isCodeTab
                            ? "Select a GitHub repository above and describe the feature, fix, or app you want to build.\nIf a model returns a direct download link to a generated APK or archive, a Download button will appear automatically."
                            : "Switch between ChatGPT Plus, Claude Pro, and Gemini above.\nUse text, image, or video mode, upload a gallery image to edit, save generated images to your gallery, or tap any returned app link to download.",
                    16, fgSub);
            empty.setPadding(dp(4), dp(16), dp(4), dp(16));
            feed.addView(empty);
        } else {
            for (AiProviderClient.ChatTurn turn : list) {
                feed.addView(buildTurnCard(turn, isCodeTab, surface, elevated, fg, fgSub, accent, onAccent));
            }
        }
        wrap.addView(chatScroll);

        // Pending image attachment indicator
        if (!isCodeTab && pendingImage != null) {
            LinearLayout attBar = new LinearLayout(this);
            attBar.setOrientation(LinearLayout.HORIZONTAL);
            attBar.setGravity(Gravity.CENTER_VERTICAL);
            attBar.setBackgroundColor(elevated);
            attBar.setPadding(dp(14), dp(6), dp(14), dp(6));

            ImageView thumb = new ImageView(this);
            thumb.setImageBitmap(pendingImage);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(dp(42), dp(42));
            tLp.rightMargin = dp(10);
            thumb.setLayoutParams(tLp);
            attBar.addView(thumb);

            TextView attLbl = makeText("Image attached for AI vision / editing", 13, fg);
            attLbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            attBar.addView(attLbl);

            TextView rmImg = makeChip("remove", surface, fgSub);
            rmImg.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { pendingImage = null; rebuildUi(); }
            });
            attBar.addView(rmImg);
            wrap.addView(attBar);
        }

        // Composer row
        LinearLayout comp = new LinearLayout(this);
        comp.setOrientation(LinearLayout.HORIZONTAL);
        comp.setGravity(Gravity.CENTER_VERTICAL);
        comp.setBackgroundColor(surface);
        comp.setPadding(dp(12), dp(8), dp(12), dp(8));

        if (!isCodeTab) {
            TextView imgBtn = makeChip("+ img", elevated, fg);
            LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            iLp.rightMargin = dp(8);
            imgBtn.setLayoutParams(iLp);
            imgBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Intent pick = new Intent(Intent.ACTION_PICK);
                    pick.setType("image/*");
                    startActivityForResult(Intent.createChooser(pick, "Upload image to edit / analyze"), REQ_PICK_IMAGE);
                }
            });
            comp.addView(imgBtn);
        }

        promptInput = new EditText(this);
        promptInput.setHint(isCodeTab
                ? "describe code changes or app to build..."
                : (AiProviderClient.MODE_IMAGE.equals(activeMode)
                        ? (pendingImage != null ? "describe how to edit the uploaded image..." : "describe image to generate...")
                        : (AiProviderClient.MODE_VIDEO.equals(activeMode)
                                ? "describe video to generate..."
                                : "message " + AiProviderClient.providerLabel(activeProvider) + "...")));
        promptInput.setTextColor(fg);
        promptInput.setHintTextColor(fgSub);
        promptInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        promptInput.setTypeface(MetroFonts.light(this));
        promptInput.setBackgroundColor(bg);
        promptInput.setPadding(dp(10), dp(9), dp(10), dp(9));
        promptInput.setMaxLines(4);
        promptInput.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        comp.addView(promptInput);

        TextView sendBtn = makeChip(requestInFlight ? "..." : "send", accent, onAccent);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.leftMargin = dp(8);
        sendBtn.setLayoutParams(sLp);
        sendBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!requestInFlight) sendCurrentPrompt(isCodeTab);
            }
        });
        comp.addView(sendBtn);
        wrap.addView(comp);

        return wrap;
    }

    private View buildTurnCard(final AiProviderClient.ChatTurn turn, boolean isCodeTab,
                               int surface, int elevated, int fg, int fgSub, int accent, int onAccent) {
        boolean isUser = "user".equals(turn.role);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackgroundColor(isUser ? elevated : surface);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = dp(10);
        card.setLayoutParams(cLp);

        View stripe = new View(this);
        stripe.setBackgroundColor(isUser ? fgSub : accent);
        stripe.setLayoutParams(new LinearLayout.LayoutParams(dp(5), ViewGroup.LayoutParams.MATCH_PARENT));
        card.addView(stripe);

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(12), dp(10), dp(12), dp(10));
        inner.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView roleTv = makeText(isUser ? "YOU" : AiProviderClient.providerLabel(activeProvider).toUpperCase(Locale.US),
                11, isUser ? fgSub : accent);
        inner.addView(roleTv);

        if (turn.text.length() > 0) {
            TextView bodyTv = makeText(turn.text, isCodeTab && !isUser ? 14 : 16, fg);
            if (isCodeTab && !isUser && turn.text.contains("```")) {
                bodyTv.setTypeface(Typeface.MONOSPACE);
            }
            bodyTv.setPadding(0, dp(4), 0, dp(6));
            inner.addView(bodyTv);
        }

        if (turn.image != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(turn.image);
            iv.setAdjustViewBounds(true);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(260));
            iLp.bottomMargin = dp(8);
            iv.setLayoutParams(iLp);
            inner.addView(iv);
        }

        if (!isUser) {
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);

            TextView copyBtn = makeBarChip("copy", elevated, fg);
            copyBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("MetroAI", turn.text));
                    Toast.makeText(AiHarnessActivity.this, "Copied to clipboard", Toast.LENGTH_SHORT).show();
                }
            });
            actions.addView(copyBtn);

            if (turn.image != null) {
                TextView saveImgBtn = makeBarChip("save to gallery", accent, onAccent);
                saveImgBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { saveImageToGallery(turn.image); }
                });
                actions.addView(saveImgBtn);
            }

            // Detect direct download links (APK, ZIP, MP4, artifacts, etc.)
            List<String> urls = extractUrls(turn.text);
            for (final String url : urls) {
                String lower = url.toLowerCase(Locale.US);
                boolean isAppOrFile = lower.contains(".apk") || lower.contains(".zip")
                        || lower.contains(".mp4") || lower.contains("/releases/download/")
                        || lower.contains("download");
                String lbl = lower.contains(".apk") ? "download apk" : (isAppOrFile ? "download file" : "download link");
                TextView dlBtn = makeBarChip(lbl, isAppOrFile ? accent : elevated, isAppOrFile ? onAccent : fg);
                dlBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { downloadLinkFromHarness(url); }
                });
                actions.addView(dlBtn);
                break; // show primary download button cleanly; additional URLs accessible in dialog
            }
            if (urls.size() > 1) {
                final List<String> allUrls = urls;
                TextView moreBtn = makeBarChip("+" + (urls.size() - 1) + " links", elevated, fgSub);
                moreBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        final String[] arr = allUrls.toArray(new String[0]);
                        new AlertDialog.Builder(AiHarnessActivity.this)
                                .setTitle("Download Link")
                                .setItems(arr, new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) {
                                        downloadLinkFromHarness(arr[w]);
                                    }
                                }).show();
                    }
                });
                actions.addView(moreBtn);
            }

            inner.addView(actions);
        }

        card.addView(inner);
        return card;
    }

    private View buildLimitsTab(int bg, int surface, int elevated, int fg, int fgSub, int accent, int onAccent) {
        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18), dp(14), dp(18), dp(28));
        sv.addView(body);

        TextView intro = makeText("Subscription & Harness Usage Limits (5-hour rolling & 7-day weekly)", 16, fg);
        intro.setPadding(0, 0, 0, dp(12));
        body.addView(intro);

        String[] providers = new String[] {
                UsageTracker.PROVIDER_CHATGPT,
                UsageTracker.PROVIDER_CLAUDE,
                UsageTracker.PROVIDER_GEMINI
        };
        for (final String p : providers) {
            body.addView(buildProviderLimitCard(p, surface, elevated, fg, fgSub, accent, onAccent));
        }

        // GitHub Connection Card
        LinearLayout ghCard = new LinearLayout(this);
        ghCard.setOrientation(LinearLayout.VERTICAL);
        ghCard.setBackgroundColor(surface);
        ghCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams ghLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ghLp.topMargin = dp(8);
        ghCard.setLayoutParams(ghLp);

        boolean ghConn = AiProviderClient.getGithubToken(this).length() > 0;
        ghCard.addView(makeText("GITHUB CONNECTION (CODE TAB)", 13, accent));
        ghCard.addView(makeText(ghConn
                ? ("Connected — Selected repo: "
                        + (AiProviderClient.getSelectedRepo(this).length() > 0
                                ? AiProviderClient.getSelectedRepo(this) : "none"))
                : "Not connected. Add a GitHub token to browse your connected repositories directly inside the Code tab.",
                14, fg));

        TextView ghBtn = makeChip(ghConn ? "update github token" : "connect github", accent, onAccent);
        LinearLayout.LayoutParams gbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gbLp.topMargin = dp(10);
        ghBtn.setLayoutParams(gbLp);
        ghBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showGithubTokenDialog(); }
        });
        ghCard.addView(ghBtn);
        body.addView(ghCard);

        TextView note = makeText(
                "Android 4.2.2 Note: Modern OAuth web popups cannot run inside Android 4.2's legacy WebView. "
                        + "Generate or copy your ChatGPT Plus / Claude Pro / Gemini third-party harness OAuth Bearer token "
                        + "(or API key) on a modern browser/desktop and paste it into each provider card above. "
                        + "Metro AI connects directly over TLS 1.2.",
                12, fgSub);
        note.setPadding(0, dp(14), 0, 0);
        body.addView(note);

        return sv;
    }

    private View buildProviderLimitCard(final String provider, int surface, int elevated,
                                        int fg, int fgSub, int accent, int onAccent) {
        UsageTracker.UsageSnapshot s = UsageTracker.getSnapshot(this, provider);
        boolean hasTok = AiProviderClient.getToken(this, provider).length() > 0;
        boolean oauth = AiProviderClient.isOAuthHarnessMode(this, provider);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(surface);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = makeText(AiProviderClient.providerLabel(provider), 22, fg);
        name.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(name);

        TextView status = makeText(hasTok ? (oauth ? "HARNESS OAUTH" : "CONNECTED") : "NOT SET",
                12, hasTok ? accent : fgSub);
        hdr.addView(status);
        card.addView(hdr);

        // 5-Hour bar
        card.addView(makeUsageBar("5-Hour Rolling Window", s.used5h, s.limit5h,
                UsageTracker.formatCountdown(s.reset5hMs), elevated, fg, fgSub, accent));
        // Weekly bar
        card.addView(makeUsageBar("Weekly Window (7 days)", s.usedWeekly, s.limitWeekly,
                UsageTracker.formatCountdown(s.resetWeeklyMs), elevated, fg, fgSub, accent));

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(10);
        btns.setLayoutParams(bLp);

        TextView connBtn = makeBarChip(hasTok ? "edit token" : "connect", accent, onAccent);
        connBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showProviderConfigDialog(provider); }
        });
        btns.addView(connBtn);

        TextView capBtn = makeBarChip("edit limits", elevated, fg);
        capBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showEditLimitsDialog(provider); }
        });
        btns.addView(capBtn);

        TextView resetBtn = makeBarChip("reset count", elevated, fgSub);
        resetBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                UsageTracker.resetProvider(AiHarnessActivity.this, provider);
                rebuildUi();
            }
        });
        btns.addView(resetBtn);
        card.addView(btns);
        return card;
    }

    private View makeUsageBar(String label, int used, int limit, String countdown,
                              int trackColor, int fg, int fgSub, int accent) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        box.setLayoutParams(lp);

        float pct = Math.min(1f, limit > 0 ? ((float) used / (float) limit) : 0f);
        int barColor = pct >= 0.9f ? 0xFFE51400 : (pct >= 0.75f ? 0xFFFA6800 : accent);

        TextView meta = makeText(label + ": " + used + " / " + limit
                + " (" + Math.round(pct * 100f) + "%)  —  " + countdown, 13, fgSub);
        box.addView(meta);

        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackgroundColor(trackColor);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        tLp.topMargin = dp(4);
        track.setLayoutParams(tLp);

        View fill = new View(this);
        fill.setBackgroundColor(barColor);
        fill.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, Math.max(0.01f, pct)));
        track.addView(fill);

        View rem = new View(this);
        rem.setBackgroundColor(0x00000000);
        rem.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, Math.max(0.001f, 1f - pct)));
        track.addView(rem);

        box.addView(track);
        return box;
    }

    private void sendCurrentPrompt(final boolean isCodeTab) {
        if (promptInput == null) return;
        final String text = promptInput.getText().toString().trim();
        if (text.length() == 0 && pendingImage == null) return;

        final String provider = activeProvider;
        final String mode = isCodeTab ? AiProviderClient.MODE_CHAT : activeMode;
        final Bitmap img = isCodeTab ? null : pendingImage;
        final List<AiProviderClient.ChatTurn> targetList = isCodeTab ? codeHistory : chatHistory;

        String effectivePrompt = text;
        String sysPrompt = isCodeTab
                ? "You are a Metro-themed software engineering assistant. Write clean, complete, production-ready code. "
                        + "If providing a downloadable build or release artifact, include the direct https:// download URL."
                : "You are a helpful AI assistant inside Metro AI on Android 4.2.2.";

        if (isCodeTab) {
            String repo = AiProviderClient.getSelectedRepo(this);
            String branch = AiProviderClient.getSelectedBranch(this);
            if (repo.length() > 0) {
                sysPrompt += "\nActive GitHub Repository: " + repo + " (branch: " + branch + ").";
            }
            if (attachedRepoFilePath.length() > 0 && attachedRepoFileContent.length() > 0) {
                effectivePrompt = "Repository file `" + attachedRepoFilePath + "`:\n```\n"
                        + attachedRepoFileContent + "\n```\n\nUser request:\n" + text;
            }
        }

        final String finalSys = sysPrompt;
        final String finalPrompt = effectivePrompt;
        final List<AiProviderClient.ChatTurn> historyCopy = new ArrayList<AiProviderClient.ChatTurn>(targetList);

        targetList.add(new AiProviderClient.ChatTurn("user", text.length() > 0 ? text : "[Image uploaded]", img));
        promptInput.setText("");
        pendingImage = null;
        requestInFlight = true;
        rebuildUi();

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final AiProviderClient.AiReply reply = AiProviderClient.sendRequest(
                            AiHarnessActivity.this, provider, mode, finalSys, historyCopy, finalPrompt, img);
                    int weight = AiProviderClient.MODE_VIDEO.equals(mode) ? 5
                            : (AiProviderClient.MODE_IMAGE.equals(mode) ? 2 : 1);
                    UsageTracker.recordRequest(AiHarnessActivity.this, provider, weight);

                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            requestInFlight = false;
                            targetList.add(new AiProviderClient.ChatTurn("assistant", reply.text, reply.generatedImage));
                            rebuildUi();
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            requestInFlight = false;
                            targetList.add(new AiProviderClient.ChatTurn("assistant", "Error: " + e.getMessage(), null));
                            rebuildUi();
                        }
                    });
                }
            }
        }).start();
    }

    private void saveImageToGallery(Bitmap bmp) {
        try {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "MetroAI");
            if (!dir.exists()) dir.mkdirs();
            String name = "MetroAI_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".png";
            File out = new File(dir, name);
            FileOutputStream fos = new FileOutputStream(out);
            try {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                fos.flush();
            } finally {
                fos.close();
            }
            MediaScannerConnection.scanFile(this, new String[] { out.getAbsolutePath() },
                    new String[] { "image/png" }, null);
            Toast.makeText(this, "Saved to Gallery: Pictures/MetroAI/" + name, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void downloadLinkFromHarness(final String url) {
        final ProgressDialog pd = ProgressDialog.show(this, "Downloading", url, true, false);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    if (!dlDir.exists()) dlDir.mkdirs();
                    String pathPart = Uri.parse(url).getLastPathSegment();
                    if (pathPart == null || pathPart.trim().length() == 0) {
                        pathPart = "MetroAI_download_" + System.currentTimeMillis();
                    }
                    pathPart = pathPart.replaceAll("[^a-zA-Z0-9._-]+", "_");
                    final File dest = new File(dlDir, pathPart);
                    final long bytes = MetroHttp.downloadToFile(url, null, dest, 90000);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            Toast.makeText(AiHarnessActivity.this,
                                    "Downloaded " + (bytes / 1024) + " KB -> Download/" + dest.getName(),
                                    Toast.LENGTH_LONG).show();
                            if (dest.getName().toLowerCase(Locale.US).endsWith(".apk")) {
                                Intent install = new Intent(Intent.ACTION_VIEW);
                                install.setDataAndType(Uri.fromFile(dest), "application/vnd.android.package-archive");
                                install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                startActivity(install);
                            }
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            Toast.makeText(AiHarnessActivity.this, "Download failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void openGithubRepoPicker() {
        if (AiProviderClient.getGithubToken(this).length() == 0) {
            showGithubTokenDialog();
            return;
        }
        final ProgressDialog pd = ProgressDialog.show(this, "GitHub", "Loading your repositories...", true, true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<AiProviderClient.RepoInfo> repos = AiProviderClient.fetchGithubRepos(AiHarnessActivity.this);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            if (repos.isEmpty()) {
                                Toast.makeText(AiHarnessActivity.this, "No repositories returned for this token", Toast.LENGTH_LONG).show();
                                return;
                            }
                            String[] labels = new String[repos.size()];
                            for (int i = 0; i < repos.size(); i++) {
                                AiProviderClient.RepoInfo r = repos.get(i);
                                labels[i] = r.fullName + " (" + r.defaultBranch + ")" + (r.isPrivate ? " [private]" : "");
                            }
                            new AlertDialog.Builder(AiHarnessActivity.this)
                                    .setTitle("Select GitHub Repository")
                                    .setItems(labels, new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface d, int w) {
                                            AiProviderClient.RepoInfo r = repos.get(w);
                                            AiProviderClient.setSelectedRepo(AiHarnessActivity.this, r.fullName, r.defaultBranch);
                                            attachedRepoFilePath = "";
                                            attachedRepoFileContent = "";
                                            rebuildUi();
                                        }
                                    })
                                    .setNeutralButton("Update Token", new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface d, int w) { showGithubTokenDialog(); }
                                    })
                                    .show();
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            Toast.makeText(AiHarnessActivity.this, e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void openRepoFilePicker() {
        final String repo = AiProviderClient.getSelectedRepo(this);
        final String branch = AiProviderClient.getSelectedBranch(this);
        if (repo.length() == 0) return;
        final ProgressDialog pd = ProgressDialog.show(this, repo, "Loading file tree...", true, true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<String> files = AiProviderClient.fetchRepoFiles(AiHarnessActivity.this, repo, branch);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            final String[] arr = files.toArray(new String[0]);
                            new AlertDialog.Builder(AiHarnessActivity.this)
                                    .setTitle("Attach File Context (" + repo + ")")
                                    .setItems(arr, new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface d, int w) {
                                            loadRepoFile(repo, branch, arr[w]);
                                        }
                                    })
                                    .setNeutralButton("Clear Attached", new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface d, int w) {
                                            attachedRepoFilePath = "";
                                            attachedRepoFileContent = "";
                                            rebuildUi();
                                        }
                                    })
                                    .show();
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            Toast.makeText(AiHarnessActivity.this, "Could not list files: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void loadRepoFile(final String repo, final String branch, final String path) {
        final ProgressDialog pd = ProgressDialog.show(this, "Loading", path, true, true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final String content = AiProviderClient.fetchRepoFileContent(AiHarnessActivity.this, repo, branch, path);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            attachedRepoFilePath = path;
                            attachedRepoFileContent = content;
                            Toast.makeText(AiHarnessActivity.this, "Attached " + path + " to Code prompt", Toast.LENGTH_SHORT).show();
                            rebuildUi();
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            Toast.makeText(AiHarnessActivity.this, "Load failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void showModelPicker() {
        final String[] models = AiProviderClient.defaultModels(activeProvider);
        String[] opts = new String[models.length + 1];
        System.arraycopy(models, 0, opts, 0, models.length);
        opts[models.length] = "Custom Model ID...";
        new AlertDialog.Builder(this)
                .setTitle(AiProviderClient.providerLabel(activeProvider) + " Models")
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (w < models.length) {
                            AiProviderClient.setModel(AiHarnessActivity.this, activeProvider, models[w]);
                            rebuildUi();
                        } else {
                            final EditText et = new EditText(AiHarnessActivity.this);
                            et.setText(AiProviderClient.getModel(AiHarnessActivity.this, activeProvider));
                            new AlertDialog.Builder(AiHarnessActivity.this)
                                    .setTitle("Custom Model ID")
                                    .setView(et)
                                    .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface d2, int w2) {
                                            String m = et.getText().toString().trim();
                                            if (m.length() > 0) {
                                                AiProviderClient.setModel(AiHarnessActivity.this, activeProvider, m);
                                                rebuildUi();
                                            }
                                        }
                                    })
                                    .setNegativeButton("Cancel", null)
                                    .show();
                        }
                    }
                }).show();
    }

    private void showProviderConfigDialog(final String provider) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(12), dp(18), dp(8));

        final EditText tokEt = new EditText(this);
        tokEt.setHint("Subscription Harness OAuth Token or API Key");
        tokEt.setText(AiProviderClient.getToken(this, provider));
        tokEt.setSingleLine(true);
        box.addView(tokEt);

        final CheckBox oauthCb = new CheckBox(this);
        oauthCb.setText("Use OAuth / Subscription Harness Bearer auth");
        oauthCb.setChecked(AiProviderClient.isOAuthHarnessMode(this, provider));
        box.addView(oauthCb);

        final EditText urlEt = new EditText(this);
        urlEt.setHint("Base URL (leave default unless using proxy/harness)");
        urlEt.setText(AiProviderClient.getBaseUrl(this, provider));
        urlEt.setSingleLine(true);
        box.addView(urlEt);

        new AlertDialog.Builder(this)
                .setTitle("Connect " + AiProviderClient.providerLabel(provider))
                .setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        AiProviderClient.setToken(AiHarnessActivity.this, provider, tokEt.getText().toString());
                        AiProviderClient.setOAuthHarnessMode(AiHarnessActivity.this, provider, oauthCb.isChecked());
                        AiProviderClient.setBaseUrl(AiHarnessActivity.this, provider, urlEt.getText().toString());
                        rebuildUi();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showEditLimitsDialog(final String provider) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(12), dp(18), dp(8));

        final EditText e5h = new EditText(this);
        e5h.setHint("5-hour message limit");
        e5h.setInputType(InputType.TYPE_CLASS_NUMBER);
        e5h.setText(String.valueOf(UsageTracker.get5hLimit(this, provider)));
        box.addView(e5h);

        final EditText eWk = new EditText(this);
        eWk.setHint("7-day weekly limit");
        eWk.setInputType(InputType.TYPE_CLASS_NUMBER);
        eWk.setText(String.valueOf(UsageTracker.getWeeklyLimit(this, provider)));
        box.addView(eWk);

        new AlertDialog.Builder(this)
                .setTitle(AiProviderClient.providerLabel(provider) + " Usage Caps")
                .setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            int l5 = Integer.parseInt(e5h.getText().toString().trim());
                            int lw = Integer.parseInt(eWk.getText().toString().trim());
                            UsageTracker.setLimits(AiHarnessActivity.this, provider, l5, lw);
                            rebuildUi();
                        } catch (Throwable ignored) {}
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showGithubTokenDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(12), dp(18), dp(8));

        final EditText tokEt = new EditText(this);
        tokEt.setHint("GitHub Personal Access Token (ghp_... / github_pat_...)");
        tokEt.setText(AiProviderClient.getGithubToken(this));
        tokEt.setSingleLine(true);
        box.addView(tokEt);

        new AlertDialog.Builder(this)
                .setTitle("Connect GitHub for Code Tab")
                .setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        AiProviderClient.setGithubToken(AiHarnessActivity.this, tokEt.getText().toString());
                        rebuildUi();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private List<String> extractUrls(String text) {
        List<String> out = new ArrayList<String>();
        if (text == null || text.length() == 0) return out;
        Matcher m = URL_PATTERN.matcher(text);
        while (m.find()) {
            String u = m.group(1);
            while (u.endsWith(".") || u.endsWith(",") || u.endsWith(";")) {
                u = u.substring(0, u.length() - 1);
            }
            if (!out.contains(u)) out.add(u);
        }
        return out;
    }

    private TextView makeProviderChip(final String prov, String label, int elevated, int fg, int accent, int onAccent) {
        boolean sel = prov.equals(activeProvider);
        TextView tv = makeBarChip(label, sel ? accent : elevated, sel ? onAccent : fg);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                activeProvider = prov;
                rebuildUi();
            }
        });
        return tv;
    }

    private TextView makeModeChip(final String mode, String label, int elevated, int fg, int accent, int onAccent) {
        boolean sel = mode.equals(activeMode);
        TextView tv = makeBarChip(label, sel ? accent : elevated, sel ? onAccent : fg);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                activeMode = mode;
                rebuildUi();
            }
        });
        return tv;
    }

    private TextView makeBarChip(String s, int bg, int fg) {
        TextView tv = makeText(s, 13, fg);
        tv.setBackgroundColor(bg);
        tv.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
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
