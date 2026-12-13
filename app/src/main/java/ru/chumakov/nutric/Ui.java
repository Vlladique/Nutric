package ru.chumakov.nutric;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    final int surface, card, ink, muted, green, onGreen, mint, border, red;
    private final Context context;

    Ui(Context context, boolean dark) {
        this.context = context;
        surface = color(dark ? "#141C18" : "#F5F5EF");
        card = color(dark ? "#202B24" : "#FFFFFF");
        ink = color(dark ? "#F0F5ED" : "#172C22");
        muted = color(dark ? "#BACAC0" : "#4D6053");
        green = color(dark ? "#AFE3B7" : "#285B43");
        onGreen = color(dark ? "#142C20" : "#FFFFFF");
        mint = color(dark ? "#293A2D" : "#E8F0E2");
        border = color(dark ? "#445748" : "#CBD6C9");
        red = color(dark ? "#FFAFA5" : "#A4312A");
    }

    private static int color(String hex) { return Color.parseColor(hex); }

    int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    GradientDrawable shape(int fill, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(radius));
        d.setColor(fill);
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    void pressable(View view, int fill, int stroke, int radius) {
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x282E7252),
                shape(fill, stroke, radius), shape(Color.WHITE, 0, radius)));
    }

    TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(context);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(true);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    TextView action(String label, boolean primary, Runnable click) {
        TextView v = text(label, 15, primary ? onGreen : green, true);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(13), dp(10), dp(13), dp(10));
        v.setMinHeight(dp(48));
        pressable(v, primary ? green : card, primary ? 0 : border, 10);
        v.setOnClickListener(ignored -> click.run());
        v.setFocusable(true);
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.Button.class.getName());
            }
        });
        return v;
    }

    EditText input(String hint, String initial, int type) {
        EditText e = new EditText(context);
        e.setText(initial);
        e.setHint(hint);
        e.setTextColor(ink);
        e.setHintTextColor(muted);
        e.setTextSize(16);
        e.setInputType(type);
        e.setSingleLine(true);
        e.setPadding(dp(13), dp(9), dp(13), dp(9));
        e.setMinHeight(dp(47));
        e.setBackground(shape(card, border, 8));
        return e;
    }

    EditText field(LinearLayout into, String caption, String initial, boolean numeric) {
        TextView label = text(caption, 13, ink, true);
        add(into, label, 6);
        EditText e = input(caption, initial, numeric
                ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL : InputType.TYPE_CLASS_TEXT);
        int id = View.generateViewId();
        e.setId(id);
        label.setLabelFor(id);
        add(into, e, 3);
        return e;
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(context);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(context);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    void add(LinearLayout l, View v, int marginTop) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(marginTop);
        l.addView(v, p);
    }

    void weighted(LinearLayout row, View item, int gap) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.leftMargin = dp(gap);
        row.addView(item, p);
    }

    LinearLayout panel() {
        LinearLayout cardView = column();
        cardView.setPadding(dp(14), dp(11), dp(14), dp(11));
        cardView.setBackground(shape(card, border, 12));
        return cardView;
    }
}
