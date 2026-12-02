package com.metrosuite.lockscreen;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.InputType;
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
import com.metrosuite.theme.MetroThemePickerView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Metro Lock Screen Configuration Activity:
 * - Enable/disable lock screen override service
 * - Choose Slide Up, Metro PIN (4-8 digits), or Alphanumeric Password
 * - Pick custom Lock Screen Photo from Gallery or Metro geometric artwork
 * - Shared 20 WP8 accent colour schemes + Dark/Light theme + Cross-app sync
 */
public class LockSettingsActivity extends Activity {

    private static final int REQ_PICK_LOCK_PHOTO = 501;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rebuildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (LockPrefs.isEnabled(this)) {
            // Make sure the override is running (e.g. after an update or a task killer).
            try { startService(new Intent(this, LockScreenService.class)); } catch (Throwable ignored) {}
        }
        rebuildUi();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void rebuildUi() {
        int bg = MetroTheme.getBackgroundColor(this);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(16), dp(20), dp(36));
        scroll.addView(root);

        root.addView(makeText("METRO LOCK SCREEN (ANDROID 4.2.2)", 13, accent));
        TextView title = makeText("lock screen", 34, fg);
        title.setPadding(0, dp(2), 0, dp(14));
        root.addView(title);

        // Master Override Toggle + Preview Button
        final boolean enabled = LockPrefs.isEnabled(this);
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView enableBtn = makeFlatBtn(
                enabled ? "override: ON" : "override: OFF",
                enabled ? accent : surface,
                enabled ? onAccent : fg);
        enableBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        enableBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !enabled;
                LockPrefs.setEnabled(LockSettingsActivity.this, next);
                Intent svc = new Intent(LockSettingsActivity.this, LockScreenService.class);
                if (next) {
                    startService(svc);
                    Toast.makeText(LockSettingsActivity.this, "Metro Lock Screen enabled", Toast.LENGTH_SHORT).show();
                } else {
                    stopService(svc);
                    Toast.makeText(LockSettingsActivity.this, "Metro Lock Screen disabled", Toast.LENGTH_SHORT).show();
                }
                rebuildUi();
            }
        });
        topRow.addView(enableBtn);
        topRow.addView(makeGap(10));

        TextView previewBtn = makeFlatBtn("preview lock", surface, fg);
        previewBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        previewBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LockScreenService.launchLockScreen(LockSettingsActivity.this);
            }
        });
        topRow.addView(previewBtn);
        root.addView(topRow);

        // Security Mode Section
        TextView secHeader = makeText("UNLOCK SECURITY", 13, fgSub);
        secHeader.setPadding(0, dp(20), 0, dp(8));
        root.addView(secHeader);

        String secMode = LockPrefs.getSecurityMode(this);
        LinearLayout secRow = new LinearLayout(this);
        secRow.setOrientation(LinearLayout.HORIZONTAL);

        secRow.addView(makeSecBtn("slide up", LockPrefs.MODE_SLIDE, secMode, accent, onAccent, surface, fg, new Runnable() {
            @Override
            public void run() {
                LockPrefs.setSlideOnly(LockSettingsActivity.this);
                Toast.makeText(LockSettingsActivity.this, "Set to Slide Up only", Toast.LENGTH_SHORT).show();
                rebuildUi();
            }
        }));
        secRow.addView(makeGap(8));
        secRow.addView(makeSecBtn("metro PIN", LockPrefs.MODE_PIN, secMode, accent, onAccent, surface, fg, new Runnable() {
            @Override
            public void run() {
                showSetCredentialDialog(true);
            }
        }));
        secRow.addView(makeGap(8));
        secRow.addView(makeSecBtn("password", LockPrefs.MODE_PASSWORD, secMode, accent, onAccent, surface, fg, new Runnable() {
            @Override
            public void run() {
                showSetCredentialDialog(false);
            }
        }));
        root.addView(secRow);

        // Clear Android 4.2.2 technical note + 1-tap system security settings button
        TextView secNote = makeText(
                "Note: Android 4.2.2 isolates the system PIN/password in /data/system/password.key so third-party apps cannot read it. Set your PIN or alphanumeric password here, and set Android's system Screen Lock to 'None' (or 'Slide') so you aren't prompted twice.",
                13, fgSub);
        secNote.setPadding(0, dp(10), 0, dp(4));
        root.addView(secNote);

        TextView sysSecBtn = makeRowBtn("Open Android Screen Lock Settings (set to None / Slide)", surface, fg);
        sysSecBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
                } catch (Throwable ignored) {}
            }
        });
        root.addView(sysSecBtn);

        TextView userNameBtn = makeRowBtn("Sign-In Display Name: " + LockPrefs.getUserName(this), surface, fg);
        userNameBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showUserNameDialog();
            }
        });
        root.addView(userNameBtn);

        // Lock Screen Photo / Wallpaper Section
        TextView bgHeader = makeText("LOCK SCREEN PHOTO & BACKGROUND", 13, fgSub);
        bgHeader.setPadding(0, dp(20), 0, dp(8));
        root.addView(bgHeader);

        String bgMode = LockPrefs.getBgMode(this);
        LinearLayout bgRow = new LinearLayout(this);
        bgRow.setOrientation(LinearLayout.HORIZONTAL);
        bgRow.addView(makeBgChip("metro art", LockPrefs.BG_METRO_GEO, bgMode, accent, onAccent, surface, fg));
        bgRow.addView(makeGap(8));
        bgRow.addView(makeBgChip("solid", LockPrefs.BG_SOLID, bgMode, accent, onAccent, surface, fg));
        bgRow.addView(makeGap(8));
        bgRow.addView(makeBgChip("photo", LockPrefs.BG_PHOTO, bgMode, accent, onAccent, surface, fg));
        root.addView(bgRow);

        TextView pickPhotoBtn = makeRowBtn("Choose Lock Screen Photo from Gallery", surface, fg);
        pickPhotoBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
                try {
                    startActivityForResult(i, REQ_PICK_LOCK_PHOTO);
                } catch (Throwable t) {
                    Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                    fallback.setType("image/*");
                    startActivityForResult(fallback, REQ_PICK_LOCK_PHOTO);
                }
            }
        });
        root.addView(pickPhotoBtn);

        final boolean albumArt = LockPrefs.isFullscreenAlbumArt(this);
        TextView artToggleBtn = makeRowBtn(
                "Fullscreen Album Art when Music Playing: " + (albumArt ? "ON" : "OFF"),
                albumArt ? accent : surface,
                albumArt ? onAccent : fg);
        artToggleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LockPrefs.setFullscreenAlbumArt(LockSettingsActivity.this, !albumArt);
                rebuildUi();
            }
        });
        root.addView(artToggleBtn);

        // Shared 20-colour WP8 Accent + Dark/Light Theme Picker
        TextView themeHeader = makeText("COLOUR SCHEME", 13, fgSub);
        themeHeader.setPadding(0, dp(20), 0, dp(4));
        root.addView(themeHeader);

        MetroThemePickerView picker = new MetroThemePickerView(this, new MetroThemePickerView.OnThemeChangedListener() {
            @Override
            public void onThemeChanged(String accentKey, boolean darkTheme) {
                sendBroadcast(new Intent(LockThemeReceiver.ACTION_LOCK_THEME_REFRESH));
                rebuildUi();
            }
        });
        root.addView(picker);

        final boolean sync = MetroTheme.isSyncEnabled(this);
        TextView syncBtn = makeRowBtn(
                "Sync colour scheme with Metro Launcher & Keyboard: " + (sync ? "ON" : "OFF"),
                sync ? accent : surface,
                sync ? onAccent : fg);
        syncBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MetroTheme.setSyncEnabled(LockSettingsActivity.this, !sync);
                rebuildUi();
            }
        });
        root.addView(syncBtn);

        setContentView(scroll);
    }

    private void showSetCredentialDialog(final boolean isPin) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(12), dp(18), dp(6));

        final EditText first = new EditText(this);
        first.setHint(isPin ? "Enter 4-8 digit PIN" : "Enter alphanumeric password");
        first.setInputType(isPin
                ? (InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD)
                : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
        first.setTypeface(MetroFonts.light(this));
        box.addView(first);

        final EditText confirm = new EditText(this);
        confirm.setHint(isPin ? "Confirm PIN" : "Confirm password");
        confirm.setInputType(first.getInputType());
        confirm.setTypeface(MetroFonts.light(this));
        box.addView(confirm);

        new AlertDialog.Builder(this)
                .setTitle(isPin ? "Set Metro PIN" : "Set Alphanumeric Password")
                .setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String a = first.getText().toString();
                        String b = confirm.getText().toString();
                        if (isPin && (a.length() < 4 || a.length() > 12 || !a.matches("\\d+"))) {
                            Toast.makeText(LockSettingsActivity.this, "PIN must be 4-12 digits", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (!isPin && a.length() < 4) {
                            Toast.makeText(LockSettingsActivity.this, "Password must be at least 4 characters", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (!a.equals(b)) {
                            Toast.makeText(LockSettingsActivity.this, "Entries do not match", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        LockPrefs.saveCredential(LockSettingsActivity.this,
                                isPin ? LockPrefs.MODE_PIN : LockPrefs.MODE_PASSWORD, a);
                        Toast.makeText(LockSettingsActivity.this,
                                isPin ? "Metro PIN saved" : "Alphanumeric password saved", Toast.LENGTH_SHORT).show();
                        rebuildUi();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showUserNameDialog() {
        final EditText input = new EditText(this);
        input.setText(LockPrefs.getUserName(this));
        input.setTypeface(MetroFonts.light(this));
        new AlertDialog.Builder(this)
                .setTitle("Sign-In Display Name")
                .setView(input)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        LockPrefs.setUserName(LockSettingsActivity.this, input.getText().toString());
                        rebuildUi();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_LOCK_PHOTO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            String path = copyUriToInternal(data.getData(), "lockscreen_photo.jpg");
            if (path != null) {
                LockPrefs.setPhotoPath(this, path);
                LockPrefs.setBgMode(this, LockPrefs.BG_PHOTO);
                Toast.makeText(this, "Lock screen photo updated", Toast.LENGTH_SHORT).show();
                rebuildUi();
            } else {
                Toast.makeText(this, "Unable to read selected photo", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private String copyUriToInternal(Uri uri, String filename) {
        InputStream in = null;
        FileOutputStream out = null;
        try {
            in = getContentResolver().openInputStream(uri);
            if (in == null) {
                Cursor c = getContentResolver().query(uri, new String[] { MediaStore.Images.Media.DATA }, null, null, null);
                if (c != null && c.moveToFirst()) {
                    String path = c.getString(0);
                    c.close();
                    return path;
                }
                if (c != null) c.close();
                return null;
            }
            File dest = new File(getFilesDir(), filename);
            out = new FileOutputStream(dest);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
            return dest.getAbsolutePath();
        } catch (Throwable e) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
            try { if (out != null) out.close(); } catch (Throwable ignored) {}
        }
    }

    private View makeSecBtn(String label, String key, String active,
            int accent, int onAccent, int surface, int fg, final Runnable onClick) {
        boolean sel = key.equals(active);
        TextView tv = makeFlatBtn(label, sel ? accent : surface, sel ? onAccent : fg);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClick.run(); }
        });
        return tv;
    }

    private View makeBgChip(String label, final String key, String active,
            int accent, int onAccent, int surface, int fg) {
        boolean sel = key.equals(active);
        TextView tv = makeFlatBtn(label, sel ? accent : surface, sel ? onAccent : fg);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LockPrefs.setBgMode(LockSettingsActivity.this, key);
                rebuildUi();
            }
        });
        return tv;
    }

    private View makeGap(int dpVal) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(dpVal), 1));
        return v;
    }

    private TextView makeFlatBtn(String text, int bg, int fg) {
        TextView tv = makeText(text, 15, fg);
        tv.setBackgroundColor(bg);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), dp(12), dp(10), dp(12));
        return tv;
    }

    private TextView makeRowBtn(String text, int bg, int fg) {
        TextView tv = makeText(text, 16, fg);
        tv.setBackgroundColor(bg);
        tv.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        tv.setLayoutParams(lp);
        return tv;
    }

    private TextView makeText(String text, int sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(MetroFonts.light(this));
        return tv;
    }
}
