/* Copyright (c) 2026 Rezoss, ssch71
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.mesalabs.unica.m3e;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * UI kit for UN1CA's own Settings activities (plain Views). Draws them like
 * the stock UN1CA / One UI Settings screens: a toolbar with a back button,
 * grey category headers, rounded list cards with inset dividers, the One UI
 * switch and pill buttons in the One UI accent colour.
 *
 * The class keeps its historical name and public API so the activities built
 * against it (quick tiles, battery, GPU, troubleshooting, power schedule) pick
 * up the stock look without being recompiled.
 */
public final class M3 {
    public static final int OK = 0, BAD = 1, OFF = 2, INFO = 3;
    public static final int FILLED = 0, TONAL = 1, OUTLINED = 2, TEXT = 3, DANGER = 4, TERTIARY = 5, ON_CARD = 6;
    public static final int TONE_SC = 0, TONE_OK = 1, TONE_BAD = 2, TONE_OFF = 3, TONE_TC = 4, TONE_ROW = 5;

    private static final float CARD_RADIUS = 26;

    public final Activity a;
    public final boolean dark;
    public final int primary, onPrimary, pc, onPc, sc, onSc, tc, onTc, tertiary, onTertiary;
    public final int page, row, on, onVar, outline, outVar, sHigh, sTop;
    public final int error, onError, ec, onEc, ok, okc, onOkc;
    private final int divider;
    private final boolean transparent;
    private final int rowAlpha;
    private ScrollView scroll;

    public M3(Activity activity) {
        a = activity;
        dark = (a.getResources().getConfiguration().uiMode & 0x30) == 0x20;
        // One UI Settings palette: neutral surfaces, blue accent, no wallpaper tones.
        primary = dark ? 0xff3e91ff : 0xff0381fe;
        onPrimary = 0xffffffff;
        page = dark ? 0xff000000 : 0xfff2f2f2;
        row = dark ? 0xff171717 : 0xfffcfcfc;
        on = dark ? 0xfffafafa : 0xff000000;
        onVar = dark ? 0xff9e9e9e : 0xff737373;
        sc = dark ? 0xff262626 : 0xffe9e9e9;
        onSc = on;
        pc = row;
        onPc = on;
        tc = sc;
        onTc = on;
        tertiary = primary;
        onTertiary = onPrimary;
        outline = onVar;
        outVar = dark ? 0xff3a3a3a : 0xffd6d6d6;
        sHigh = sc;
        sTop = dark ? 0xff303030 : 0xffe0e0e0;
        divider = dark ? 0x26ffffff : 0x1a000000;
        error = dark ? 0xfff26b6b : 0xffe0393e;
        onError = 0xffffffff;
        ec = dark ? 0xff3a1b1b : 0xfffde6e6;
        onEc = dark ? 0xffffb4ab : 0xffb3261e;
        ok = dark ? 0xff5cc77d : 0xff1e8e3e;
        okc = dark ? 0xff16301f : 0xffe2f4e7;
        onOkc = dark ? 0xff9fe3b2 : 0xff145c2a;
        transparent = Settings.System.getInt(a.getContentResolver(), "unica_settings_bg_transparency_enabled", 0) != 0;
        int level = Math.max(70, Math.min(100, Settings.System.getInt(a.getContentResolver(), "unica_settings_bg_transparency_level", 70)));
        rowAlpha = transparent ? 255 - level * 255 / 100 : 255;
    }

    public int dp(float value) {
        return Math.round(value * a.getResources().getDisplayMetrics().density);
    }

    private int surface(int color) {
        return rowAlpha == 255 ? color : (color & 0xffffff) | (rowAlpha << 24);
    }

    // ------------------------------------------------------------------ page

