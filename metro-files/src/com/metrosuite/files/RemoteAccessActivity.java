package com.metrosuite.files;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroGlyphView;
import com.metrosuite.theme.MetroTheme;

/** Remote access (ES "Remote manager"): start / stop the Wi-Fi FTP server and configure it. */
public class RemoteAccessActivity extends Activity {

    private TextView status, address, toggle;
    private EditText portIn, userIn, passIn;
    private CheckBox readOnly;

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { refresh(); }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(stateReceiver, new IntentFilter(FtpServerService.ACTION_STATE));
        refresh();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(stateReceiver); } catch (Throwable ignored) {}
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void buildUi() {
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(MetroTheme.getBackgroundColor(this));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(10), dp(18), dp(18));
        sv.addView(root);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        MetroGlyphView back = new MetroGlyphView(this, MetroGlyphView.GLYPH_BACK, fg);
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        top.addView(back);
        TextView hdr = makeText("METRO FILES", 13, accent);
        hdr.setPadding(dp(8), 0, 0, 0);
        top.addView(hdr);
        root.addView(top);
        root.addView(makeText("remote access", 40, fg));
        root.addView(makeText("Share " + Environment.getExternalStorageDirectory().getAbsolutePath()
                + " over Wi-Fi. On your PC, type the address below into the Windows Explorer / Finder address bar or FileZilla.", 15, fgSub));

        status = makeText("", 18, fg);
        status.setPadding(0, dp(18), 0, dp(2));
        root.addView(status);
        address = makeText("", 30, accent);
        address.setTextIsSelectable(true);
        root.addView(address);

        toggle = makeText("", 18, MetroTheme.contrastTextColor(accent));
        toggle.setBackgroundColor(accent);
        toggle.setGravity(Gravity.CENTER);
        toggle.setPadding(dp(12), dp(14), dp(12), dp(14));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(16);
        tlp.bottomMargin = dp(20);
        toggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleServer(); }
        });
        root.addView(toggle, tlp);

        root.addView(makeText("SETTINGS (applied next time the server starts)", 12, fgSub));
        portIn = field(root, "port (1025-65535)", String.valueOf(FilesPrefs.ftpPort(this)), InputType.TYPE_CLASS_NUMBER);
        userIn = field(root, "user name (leave empty for anonymous access)", FilesPrefs.ftpUser(this), InputType.TYPE_CLASS_TEXT);
        passIn = field(root, "password", FilesPrefs.ftpPassword(this),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        readOnly = new CheckBox(this);
        readOnly.setText("read-only (PC can download but not change files)");
        readOnly.setTextColor(fg);
        readOnly.setTypeface(MetroFonts.light(this));
        readOnly.setChecked(FilesPrefs.ftpReadOnly(this));
        root.addView(readOnly);
        TextView note = makeText("Anyone on the same Wi-Fi network can connect while this is on unless you set a "
                + "user name and password. FTP is not encrypted, so only use it on networks you trust.", 13, fgSub);
        note.setPadding(0, dp(12), 0, 0);
        root.addView(note);
        setContentView(sv);
    }

    private EditText field(LinearLayout root, String hint, String value, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setTypeface(MetroFonts.light(this));
        e.setTextColor(MetroTheme.getPrimaryTextColor(this));
        e.setHintTextColor(MetroTheme.getSecondaryTextColor(this));
        root.addView(e);
        return e;
    }

    private void saveSettings() {
        int port;
        try { port = Integer.parseInt(portIn.getText().toString().trim()); } catch (Throwable t) { port = 2121; }
        if (port < 1025 || port > 65535) port = 2121;
        String u = userIn.getText().toString().trim();
        String p = passIn.getText().toString();
        if (u.length() > 0 && p.length() == 0) {
            Toast.makeText(this, "Set a password, or clear the user name for anonymous access", Toast.LENGTH_LONG).show();
        }
        FilesPrefs.setFtp(this, port, u, p, readOnly.isChecked());
    }

    private void toggleServer() {
        if (FtpServerService.isRunning()) {
            startService(new Intent(this, FtpServerService.class).setAction(FtpServerService.ACTION_STOP));
        } else {
            saveSettings();
            if (FtpServerService.localIp(this) == null) {
                Toast.makeText(this, "Connect to Wi-Fi first", Toast.LENGTH_LONG).show();
            }
            startService(new Intent(this, FtpServerService.class).setAction(FtpServerService.ACTION_START));
        }
        status.postDelayed(new Runnable() { @Override public void run() { refresh(); } }, 600);
    }

    private void refresh() {
        boolean on = FtpServerService.isRunning();
        status.setText(on ? "Remote access is on" : (FtpServerService.lastError() != null ? FtpServerService.lastError() : "Remote access is off"));
        address.setText(on ? FtpServerService.url() : "");
        address.setVisibility(on ? View.VISIBLE : View.GONE);
        toggle.setText(on ? "turn off" : "turn on");
        boolean editable = !on;
        portIn.setEnabled(editable);
        userIn.setEnabled(editable);
        passIn.setEnabled(editable);
        readOnly.setEnabled(editable);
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
