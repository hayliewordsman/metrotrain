package com.metrosuite.calculator;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

import org.javia.arity.Symbols;
import org.javia.arity.SyntaxException;
import org.javia.arity.Util;

import java.util.ArrayList;
import java.util.List;

/**
 * Metro Calculator for Android 4.2.2 (API 17) powered by AOSP 4.2.2's Arity symbolic math engine:
 * - Portrait: Windows Phone 8 flat tile calculator (Standard + toggleable Scientific drawer & History)
 * - Landscape: Windows 8 Scientific Calculator (side-by-side Scientific + Standard keypad + History ribbon)
 * - Uses Zanfardino Sans Light & shared 20 WP8 accent colour schemes + Dark/Light themes
 */
public class CalculatorActivity extends Activity {

    private final Symbols symbols = new Symbols();
    private final StringBuilder expression = new StringBuilder();
    private final List<String> history = new ArrayList<String>();

    private boolean degreeMode = true;
    private boolean showSciPortrait = false;
    private boolean showHistory = false;
    private boolean justEvaluated = false;
    private double memoryValue = 0.0;
    private boolean hasMemory = false;

    private TextView exprTv;
    private TextView resultTv;
    private TextView degRadTv;
    private TextView memBadgeTv;
    private LinearLayout historyListContainer;

