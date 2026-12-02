package com.metrosuite.files;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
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
import com.metrosuite.theme.MetroGlyphView;
import com.metrosuite.theme.MetroTheme;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;

/** Built-in Metro text viewer / editor (ES Note Editor equivalent) for small text files. */
public class TextEditorActivity extends Activity {

    private static final int MAX_BYTES = 2 * 1024 * 1024;

    private File file;
    private EditText editor;
    private TextView titleTv;
    private boolean dirty = false;
    private boolean monospace = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Uri data = getIntent() != null ? getIntent().getData() : null;
        if (data == null || data.getPath() == null) {
            finish();
            return;
        }
        file = new File(data.getPath());
        buildUi();
        String text;
        try {
            text = file.exists() ? FileOps.readText(file, MAX_BYTES) : "";
        } catch (Throwable t) {
            Toast.makeText(this, "Can't open: " + t.getMessage(), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        editor.setText(text);
        dirty = false;
        updateTitle();
        if (!file.canWrite() && file.exists()) {
            editor.setKeyListener(null);
            Toast.makeText(this, "Read-only file", Toast.LENGTH_SHORT).show();
        }
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void buildUi() {
        int bg = MetroTheme.getBackgroundColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);
        int surface = MetroTheme.getSurfaceColor(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(14), dp(10), dp(14), dp(10));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        MetroGlyphView back = new MetroGlyphView(this, MetroGlyphView.GLYPH_BACK, fg);
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onBackPressed(); }
        });
        top.addView(back);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(8), 0, 0, 0);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(makeText("METRO NOTE EDITOR", 12, accent));
        titleTv = makeText(file.getName(), 20, fg);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        col.addView(titleTv);
        top.addView(col);
        TextView font = makeText("font", 15, fgSub);
        font.setPadding(dp(10), dp(6), dp(10), dp(6));
        font.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                monospace = !monospace;
                editor.setTypeface(monospace ? Typeface.MONOSPACE : MetroFonts.light(TextEditorActivity.this));
            }
        });
        top.addView(font);
        TextView save = makeText("save", 15, MetroTheme.contrastTextColor(accent));
        save.setBackgroundColor(accent);
        save.setPadding(dp(14), dp(7), dp(14), dp(7));
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { save(false); }
        });
        top.addView(save);
        root.addView(top);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        slp.topMargin = dp(10);
        sv.setLayoutParams(slp);
        editor = new EditText(this);
        editor.setGravity(Gravity.TOP | Gravity.LEFT);
        editor.setBackgroundColor(surface);
        editor.setTextColor(fg);
        editor.setTypeface(MetroFonts.light(this));
        editor.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        editor.setPadding(dp(10), dp(10), dp(10), dp(10));
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setHorizontallyScrolling(false);
        editor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                if (!dirty) {
                    dirty = true;
                    updateTitle();
                }
            }
        });
        sv.addView(editor, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(sv);
        setContentView(root);
    }

    private void updateTitle() {
        titleTv.setText((dirty ? "* " : "") + file.getName());
    }

    private boolean save(boolean thenFinish) {
        OutputStreamWriter w = null;
        try {
            w = new OutputStreamWriter(new FileOutputStream(file), "UTF-8");
            w.write(editor.getText().toString());
            w.flush();
            dirty = false;
            updateTitle();
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
            if (thenFinish) finish();
            return true;
        } catch (Throwable t) {
            Toast.makeText(this, "Save failed: " + t.getMessage(), Toast.LENGTH_LONG).show();
            return false;
        } finally {
            try { if (w != null) w.close(); } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onBackPressed() {
        if (!dirty) {
            super.onBackPressed();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Save changes to " + file.getName() + "?")
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { save(true); }
                })
                .setNegativeButton("Discard", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { finish(); }
                })
                .setNeutralButton("Cancel", null).show();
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
