package ru.chumakov.nutric;

import android.content.Context;
import static ru.chumakov.nutric.DiaryView.f;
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
        surface = color(dark ? "#121C1A" : "#FBFBF8");
        card = color(dark ? "#202B24" : "#FFFFFF");
        ink = color(dark ? "#F0F5ED" : "#192A27");
        muted = color(dark ? "#BACAC0" : "#485C55");
        green = color(dark ? "#AFE3B7" : "#12604D");
        onGreen = color(dark ? "#142C20" : "#FFFFFF");
        mint = color(dark ? "#243C33" : "#DEEEE6");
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
        v.setPadding(dp(8), dp(10), dp(8), dp(10));
        v.setMinHeight(dp(48));
        pressable(v, primary ? green : card, primary ? 0 : border, 6);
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
        e.setBackground(shape(card, border, 6));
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

    void rule(LinearLayout into) {
        View line=new View(context);
        line.setBackgroundColor(border);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));
        lp.topMargin=dp(7);
        into.addView(line,lp);
    }

    // Resize in place so rotations preserve the keyboard, selection and form contents.
    void adapt(LinearLayout panels,LinearLayout left,LinearLayout right) {
        panels.addView(left);
        panels.addView(right);
        panels.addOnLayoutChangeListener((v,x,y,r,b,ox,oy,or,ob)->{
            boolean wide=r-x>=dp(570);
            if (r==x || (ox!=or && wide==(panels.getOrientation()==LinearLayout.HORIZONTAL))) return;
            panels.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
            left.setLayoutParams(new LinearLayout.LayoutParams(wide?0:-1,-2,wide?1:0));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(wide?0:-1,-2,wide?1:0);
            lp.leftMargin=wide?dp(30):0;
            lp.topMargin=wide?0:dp(12);
            right.setLayoutParams(lp);
        });
    }

    View macros(Nutrition n) {
        LinearLayout row=row();
        String[] names={"Белки","Жиры","Углеводы"};
        double[] values={n.protein,n.fat,n.carbs};
        for (int i=0;i<names.length;i++) {
            LinearLayout stack=column();
            add(stack,text(names[i],13,muted,false),0);
            add(stack,text(f(values[i])+" г",18,ink,true),1);
            weighted(row,stack,0);
        }
        return row;
    }

    LinearLayout panel() {
        LinearLayout cardView = column();
        cardView.setPadding(dp(14), dp(11), dp(14), dp(11));
        cardView.setBackground(shape(card, border, 6));
        return cardView;
    }
}