    private final BroadcastReceiver themeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            buildUi();
            updateDisplay();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        updateDisplay();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(themeReceiver, new IntentFilter(CalcThemeReceiver.ACTION_CALC_REFRESH));
        buildUi();
        updateDisplay();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(themeReceiver); } catch (Throwable ignored) {}
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        buildUi();
        updateDisplay();
    }

    private boolean isLandscape() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                || dm.widthPixels > dm.heightPixels;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void buildUi() {
        final boolean landscape = isLandscape();
        final int bg = MetroTheme.getBackgroundColor(this);
        final int surface = MetroTheme.getSurfaceColor(this);
        final int elevated = MetroTheme.getElevatedSurfaceColor(this);
        final int fg = MetroTheme.getPrimaryTextColor(this);
        final int fgSub = MetroTheme.getSecondaryTextColor(this);
        final int accent = MetroTheme.getAccentColor(this);
        final int onAccent = MetroTheme.contrastTextColor(accent);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(12), dp(10), dp(12), dp(12));

        // Top Metro Chrome Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(4), 0, dp(4), dp(6));

        TextView title = makeText(landscape ? "CALCULATOR — SCIENTIFIC" : "CALCULATOR", 13, accent);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topBar.addView(title);

        memBadgeTv = makeText("M", 13, accent);
        memBadgeTv.setPadding(dp(8), dp(4), dp(8), dp(4));
        memBadgeTv.setVisibility(hasMemory ? View.VISIBLE : View.GONE);
        topBar.addView(memBadgeTv);

        degRadTv = makeText(degreeMode ? "DEG" : "RAD", 13, fgSub);
        degRadTv.setPadding(dp(10), dp(4), dp(10), dp(4));
        degRadTv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                degreeMode = !degreeMode;
                degRadTv.setText(degreeMode ? "DEG" : "RAD");
                updateDisplay();
            }
        });
        topBar.addView(degRadTv);

        if (!landscape) {
            TextView sciBtn = makeText(showSciPortrait ? "std" : "sci", 14, showSciPortrait ? accent : fgSub);
            sciBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
            sciBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showSciPortrait = !showSciPortrait;
                    buildUi();
                    updateDisplay();
                }
            });
            topBar.addView(sciBtn);
        }

        TextView histBtn = makeText("history", 14, showHistory ? accent : fgSub);
        histBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        histBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showHistory = !showHistory;
                buildUi();
                updateDisplay();
            }
        });
        topBar.addView(histBtn);

        TextView themeBtn = makeText("theme", 14, fgSub);
        themeBtn.setPadding(dp(10), dp(4), dp(4), dp(4));
        themeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(CalculatorActivity.this, CalcSettingsActivity.class));
            }
        });
        topBar.addView(themeBtn);
        root.addView(topBar);

        // Display Panel
        LinearLayout display = new LinearLayout(this);
        display.setOrientation(LinearLayout.VERTICAL);
        display.setBackgroundColor(surface);
        display.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.bottomMargin = dp(8);
        display.setLayoutParams(dlp);

        exprTv = makeText("", landscape ? 24 : 26, fgSub);
        exprTv.setGravity(Gravity.RIGHT);
        exprTv.setSingleLine(true);
        display.addView(exprTv);

        resultTv = makeText("0", landscape ? 44 : 52, fg);
        resultTv.setGravity(Gravity.RIGHT);
        resultTv.setSingleLine(true);
        display.addView(resultTv);
        root.addView(display);

        // Optional History Drawer
        if (showHistory) {
            ScrollView histScroll = new ScrollView(this);
            histScroll.setBackgroundColor(surface);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(landscape ? 90 : 120));
            hlp.bottomMargin = dp(8);
            histScroll.setLayoutParams(hlp);
            historyListContainer = new LinearLayout(this);
            historyListContainer.setOrientation(LinearLayout.VERTICAL);
            historyListContainer.setPadding(dp(14), dp(8), dp(14), dp(8));
            histScroll.addView(historyListContainer);
            root.addView(histScroll);
            populateHistory();
        } else {
            historyListContainer = null;
        }

        // Main Keypad Area
        LinearLayout keypadHost = new LinearLayout(this);
        keypadHost.setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        keypadHost.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (landscape) {
            // Windows 8 Landscape Scientific Left Panel + Standard Right Panel
            LinearLayout sciPanel = buildScientificGrid(elevated, fg, accent, onAccent);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.0f);
            slp.rightMargin = dp(8);
            sciPanel.setLayoutParams(slp);
            keypadHost.addView(sciPanel);

            LinearLayout stdPanel = buildStandardGrid(surface, elevated, fg, accent, onAccent);
            stdPanel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.35f));
            keypadHost.addView(stdPanel);
        } else {
            if (showSciPortrait) {
                LinearLayout sciStrip = buildCompactSciStrip(elevated, fg);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                slp.bottomMargin = dp(6);
                sciStrip.setLayoutParams(slp);
                keypadHost.addView(sciStrip);
            }
            LinearLayout stdPanel = buildStandardGrid(surface, elevated, fg, accent, onAccent);
            stdPanel.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            keypadHost.addView(stdPanel);
        }

        root.addView(keypadHost);
        setContentView(root);
    }

    private LinearLayout buildScientificGrid(int keyBg, int fg, int accent, int onAccent) {
        String[][] rows = new String[][] {
            { "MC", "MR", "M+" },
            { "sin", "cos", "tan" },
            { "ln", "log", "√" },
            { "(", ")", "^" },
            { "π", "e", "!" }
        };
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < rows.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            if (r < rows.length - 1) rlp.bottomMargin = dp(6);
            row.setLayoutParams(rlp);
            for (int c = 0; c < rows[r].length; c++) {
                final String k = rows[r][c];
                View btn = makeKeyButton(k, 20, keyBg, fg, accent, onAccent);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (c < rows[r].length - 1) blp.rightMargin = dp(6);
                btn.setLayoutParams(blp);
                row.addView(btn);
            }
            col.addView(row);
        }
        return col;
    }

    private LinearLayout buildCompactSciStrip(int keyBg, int fg) {
        String[][] rows = new String[][] {
            { "sin", "cos", "tan", "ln", "log" },
            { "(", ")", "√", "^", "π" }
        };
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < rows.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
            if (r == 0) rlp.bottomMargin = dp(6);
            row.setLayoutParams(rlp);
            for (int c = 0; c < rows[r].length; c++) {
                View btn = makeKeyButton(rows[r][c], 17, keyBg, fg, accent, onAccent);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (c < rows[r].length - 1) blp.rightMargin = dp(6);
                btn.setLayoutParams(blp);
                row.addView(btn);
            }
            wrap.addView(row);
        }
        return wrap;
    }

    private LinearLayout buildStandardGrid(int numBg, int opBg, int fg, int accent, int onAccent) {
        String[][] rows = new String[][] {
            { "C", "⌫", "%", "÷" },
            { "7", "8", "9", "×" },
            { "4", "5", "6", "−" },
            { "1", "2", "3", "+" },
            { "±", "0", ".", "=" }
        };
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r < rows.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            if (r < rows.length - 1) rlp.bottomMargin = dp(6);
            row.setLayoutParams(rlp);
            for (int c = 0; c < 4; c++) {
                String k = rows[r][c];
                boolean isEq = "=".equals(k);
                boolean isOp = (r == 0 || c == 3);
                int bg = isEq ? accent : (isOp ? opBg : numBg);
                int textCol = isEq ? onAccent : fg;
                View btn = makeKeyButton(k, isEq ? 30 : 25, bg, textCol, accent, onAccent);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (c < 3) blp.rightMargin = dp(6);
                btn.setLayoutParams(blp);
                row.addView(btn);
            }
            col.addView(row);
        }
        return col;
    }

    private View makeKeyButton(final String label, int sp, final int normalBg, final int normalFg,
            final int accent, final int onAccent) {
        if ("⌫".equals(label)) {
            // Zanfardino Sans and the Android 4.2.2 system fonts have no U+232B glyph, so the
            // backspace key is drawn on a canvas instead of showing an empty/missing symbol.
            final android.widget.FrameLayout box = new android.widget.FrameLayout(this);
            box.setBackgroundColor(normalBg);
            final com.metrosuite.theme.MetroGlyphView glyph = new com.metrosuite.theme.MetroGlyphView(
                    this, com.metrosuite.theme.MetroGlyphView.GLYPH_BACKSPACE, normalFg);
            int size = dp(Math.max(26, sp + 10));
            box.addView(glyph, new android.widget.FrameLayout.LayoutParams(size, size, Gravity.CENTER));
            box.setContentDescription("backspace");
            box.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    if (event.getAction() == MotionEvent.ACTION_DOWN) {
                        box.setBackgroundColor(accent);
                        glyph.setGlyph(com.metrosuite.theme.MetroGlyphView.GLYPH_BACKSPACE, onAccent);
                    } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                        box.setBackgroundColor(normalBg);
                        glyph.setGlyph(com.metrosuite.theme.MetroGlyphView.GLYPH_BACKSPACE, normalFg);
                    }
                    return false;
                }
            });
            box.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { onKeyPress(label); }
            });
            box.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) { onKeyPress("C"); return true; }
            });
            return box;
        }
        final TextView tv = makeText(label, sp, normalFg);
        tv.setBackgroundColor(normalBg);
        tv.setGravity(Gravity.CENTER);
        tv.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    tv.setBackgroundColor(accent);
                    tv.setTextColor(onAccent);
                } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                    tv.setBackgroundColor(normalBg);
                    tv.setTextColor(normalFg);
                }
                return false;
            }
        });
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onKeyPress(label);
            }
        });
        return tv;
    }

    private void onKeyPress(String k) {
        if ("C".equals(k)) {
            expression.setLength(0);
            justEvaluated = false;
        } else if ("⌫".equals(k)) {
            if (expression.length() > 0) {
                expression.deleteCharAt(expression.length() - 1);
            }
            justEvaluated = false;
        } else if ("=".equals(k)) {
            evaluateFinal();
            return;
        } else if ("±".equals(k)) {
            if (expression.length() > 0) {
                if (expression.charAt(0) == '-') expression.deleteCharAt(0);
                else expression.insert(0, '-');
            } else {
                expression.append('-');
            }
            justEvaluated = false;
        } else if ("MC".equals(k)) {
            memoryValue = 0.0;
            hasMemory = false;
            if (memBadgeTv != null) memBadgeTv.setVisibility(View.GONE);
            return;
        } else if ("MR".equals(k)) {
            if (hasMemory) {
                if (justEvaluated) expression.setLength(0);
                expression.append(formatNumber(memoryValue));
                justEvaluated = false;
            }
        } else if ("M+".equals(k)) {
            Double val = tryEval(expression.toString());
            if (val != null) {
                memoryValue += val;
                hasMemory = true;
                if (memBadgeTv != null) memBadgeTv.setVisibility(View.VISIBLE);
            }
            return;
        } else if ("sin".equals(k) || "cos".equals(k) || "tan".equals(k)
                || "ln".equals(k) || "log".equals(k) || "√".equals(k)) {
            if (justEvaluated) {
                expression.setLength(0);
                justEvaluated = false;
            }
            expression.append("√".equals(k) ? "sqrt(" : (k + "("));
        } else {
            boolean isOp = "+".equals(k) || "−".equals(k) || "×".equals(k)
                    || "÷".equals(k) || "^".equals(k) || "%".equals(k) || "!".equals(k);
            if (justEvaluated && !isOp) {
                expression.setLength(0);
            }
            justEvaluated = false;
            expression.append(k);
        }
        updateDisplay();
    }

    private void evaluateFinal() {
        String raw = expression.toString().trim();
        if (raw.length() == 0) return;
        Double val = tryEval(raw);
        if (val == null || Double.isNaN(val) || Double.isInfinite(val)) {
            if (resultTv != null) resultTv.setText("Error");
            return;
        }
        String formatted = formatNumber(val);
        history.add(0, raw + " = " + formatted);
        while (history.size() > 30) history.remove(history.size() - 1);
        expression.setLength(0);
        expression.append(formatted);
        justEvaluated = true;
        if (exprTv != null) exprTv.setText(raw + " =");
        if (resultTv != null) resultTv.setText(formatted);
        populateHistory();
    }

    private void updateDisplay() {
        String raw = expression.toString();
        if (exprTv != null) exprTv.setText(raw);
        if (raw.length() == 0) {
            if (resultTv != null) resultTv.setText("0");
            return;
        }
        Double live = tryEval(raw);
        if (live != null && !Double.isNaN(live) && !Double.isInfinite(live)) {
            if (resultTv != null) resultTv.setText(formatNumber(live));
        } else {
            if (resultTv != null) resultTv.setText(raw);
        }
    }

    private Double tryEval(String raw) {
        if (raw == null || raw.trim().length() == 0) return null;
        try {
            String normalized = raw
                    .replace('×', '*')
                    .replace('÷', '/')
                    .replace('−', '-')
                    .replace("π", "pi")
                    .replace("√", "sqrt");
            // Balance unclosed parentheses gracefully for live preview
            int open = 0;
            for (int i = 0; i < normalized.length(); i++) {
                char c = normalized.charAt(i);
                if (c == '(') open++;
                else if (c == ')') open--;
            }
            StringBuilder sb = new StringBuilder(normalized);
            while (open > 0) {
                sb.append(')');
                open--;
            }
            String expr = sb.toString();
            if (degreeMode) {
                // Convert sin/cos/tan inputs from degrees to radians for AOSP Arity engine
                expr = expr.replace("sin(", "sind(")
                           .replace("cos(", "cosd(")
                           .replace("tan(", "tand(");
            }
            return symbols.eval(expr);
        } catch (SyntaxException e) {
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    private String formatNumber(double v) {
        if (Math.abs(v) < 1e-12) v = 0.0;
        String s = Util.doubleToString(v, 12);
        if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
        return s;
    }

    private void populateHistory() {
        if (historyListContainer == null) return;
        historyListContainer.removeAllViews();
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        if (history.isEmpty()) {
            historyListContainer.addView(makeText("No calculations yet", 14, fgSub));
            return;
        }
        for (final String entry : history) {
            TextView tv = makeText(entry, 16, fg);
            tv.setGravity(Gravity.RIGHT);
            tv.setPadding(0, dp(3), 0, dp(3));
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int eq = entry.lastIndexOf('=');
                    if (eq >= 0) {
                        expression.setLength(0);
                        expression.append(entry.substring(eq + 1).trim());
                        justEvaluated = false;
                        updateDisplay();
                    }
                }
            });
            historyListContainer.addView(tv);
        }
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
