package ru.chumakov.nutric;

import java.time.LocalDate;
import java.util.*;

/** Controller for the two diary screens. All draft state belongs to this session. */
final class DiaryController {
    record Draft(String name, String date, String grams, Nutrition per100, byte[] photo) {}
    record Day(LocalDate date, Nutrition total, List<Store.Meal> meals) {}
    record Summary(List<Day> days, int selected, int goal) {}
    private final Store store;
    private final long owner;
    private int selected=6;
    Draft draft;

    DiaryController(Store store,long owner) {
        this.store=store;
        this.owner=owner;
    }

    void selectDay(int index) { selected=index; }
    LocalDate date() { return LocalDate.now().minusDays(6-selected); }

    void display(DiaryView view,int goal) {
        view.render(new Summary(week(store.meals(owner),LocalDate.now()),selected,goal));
    }

    static List<Day> week(List<Store.Meal> all,LocalDate today) {
        List<Day> days=new ArrayList<>();
        for (int i=6;i>=0;i--) {
            LocalDate date=today.minusDays(i);
            List<Store.Meal> meals=new ArrayList<>();
            Nutrition total=Nutrition.ZERO;
            for (Store.Meal m:all) {
                if (m.noteOnly() || !date.toString().equals(m.date())) continue;
                meals.add(m);
                total=total.add(m.total());
            }
            days.add(new Day(date,total,meals));
        }
        return days;
    }
}
