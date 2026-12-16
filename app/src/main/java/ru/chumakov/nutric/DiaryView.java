package ru.chumakov.nutric;

import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.*;
import static ru.chumakov.nutric.DiaryController.*;

/** The week and the daily ledger only render state and forward taps. */
final class DiaryView {
    private final Ui ui;
    private final LinearLayout root;
    private final IntConsumer select;
    private final LongConsumer open;
    private final Runnable goal,create,photo;
    private static final Locale RU=new Locale("ru");
    private static final String[] WEEK={"пн","вт","ср","чт","пт","сб","вс"};

    DiaryView(Ui ui,LinearLayout root,IntConsumer select,LongConsumer open,Runnable goal,Runnable create,Runnable photo) {
        this.ui=ui;
        this.root=root;
        this.select=select;
        this.open=open;
        this.goal=goal;
        this.create=create;
        this.photo=photo;
    }

    void render(Summary state) {
        Day day=state.days().get(state.selected());
        String date=day.date().format(DateTimeFormatter.ofPattern("d MMMM",RU));
        TextView heading=ui.text((state.selected()==6?"Сегодня, ":"")+date,27,ui.ink,true);
        heading.setTypeface(Typeface.create("serif",Typeface.BOLD));
        heading.setAccessibilityHeading(true);
        ui.add(root,heading,6);
        LinearLayout week=ui.row();
        double maximum=Math.max(1,state.days().stream().mapToDouble(d->d.total().calories).max().orElse(1));
        for (int i=0;i<7;i++) {
            Day d=state.days().get(i);
            int index=i;
            boolean selected=i==state.selected();
            LinearLayout col=ui.column();
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(0,ui.dp(5),0,ui.dp(6));
            ui.pressable(col,selected?ui.mint:ui.surface,0,6);
            col.addView(ui.text(WEEK[d.date().getDayOfWeek().getValue()-1],12,ui.muted,false));
            FrameLayout meter=new FrameLayout(root.getContext());
            View bar=new View(root.getContext());
            bar.setBackground(ui.shape(selected?ui.green:ui.muted,0,2));
            int height=d.meals().isEmpty()?1:Math.max(3,(int)Math.round(32*d.total().calories/maximum));
            meter.addView(bar,new FrameLayout.LayoutParams(ui.dp(10),ui.dp(height),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL));
            col.addView(meter,new LinearLayout.LayoutParams(-1,ui.dp(36)));
            col.addView(ui.text(""+d.date().getDayOfMonth(),15,selected?ui.green:ui.ink,true));
            col.setContentDescription(d.date().format(DateTimeFormatter.ofPattern("d MMMM",RU))+", "+f(d.total().calories)+" ккал");
            col.setSelected(selected);
            col.setFocusable(true);
            col.setOnClickListener(v->select.accept(index));
            ui.weighted(week,col,0);
        }
        ui.add(root,week,10);
        LinearLayout panels=ui.row();
        LinearLayout left=ui.column(), right=ui.column();
        ui.adapt(panels,left,right);
        ui.add(root,panels,12);
        Nutrition n=day.total();
        TextView amount=ui.text(f(n.calories)+" ккал",31,ui.ink,true);
        amount.setFontFeatureSettings("tnum");
        ui.add(left,amount,0);
        if (state.goal()>0) {
            ProgressBar p=new ProgressBar(root.getContext(),null,android.R.attr.progressBarStyleHorizontal);
            p.setProgressTintList(android.content.res.ColorStateList.valueOf(ui.green));
            p.setMax(state.goal());
            p.setProgress((int)Math.min(state.goal(),Math.round(n.calories)));
            ui.add(left,p,2);
        }
        double delta=state.goal()-n.calories;
        String status=state.goal()==0?"Указать цель на день":
                "Цель "+state.goal()+"  ·  "+(delta>=0?"осталось ":"сверх цели ")+f(Math.abs(delta))+" ккал";
        TextView goalButton=ui.action(status,false,goal);
        goalButton.setGravity(Gravity.CENTER_VERTICAL);
        ui.pressable(goalButton,ui.surface,0,6);
        goalButton.setPadding(0,0,0,0);
        ui.add(left,goalButton,0);
        ui.add(left,ui.macros(n),0);
        LinearLayout buttons=ui.row();
        ui.weighted(buttons,ui.action("Добавить порцию",true,create),0);
        ui.weighted(buttons,ui.action("По фото",false,photo),8);
        ui.add(left,buttons,16);
        ui.add(right,ui.text("Приёмы пищи",19,ui.ink,true),9);
        if (day.meals().isEmpty()) ui.add(right,ui.text("За этот день записей пока нет.",15,ui.muted,false),9);
        for (Store.Meal meal:day.meals()) {
            ui.rule(right);
            LinearLayout row=ui.row();
            row.setGravity(Gravity.CENTER_VERTICAL);
            ui.pressable(row,ui.surface,0,4);
            LinearLayout name=ui.column();
            ui.add(name,ui.text(meal.name(),16,ui.ink,true),0);
            ui.add(name,ui.text(f(meal.grams())+" г",13,ui.muted,false),1);
            ui.weighted(row,name,0);
            row.addView(ui.text("  "+f(meal.total().calories)+" ккал",15,ui.green,true));
            row.setOnClickListener(v->open.accept(meal.id()));
            row.setFocusable(true);
            row.setMinimumHeight(ui.dp(54));
            ui.add(right,row,1);
        }
    }

    static String f(double number) {
        if (number==Math.rint(number)) return String.format(Locale.ROOT,"%.0f",number);
        return String.format(RU,"%.1f",number);
    }
}