    /** Window background, toolbar with a back button and a scrolling content column. */
    public LinearLayout scaffold(String title, String subtitle) {
        int keep = scroll == null ? 0 : scroll.getScrollY();
        applyWindow();
        if (a.getActionBar() != null) a.getActionBar().hide();
        a.getWindow().setDecorFitsSystemWindows(false);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        if (title != null) {
            a.setTitle(title);
            root.addView(toolbar(title), new LinearLayout.LayoutParams(-1, -2));
        }
        scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(10), 0, dp(10), dp(24));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        a.setContentView(root);
        if (subtitle != null) {
            TextView sub = text(subtitle, 14, onVar, false);
            sub.setPadding(dp(14), dp(4), dp(14), dp(12));
            content.addView(sub);
        }
        if (keep > 0) scroll.post(() -> scroll.scrollTo(0, keep));
        return content;
    }

    private LinearLayout toolbar(String title) {
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPaddingRelative(dp(4), dp(4), dp(24), dp(4));
        bar.setMinimumHeight(dp(64));
        ImageView back = new ImageView(a);
        TypedValue up = new TypedValue();
        Drawable arrow = null;
        if (a.getTheme().resolveAttribute(android.R.attr.homeAsUpIndicator, up, true) && up.resourceId != 0) {
            try {
                arrow = a.getDrawable(up.resourceId).mutate();
                arrow.setTint(on);
            } catch (RuntimeException missing) {
                arrow = null;
            }
        }
        if (arrow != null) {
            back.setImageDrawable(arrow);
            back.setScaleType(ImageView.ScaleType.CENTER);
            arrow.setAutoMirrored(true);
        }
        back.setContentDescription("Navigate up");
        TypedValue ripple = new TypedValue();
        if (a.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true) && ripple.resourceId != 0)
            back.setBackgroundResource(ripple.resourceId);
        clickable(back, a::onBackPressed, true);
        bar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView heading = text(title, 20, on, true);
        heading.setSingleLine(true);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setAccessibilityHeading(true);
        heading.setPaddingRelative(dp(8), 0, 0, 0);
        bar.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        return bar;
    }

    public void applyWindow() {
        if (transparent) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
        else a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
        a.getWindow().setFormat(transparent ? PixelFormat.TRANSLUCENT : PixelFormat.OPAQUE);
        a.getWindow().setBackgroundDrawable(new ColorDrawable(transparent ? Color.TRANSPARENT : page));
    }

    // ------------------------------------------------------------------ text

    public TextView text(CharSequence value, float sp, int color, boolean bold) {
        TextView v = new TextView(a);
        v.setText(value);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        v.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY);
        return v;
    }

    /** One UI category header: small grey bold text above a card. */
    public TextView header(ViewGroup parent, String value) {
        TextView v = text(value, 14, onVar, true);
        v.setAccessibilityHeading(true);
        v.setPadding(dp(14), dp(20), dp(14), dp(8));
        parent.addView(v);
        return v;
    }

    /** Supporting description text under a card. */
    public TextView note(ViewGroup parent, String value) {
        TextView v = text(value, 13, onVar, false);
        v.setPadding(dp(14), dp(8), dp(14), dp(4));
        parent.addView(v);
        return v;
    }

    // ------------------------------------------------------------------ shapes

    public GradientDrawable shape(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable shape(int color, float tl, float tr, float br, float bl) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        float a1 = dp(tl), a2 = dp(tr), a3 = dp(br), a4 = dp(bl);
        d.setCornerRadii(new float[] {a1, a1, a2, a2, a3, a3, a4, a4});
        return d;
    }

    /** Pressable surface; dashed draws an empty-slot outline instead of a fill. */
    public Drawable pressable(int color, float radiusDp, boolean dashed) {
        float r = Math.min(radiusDp, CARD_RADIUS);
        GradientDrawable content = shape(dashed ? Color.TRANSPARENT : surface(color), r);
        if (dashed) content.setStroke(dp(1.5f), outVar, dp(6), dp(4));
        return ripple(content, shape(Color.WHITE, r));
    }

    private Drawable ripple(Drawable content, Drawable mask) {
        int tint = (on & 0xffffff) | 0x1f000000;
        return new RippleDrawable(ColorStateList.valueOf(tint), content, mask);
    }

    public Drawable icon(String name, int color, float sizeDp) {
        int id = a.getResources().getIdentifier("ic_unica_m3_" + name, "drawable", a.getPackageName());
        if (id == 0) id = a.getResources().getIdentifier("ic_unica_dash_" + name, "drawable", a.getPackageName());
        if (id == 0) return null;
        Drawable d = a.getDrawable(id).mutate();
        d.setTint(color);
        d.setBounds(0, 0, dp(sizeDp), dp(sizeDp));
        return d;
    }

    public ImageView iconView(String name, int color, float sizeDp) {
        ImageView v = new ImageView(a);
        Drawable d = icon(name, color, sizeDp);
        if (d != null) v.setImageDrawable(d);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return v;
    }

    // ------------------------------------------------------------------ list cards

    /** One rounded One UI card; rows are separated by inset dividers. */
    public final class Group {
        public final LinearLayout box;
        private final List<View> items = new ArrayList<>();

        Group(ViewGroup parent) {
            box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackground(shape(surface(row), CARD_RADIUS));
            box.setClipToOutline(true);
            GradientDrawable line = new GradientDrawable();
            line.setColor(divider);
            line.setSize(1, Math.max(1, dp(0.5f)));
            box.setDividerDrawable(new InsetDrawable(line, dp(20), 0, dp(20), 0));
            box.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
            parent.addView(box, new LinearLayout.LayoutParams(-1, -2));
        }

        public <T extends View> T add(T item) {
            box.addView(item, new LinearLayout.LayoutParams(-1, -2));
            items.add(item);
            shapeItems();
            return item;
        }

        public Row add(Row item) {
            add(item.view);
            return item;
        }

        private void shapeItems() {
            List<View> visible = new ArrayList<>();
            for (View v : items) if (v.getVisibility() != View.GONE) visible.add(v);
            box.setVisibility(visible.isEmpty() ? View.GONE : View.VISIBLE);
            for (int i = 0; i < visible.size(); i++) {
                float top = i == 0 ? CARD_RADIUS : 0, bottom = i == visible.size() - 1 ? CARD_RADIUS : 0;
                visible.get(i).setBackground(ripple(null, shape(Color.WHITE, top, top, bottom, bottom)));
            }
        }

        /** Call after changing a row's visibility so the corners follow. */
        public void refresh() {
            shapeItems();
        }
    }

    public Group group(ViewGroup parent) {
        return new Group(parent);
    }

    // ------------------------------------------------------------------ rows

    public final class Row {
        public final LinearLayout view;
        public final TextView title, summary;
        public final LinearLayout copy;

        Row(CharSequence titleText, CharSequence summaryText) {
            view = new LinearLayout(a);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setPadding(dp(20), dp(14), dp(20), dp(14));
            view.setMinimumHeight(dp(60));
            copy = new LinearLayout(a);
            copy.setOrientation(LinearLayout.VERTICAL);
            title = text(titleText, 17, on, false);
            copy.addView(title);
            summary = text(summaryText == null ? "" : summaryText, 14, onVar, false);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.topMargin = dp(2);
            copy.addView(summary, p);
            summary.setVisibility(TextUtils.isEmpty(summaryText) ? View.GONE : View.VISIBLE);
            view.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        }

        public Row summary(CharSequence value) {
            summary.setText(value);
            summary.setVisibility(TextUtils.isEmpty(value) ? View.GONE : View.VISIBLE);
            return this;
        }

        public Row warning(CharSequence value) {
            summary(value);
            summary.setTextColor(error);
            return this;
        }

        public Row trailing(View v) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.setMarginStart(dp(16));
            view.addView(v, p);
            return this;
        }

        /** One UI list rows carry no chevron; kept for API compatibility. */
        public Row chevron() {
            return this;
        }

        /** Current value at the end of the row in the accent colour. */
        public Row value(CharSequence value) {
            return trailing(text(value, 15, primary, false));
        }

        public Row onClick(Runnable action) {
            clickable(view, action, true);
            return this;
        }

        public Row enabled(boolean enabled) {
            view.setEnabled(enabled);
            view.setAlpha(enabled ? 1f : 0.4f);
            return this;
        }
    }

    public Row row(CharSequence title, CharSequence summary) {
        return new Row(title, summary);
    }

    /** A row that opens something. */
    public Row action(Group g, CharSequence title, CharSequence summary, Runnable action) {
        return g.add(row(title, summary).chevron().onClick(action));
    }

    /** A row with a switch; tapping the row flips it. */
    public Switch toggle(Group g, CharSequence title, CharSequence summary, boolean checked, boolean enabled,
            Switch.OnCheckedChangeListener listener) {
        Row r = row(title, summary);
        Switch s = m3Switch(checked);
        s.setContentDescription(title);
        s.setEnabled(enabled);
        r.trailing(s);
        if (listener != null) s.setOnCheckedChangeListener(listener);
        clickable(r.view, () -> s.setChecked(!s.isChecked()), enabled);
        g.add(r);
        return s;
    }

    public void clickable(View v, Runnable action, boolean enabled) {
        v.setFocusable(true);
        v.setClickable(true);
        v.setEnabled(enabled);
        if (!enabled) v.setAlpha(0.4f);
        v.setOnClickListener(x -> action.run());
    }

    // ------------------------------------------------------------------ switch

    /** The framework Switch, which the One UI theme draws as the Samsung switch. */
    public Switch m3Switch(boolean checked) {
        Switch s = new Switch(a);
        s.setShowText(false);
        s.setChecked(checked);
        s.setBackground(null);
        return s;
    }

    // ------------------------------------------------------------------ buttons

    public TextView button(String label, int kind, boolean large, Runnable action) {
        TextView b = text(label, large ? 16 : 15, on, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(large ? 52 : 44));
        b.setPadding(dp(20), 0, dp(20), 0);
        b.setTag(kind);
        styleButton(b, kind);
        b.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        if (action != null) clickable(b, action, true);
        return b;
    }

    public TextView button(String label, int kind, boolean large, String iconName, Runnable action) {
        TextView b = button(label, kind, large, action);
        Drawable d = icon(iconName, b.getCurrentTextColor(), 20);
        if (d != null) {
            b.setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null);
            b.setCompoundDrawablePadding(dp(8));
        }
        return b;
    }

    private void styleButton(TextView b, int kind) {
        int bg, fg;
        boolean stroke = false;
        switch (kind) {
            case FILLED: bg = primary; fg = onPrimary; break;
            case TONAL: case ON_CARD: bg = surface(sc); fg = on; break;
            case TERTIARY: bg = surface(sc); fg = primary; break;
            case OUTLINED: bg = Color.TRANSPARENT; fg = primary; stroke = true; break;
            case DANGER: bg = Color.TRANSPARENT; fg = error; stroke = true; break;
            default: bg = Color.TRANSPARENT; fg = primary; break;
        }
        GradientDrawable content = shape(bg, 100);
        if (stroke) content.setStroke(dp(1), outVar);
        b.setBackground(ripple(content, shape(Color.WHITE, 100)));
        b.setTextColor(fg);
    }

    /** Pill buttons side by side with an 8 dp gap. */
    public LinearLayout buttonGroup(float[] weights, TextView... buttons) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < buttons.length; i++) {
            TextView b = buttons[i];
            styleButton(b, (Integer) b.getTag());
            b.setPadding(dp(8), 0, dp(8), 0);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(44), weights == null ? 1 : weights[i]);
            if (i > 0) p.setMarginStart(dp(8));
            box.addView(b, p);
        }
        return box;
    }

    /** One UI style tab selector: grey track, the selected tab raised in the card colour. */
    public LinearLayout segmented(String[] labels, int selected, IntConsumer pick) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setPadding(dp(3), dp(3), dp(3), dp(3));
        box.setBackground(shape(surface(sc), 100));
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            boolean chosen = i == selected;
            TextView b = text(labels[i], 14, chosen ? on : onVar, chosen);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
            b.setEllipsize(TextUtils.TruncateAt.END);
            GradientDrawable content = shape(chosen ? row : Color.TRANSPARENT, 100);
            b.setBackground(ripple(content, shape(Color.WHITE, 100)));
            b.setSelected(chosen);
            b.setContentDescription(labels[i] + (chosen ? ", selected" : ""));
            clickable(b, () -> pick.accept(index), true);
            box.addView(b, new LinearLayout.LayoutParams(0, dp(40), 1));
        }
        return box;
    }

    // ------------------------------------------------------------------ cards, chips, badges

    /** Plain rounded card with the given background. */
    public LinearLayout card(int bg, float radiusDp) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(20), dp(18), dp(20), dp(18));
        c.setBackground(shape(surface(bg), Math.min(radiusDp, CARD_RADIUS)));
        return c;
    }

    public TextView chip(String value, int tone) {
        int bg, fg;
        switch (tone) {
            case TONE_OK: bg = okc; fg = onOkc; break;
            case TONE_BAD: bg = ec; fg = onEc; break;
            case TONE_OFF: bg = sTop; fg = onVar; break;
            case TONE_ROW: bg = surface(row); fg = on; break;
            default: bg = sc; fg = on; break;
        }
        TextView c = text(value, 12.5f, fg, true);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setSingleLine(true);
        c.setEllipsize(TextUtils.TruncateAt.END);
        c.setPadding(dp(10), 0, dp(10), 0);
        c.setMinHeight(dp(26));
        c.setBackground(shape(bg, 100));
        return c;
    }

    public int stateColor(int state) {
        return state == OK ? ok : state == BAD ? error : state == INFO ? primary : onVar;
    }

    /** Round status badge with a state icon, so the verdict is never colour-only. */
    public FrameLayout badge(int state, float sizeDp) {
        int bg = state == OK ? okc : state == BAD ? ec : sc;
        int fg = state == OK ? onOkc : state == BAD ? onEc : state == INFO ? primary : onVar;
        String name = state == OK ? "check" : state == BAD ? "alert" : state == INFO ? "download" : "dash";
        FrameLayout f = new FrameLayout(a);
        ImageView circle = new ImageView(a);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(bg);
        circle.setImageDrawable(d);
        f.addView(circle, new FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        ImageView mark = iconView(name, fg, sizeDp * 0.5f);
        f.addView(mark, new FrameLayout.LayoutParams(dp(sizeDp * 0.5f), dp(sizeDp * 0.5f), Gravity.CENTER));
        f.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return f;
    }

    /** Wraps views with the given gap in a horizontal row. */
    public LinearLayout line(int gapDp, View... views) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < views.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) p.setMarginStart(dp(gapDp));
            box.addView(views[i], p);
        }
        return box;
    }

    /** Adds a view to a vertical column with a top gap. */
    public <T extends View> T stack(ViewGroup parent, T child, int topGapDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(topGapDp);
        parent.addView(child, p);
        return child;
    }
}
