package com.metrosuite.theme;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Reusable Windows Phone 8 / Metro colour scheme selector widget:
 * - Dark / Light background switcher
 * - 20 WP8 accent colour swatches in a crisp flat Metro grid
 * - Styled with Zanfardino Sans Light
 */
public class MetroThemePickerView extends LinearLayout {

    public interface OnThemeChangedListener {
        void onThemeChanged(String accentKey, boolean darkTheme);
    }

    private final OnThemeChangedListener listener;
    private String selectedAccent;
    private boolean darkTheme;

    public MetroThemePickerView(Context context, OnThemeChangedListener listener) {
        super(context);
        this.listener = listener;
        this.selectedAccent = MetroTheme.getAccentKey(context);
        this.darkTheme = MetroTheme.isDarkTheme(context);
        setOrientation(VERTICAL);
        rebuild();
    }

    public void refreshFromPrefs() {
        this.selectedAccent = MetroTheme.getAccentKey(getContext());
        this.darkTheme = MetroTheme.isDarkTheme(getContext());
        rebuild();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void rebuild() {
        removeAllViews();
        final Context ctx = getContext();
        final int textPrimary = darkTheme ? 0xFFFFFFFF : 0xFF000000;
        final int textSecondary = darkTheme ? 0xFFB0B0B0 : 0xFF555555;
        final int accentColor = MetroTheme.findAccent(selectedAccent).color;

        // Background section header
        TextView bgHeader = makeLabel("BACKGROUND", 13, textSecondary);
        bgHeader.setPadding(0, dp(4), 0, dp(8));
        addView(bgHeader);

        // Dark / Light flat Metro buttons
        LinearLayout modeRow = new LinearLayout(ctx);
        modeRow.setOrientation(HORIZONTAL);
        LayoutParams rowLp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        rowLp.bottomMargin = dp(20);
        modeRow.setLayoutParams(rowLp);

        modeRow.addView(makeModeButton("dark", true, darkTheme, accentColor));
        View gap = new View(ctx);
        gap.setLayoutParams(new LayoutParams(dp(10), 1));
        modeRow.addView(gap);
        modeRow.addView(makeModeButton("light", false, !darkTheme, accentColor));
        addView(modeRow);

        // Accent colour section header
        MetroTheme.AccentColor current = MetroTheme.findAccent(selectedAccent);
        TextView accentHeader = makeLabel("ACCENT COLOUR — " + current.label.toUpperCase(), 13, textSecondary);
        accentHeader.setPadding(0, 0, 0, dp(10));
        addView(accentHeader);

        // 5 columns x 4 rows flat Metro swatches
        int cols = 5;
        int total = MetroTheme.ACCENTS.length;
        int rows = (total + cols - 1) / cols;
        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(HORIZONTAL);
            LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
            rlp.bottomMargin = dp(8);
            row.setLayoutParams(rlp);

            for (int c = 0; c < cols; c++) {
                int idx = r * cols + c;
                if (idx < total) {
                    final MetroTheme.AccentColor ac = MetroTheme.ACCENTS[idx];
                    SwatchView swatch = new SwatchView(ctx, ac.color, ac.key.equals(selectedAccent), textPrimary);
                    LayoutParams slp = new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                    if (c < cols - 1) slp.rightMargin = dp(8);
                    swatch.setLayoutParams(slp);
                    swatch.setContentDescription(ac.label);
                    swatch.setOnClickListener(new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            selectedAccent = ac.key;
                            MetroTheme.saveTheme(ctx, selectedAccent, darkTheme, true);
                            rebuild();
                            if (listener != null) {
                                listener.onThemeChanged(selectedAccent, darkTheme);
                            }
                        }
                    });
                    row.addView(swatch);
                } else {
                    View spacer = new View(ctx);
                    spacer.setLayoutParams(new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
                    row.addView(spacer);
                }
            }
            addView(row);
        }
    }

    private TextView makeLabel(String text, int sp, int color) {
        TextView tv = new TextView(getContext());
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(MetroFonts.light(getContext()));
        return tv;
    }

    private View makeModeButton(String title, final boolean isDarkOption, boolean selected, int accentColor) {
        final Context ctx = getContext();
        TextView btn = new TextView(ctx);
        btn.setText(title);
        btn.setGravity(Gravity.CENTER);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        btn.setTypeface(MetroFonts.light(ctx));
        int bg = selected ? accentColor : (darkTheme ? 0xFF222222 : 0xFFE2E2E2);
        int fg = selected ? MetroTheme.contrastTextColor(accentColor) : (darkTheme ? 0xFFFFFFFF : 0xFF000000);
        btn.setBackgroundColor(bg);
        btn.setTextColor(fg);
        LayoutParams lp = new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        btn.setLayoutParams(lp);
        btn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (darkTheme != isDarkOption) {
                    darkTheme = isDarkOption;
                    MetroTheme.saveTheme(ctx, selectedAccent, darkTheme, true);
                    rebuild();
                    if (listener != null) {
                        listener.onThemeChanged(selectedAccent, darkTheme);
                    }
                }
            }
        });
        return btn;
    }

    private static final class SwatchView extends View {
        private final int color;
        private final boolean selected;
        private final int borderColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        SwatchView(Context ctx, int color, boolean selected, int borderColor) {
            super(ctx);
            this.color = color;
            this.selected = selected;
            this.borderColor = borderColor;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            canvas.drawRect(0, 0, w, h, paint);

            if (selected) {
                float stroke = Math.max(4f, getResources().getDisplayMetrics().density * 3f);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(stroke);
                paint.setColor(borderColor);
                float half = stroke / 2f;
                canvas.drawRect(new RectF(half, half, w - half, h - half), paint);
            }
        }
    }
}
