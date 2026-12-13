package ru.chumakov.nutric;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    private static final Locale RU = new Locale("ru");
    private static final int PICK_PHOTO = 10, TAKE_PHOTO = 11, EXPORT = 12;
    private static final String DEFAULT_SERVER = "http://10.0.2.2:8000";
    private enum Tab { TODAY, DIARY, RECIPES, PRODUCTS }
    private final ExecutorService requests = Executors.newSingleThreadExecutor();
    private Store store;
    private SharedPreferences prefs;
    private Ui ui;
    private LinearLayout body;
    private Runnable back;
    private int screenGeneration;
    private Tab tab = Tab.TODAY;
    private long owner;
    private Consumer<byte[]> photoPicked;
    private String diaryFilter = "Сегодня";
    private boolean oldestFirst;
    private String diarySearch = "";
    private String recipeSearch = "";
    private String productSearch = "";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("nutric", MODE_PRIVATE);
        owner = prefs.getLong("owner", 0);
        store = new Store(this);
        if (state != null) {
            String remembered = state.getString("tab");
            if (remembered != null) tab = Tab.valueOf(remembered);
        }
        showTab(tab);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("tab", tab.name());
        super.onSaveInstanceState(out);
    }

    @Override public void onBackPressed() {
        if (back != null) back.run();
        else if (tab != Tab.TODAY) showTab(Tab.TODAY);
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        requests.shutdownNow();
        if (store != null) store.close();
        super.onDestroy();
    }

    private void startScreen(String title, Runnable goBack) {
        back = goBack;
        screenGeneration++;
        String theme = prefs.getString("theme", "system");
        boolean dark = "dark".equals(theme) || ("system".equals(theme)
                && (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES);
        ui = new Ui(this, dark);
        getWindow().setStatusBarColor(ui.surface);
        getWindow().setNavigationBarColor(ui.surface);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0
                : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        LinearLayout shell = ui.column();
        shell.setBackgroundColor(ui.surface);
        shell.setFocusableInTouchMode(true);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        FrameLayout center = new FrameLayout(this);
        scroll.addView(center);
        body = ui.column();
        body.setPadding(ui.dp(20),ui.dp(13),ui.dp(20),ui.dp(24));
        int max = ui.dp(650);
        int width = Math.min(max, getResources().getDisplayMetrics().widthPixels);
        center.addView(body, new FrameLayout.LayoutParams(width, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        LinearLayout masthead = ui.row();
        masthead.setGravity(Gravity.CENTER_VERTICAL);
        TextView wordmark = ui.text("Nutric", 25, ui.green, true);
        wordmark.setTypeface(Typeface.create("serif", Typeface.BOLD));
        masthead.addView(wordmark, new LinearLayout.LayoutParams(0,-2,1));
        TextView settings = ui.action(goBack == null ? "Профиль" : "Назад", false,
                goBack == null ? this::profile : goBack);
        masthead.addView(settings, new LinearLayout.LayoutParams(-2,-2));
        ui.add(body,masthead,0);

        TextView heading = ui.text(title, 31, ui.ink, true);
        heading.setAccessibilityHeading(true);
        ui.add(body, heading, 14);

        if (goBack == null) {
            LinearLayout nav = ui.row();
            nav.setPadding(ui.dp(7),ui.dp(6),ui.dp(7),ui.dp(6));
            nav.setBackgroundColor(ui.card);
            String[] labels = {"Сегодня","Дневник","Рецепты","Продукты"};
            for (Tab t : Tab.values()) {
                TextView item = ui.action(labels[t.ordinal()], t==tab, () -> showTab(t));
                item.setTextSize(13);
                item.setPadding(ui.dp(4),ui.dp(8),ui.dp(4),ui.dp(8));
                ui.weighted(nav, item, t.ordinal()==0 ? 0 : 4);
            }
            shell.addView(nav);
        }
        setContentView(shell);
        shell.requestFocus();
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (body != null) {
            android.view.ViewGroup.LayoutParams lp = body.getLayoutParams();
            lp.width = Math.min(ui.dp(650), getResources().getDisplayMetrics().widthPixels);
            body.setLayoutParams(lp);
        }
    }

    private void showTab(Tab target) {
        hideKeyboard();
        tab = target;
        switch (target) {
            case TODAY -> today();
            case DIARY -> diary();
            case RECIPES -> recipes();
            case PRODUCTS -> products();
        }
    }

    private void today() {
        startScreen("Сегодня", null);
        LocalDate date = LocalDate.now();
        Nutrition day = Nutrition.ZERO;
        int count = 0;
        for (Store.Meal m : store.meals(owner)) {
            if (!m.noteOnly() && m.date().equals(date.toString())) {
                day = day.add(m.total());
                count++;
            }
        }
        LinearLayout hero = ui.panel();
        hero.setBackground(ui.shape(ui.mint, 0, 14));
        ui.add(hero, ui.text(date.format(DateTimeFormatter.ofPattern("d MMMM, EEEE", RU)),14,ui.muted,false),0);
        LinearLayout amount = ui.row();
        amount.setGravity(Gravity.BOTTOM);
        amount.addView(ui.text(f(day.calories),44,ui.ink,true));
        TextView unit = ui.text(" ккал",18,ui.green,true);
        unit.setPadding(0,0,0,ui.dp(7));
        amount.addView(unit);
        ui.add(hero,amount,2);
        ui.add(hero,macroColumns(day),3);
        ui.add(body,hero,10);
        actions(body,"Добавить порцию",this::chooseSource,"По фото",this::photoScreen);
        section("За день");
        message(count==0 ? "За сегодня пока нет записей." : "Записей в дневнике — "+count);
        if (!store.recipes(owner).isEmpty()) {
            section("Сохранённые рецепты");
            for (Store.Recipe r : store.recipes(owner)) {
                card(body, r.name(), f(r.cooked())+" г готового блюда", () -> recipeDetail(r));
            }
        } else {
            ui.add(body,ui.action("Загрузить пример для показа",false,this::addSample),12);
        }
        ui.add(body,ui.text("Ты не ты, когда голоден 💀",13,ui.muted,false),16);
    }

    private View macroColumns(Nutrition n) {
        LinearLayout row=ui.row();
        String[] names={"Белки","Жиры","Углеводы"};
        double[] values={n.protein,n.fat,n.carbs};
        for (int i=0;i<names.length;i++) {
            LinearLayout stack=ui.column();
            ui.add(stack,ui.text(f(values[i])+" г",18,ui.ink,true),0);
            ui.add(stack,ui.text(names[i],12,ui.muted,false),0);
            ui.weighted(row,stack,8*i);
        }
        return row;
    }

    private void addSample() {
        List<Store.Ingredient> rows = new ArrayList<>();
        for (Store.Product p : store.products(owner)) {
            if (p.name().equals("Рис белый")) rows.add(new Store.Ingredient(p.id(),p.name(),100,p.per100()));
            if (p.name().equals("Куриная грудка")) rows.add(new Store.Ingredient(p.id(),p.name(),300,p.per100()));
        }
        if (rows.size()!=2) { toast("Для примера нужны рис и куриная грудка"); return; }
        store.saveRecipe(owner,0,"Рис с курицей",600,rows);
        if (store.meals(owner).stream().allMatch(Store.Meal::noteOnly)) {
            LocalDate day = LocalDate.now();
            for (Store.Product product : store.products(owner)) {
                switch (product.name()) {
                    case "Греческий йогурт" -> saveSampleMeal(product, day, 170);
                    case "Яблоко" -> saveSampleMeal(product, day.minusDays(1), 150);
                    case "Овсянка" -> saveSampleMeal(product, day.minusDays(3), 45);
                    case "Лосось" -> saveSampleMeal(product, day.minusDays(9), 140);
                }
            }
        }
        showTab(Tab.RECIPES);
    }

    private void saveSampleMeal(Store.Product product, LocalDate day, double grams) {
        store.saveMeal(owner,0,product.name(),day.toString(),grams,product.per100(),null);
    }

    private void diary() {
        startScreen("Дневник", null);
        actions(body,"Добавить",this::chooseSource,"По фото",this::photoScreen);
        EditText search=search("Поиск по названию",diarySearch);
        LinearLayout filters=ui.row();
        ui.weighted(filters, ui.action(diaryFilter,false,() -> choose("Период", new String[]{"Сегодня","7 дней","Весь дневник"},
                picked -> { diaryFilter=picked; diary(); })),0);
        ui.weighted(filters,ui.action(oldestFirst ? "Сначала старые" : "Сначала новые",false,() -> {oldestFirst=!oldestFirst;diary();}),8);
        ui.add(body,filters,8);
        List<Store.Meal> rows = store.meals(owner);
        if (oldestFirst) java.util.Collections.reverse(rows);
        LinearLayout results=ui.column();
        ui.add(body,results,4);
        Runnable render=()->{
            results.removeAllViews();
            diarySearch=string(search);
            int visible=0;
            String TODAY=LocalDate.now().toString();
            String weekStart=LocalDate.now().minusDays(6).toString();
            for (Store.Meal meal : rows) {
                if (!includes(meal.name(),diarySearch) || ("Сегодня".equals(diaryFilter) && !TODAY.equals(meal.date()))
                        || ("7 дней".equals(diaryFilter) && (meal.date().compareTo(weekStart)<0 || meal.date().compareTo(TODAY)>0))) continue;
                visible++;
                String summary=meal.noteOnly() ? "Заметка • несъедобно"
                        : f(meal.grams())+" г  •  "+f(meal.total().calories)+" ккал";
                card(results,meal.name(),meal.date()+"  •  "+summary,
                        () -> mealDetail(meal.id()));
            }
            if (visible==0) ui.add(results,ui.text("Записей за выбранный период нет.",15,ui.muted,false),13);
        };
        onChange(search,render);
        render.run();
    }

    private void mealDetail(long id) {
        Store.Meal m=store.meal(owner,id);
        if (m==null) { showTab(Tab.DIARY); return; }
        startScreen(m.name(),()->showTab(Tab.DIARY));
        if (m.noteOnly()) {
            message(m.date()+"  •  Заметка");
            showSoapNote();
        } else {
            message(m.date()+"  •  "+f(m.grams())+" г");
            showNutrition(body,m.total());
            if (m.photo()!=null) showPhoto(body,m.photo());
            ui.add(body,ui.action("Изменить порцию",true,
                () -> mealForm(m.name(),m.per100(),m.id(),m.grams(),m.date(),m.photo(),()->mealDetail(id))),14);
        }
        ui.add(body,ui.action("Удалить запись",false,
            () -> confirm("Удалить запись?",()->{ store.deleteMeal(owner,id); showTab(Tab.DIARY); })),7);
    }

    private void chooseSource() {
        List<Store.Recipe> recipes = store.recipes(owner);
        List<Store.Product> products = store.products(owner);
        List<String> names = new ArrayList<>();
        for (Store.Recipe r : recipes) names.add("Рецепт · "+r.name());
        for (Store.Product p : products) names.add(p.name());
        if (names.isEmpty()) { toast("Сначала добавьте продукт"); return; }
        new AlertDialog.Builder(this).setTitle("Что добавить в дневник")
            .setItems(names.toArray(new String[0]),(dialog,index)->{
                if (index < recipes.size()) {
                    Store.Recipe r=recipes.get(index);
                    mealForm(r.name(),r.total().portion(100,r.cooked()),0,150,LocalDate.now().toString(),null,()->showTab(tab));
                } else {
                    Store.Product p=products.get(index-recipes.size());
                    mealForm(p.name(),p.per100(),0,100,LocalDate.now().toString(),null,()->showTab(tab));
                }
            }).show();
    }

    private void mealForm(String original, Nutrition per100, long id, double startingWeight,
                          String startDate, byte[] originalPhoto, Runnable returnTo) {
        startScreen(id == 0 ? "Новая порция" : "Изменить порцию",returnTo);
        EditText name=ui.field(body,"Название",original,false);
        EditText date=ui.field(body,"Дата",startDate,false);
        EditText weight=ui.field(body,"Вес порции, г",inputNumber(startingWeight),true);
        LinearLayout preview=ui.column();
        ui.add(body,preview,8);
        Runnable calculate=()->{
            preview.removeAllViews();
            double grams=parse(string(weight));
            if (grams>0 && grams <= 100_000) showNutrition(preview,per100.portion(grams,100));
        };
        onChange(weight,calculate);
        calculate.run();
        byte[][] photo={originalPhoto};
        LinearLayout attachment=ui.column();
        ui.add(body,attachment,4);
        Runnable refresh=()->{
            attachment.removeAllViews();
            if (photo[0]!=null) {
                showPhoto(attachment,photo[0]);
                ui.add(attachment,ui.action("Убрать фото",false,()->{photo[0]=null;attachment.removeAllViews();}),5);
            }
        };
        refresh.run();
        actions(body,"Из галереи",()->pickPhoto(false,bytes->{photo[0]=bytes;refresh.run();}),
                "Камера",()->pickPhoto(true,bytes->{photo[0]=bytes;refresh.run();}));
        ui.add(body,ui.action("Сохранить порцию",true,()->{
            if (!required(name) || !validDate(date) || !positive(weight)) return;
            store.saveMeal(owner,id,string(name),string(date),parse(string(weight)),per100,photo[0]);
            toast("Порция сохранена");
            showTab(Tab.DIARY);
        }),13);
    }

    private void recipes() {
        startScreen("Рецепты",null);
        ui.add(body,ui.action("Новый рецепт",true,()->recipeForm(null)),12);
        EditText search=search("Поиск по названию",recipeSearch);
        LinearLayout results=ui.column();
        ui.add(body,results,3);
        List<Store.Recipe> recipes=store.recipes(owner);
        Runnable render=()->{
            recipeSearch=string(search);
            results.removeAllViews();
            for (Store.Recipe r : recipes) {
                if (includes(r.name(),recipeSearch)) card(results,r.name(),
                    f(r.cooked())+" г готового блюда  •  "+f(r.total().calories)+" ккал",()->recipeDetail(r));
            }
            if (results.getChildCount()==0) ui.add(results,ui.text("Подходящих рецептов нет.",15,ui.muted,false),12);
        };
        onChange(search,render);
        render.run();
    }

    private void recipeDetail(Store.Recipe r) {
        startScreen(r.name(),()->showTab(Tab.RECIPES));
        message("Вес готового блюда — "+f(r.cooked())+" г");
        showNutrition(body,r.total());
        ui.add(body,ui.action("Добавить порцию в дневник",true,()->
                mealForm(r.name(),r.total().portion(100,r.cooked()),0,150,LocalDate.now().toString(),null,()->recipeDetail(r))),12);
        section("Состав");
        for (Store.Ingredient i:r.ingredients()) message(i.name()+"  •  "+f(i.weight())+" г");
        actions(body,"Редактировать",()->recipeForm(r),"Удалить",()->confirm("Удалить рецепт?",()->{
            store.deleteRecipe(owner,r.id());showTab(Tab.RECIPES);
        }));
    }

    private void recipeForm(Store.Recipe r) {
        startScreen(r==null ? "Новый рецепт" : "Редактировать рецепт",
                r==null ? ()->showTab(Tab.RECIPES) : ()->recipeDetail(r));
        EditText name=ui.field(body,"Название",r==null ? "" : r.name(),false);
        EditText cooked=ui.field(body,"Вес готового блюда, г",r==null ? "" : inputNumber(r.cooked()),true);
        message("Взвесьте блюдо после готовки, чтобы правильно рассчитать порцию.");
        section("Ингредиенты");
        List<Store.Ingredient> rows = new ArrayList<>();
        if (r!=null) rows.addAll(r.ingredients());
        LinearLayout results=ui.column();
        ui.add(body,results,0);
        Runnable[] render={null};
        render[0]=()->{
            results.removeAllViews();
            for (Store.Ingredient item : rows) {
                card(results,item.name(),f(item.weight())+" г   ·   Изменить",()->ingredientDialog(item.name(),item.weight(),
                    value->{
                        int index=rows.indexOf(item);
                        rows.set(index,new Store.Ingredient(item.productId(),item.name(),value,item.per100()));
                        render[0].run();
                    },()->{rows.remove(item);render[0].run();}));
            }
        };
        render[0].run();
        ui.add(body,ui.action("Добавить ингредиент",false,()->chooseProduct("Выберите ингредиент",null,p->
            ingredientDialog(p.name(),100,grams->{
                rows.add(new Store.Ingredient(p.id(),p.name(),grams,p.per100()));
                render[0].run();
            },null))),9);
        ui.add(body,ui.action("Сохранить рецепт",true,()->{
            if (!required(name)||!positive(cooked)) return;
            if (rows.isEmpty()) { toast("Добавьте хотя бы один ингредиент"); return; }
            long id=store.saveRecipe(owner,r==null ? 0 : r.id(),string(name),parse(string(cooked)),rows);
            for (Store.Recipe saved:store.recipes(owner)) if (saved.id()==id) { hideKeyboard(); recipeDetail(saved); return; }
        }),10);
    }

    private void ingredientDialog(String title,double initial,Consumer<Double> save,Runnable remove) {
        EditText quantity=ui.input("Вес ингредиента, г",inputNumber(initial),InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        LinearLayout padding=ui.column();
        padding.setPadding(ui.dp(20),ui.dp(10),ui.dp(20),ui.dp(5));
        padding.addView(quantity);
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle(title).setView(padding)
            .setPositiveButton("Применить",null).setNegativeButton("Отмена",null);
        if (remove!=null) builder.setNeutralButton("Убрать",(d,w)->remove.run());
        AlertDialog dialog=builder.create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if (positive(quantity)) { double grams=parse(string(quantity)); dialog.dismiss(); save.accept(grams); }
        });
    }

    private void chooseProduct(String title,String suggestion,Consumer<Store.Product> pick) {
        List<Store.Product> all=store.products(owner);
        if (suggestion!=null) all.sort(Comparator.comparing(p->!includes(p.name(),suggestion)&&!includes(suggestion,p.name())));
        String[] names=new String[all.size()];
        for (int i=0;i<all.size();i++) names[i]=all.get(i).name();
        new AlertDialog.Builder(this).setTitle(title).setItems(names,(dialog,selected)->pick.accept(all.get(selected))).show();
    }

    private void products() {
        startScreen("Продукты",null);
        message("Справочник КБЖУ на 100 г.");
        ui.add(body,ui.text("Сникерсни 😈",13,ui.muted,false),4);
        ui.add(body,ui.action("Добавить свой продукт",true,()->productForm(null)),10);
        EditText search=search("Поиск по названию",productSearch);
        LinearLayout results=ui.column();
        ui.add(body,results,1);
        List<Store.Product> rows = store.products(owner);
        Runnable render=()->{
            productSearch=string(search);
            results.removeAllViews();
            for (Store.Product p : rows) if(includes(p.name(),productSearch)) {
                card(results,p.name(),f(p.per100().calories)+" ккал на 100 г",()->productDetail(p));
            }
            if (results.getChildCount()==0) ui.add(results,ui.text("Продукты не найдены.",15,ui.muted,false),12);
        };
        onChange(search,render);
        render.run();
    }

    private void productDetail(Store.Product p) {
        startScreen(p.name(),()->showTab(Tab.PRODUCTS));
        boolean custom=store.customProduct(owner,p.id());
        int photo=custom ? 0 : switch (p.name()) {
            case "Яблоко" -> R.drawable.catalog_apple;
            case "Банан" -> R.drawable.catalog_banana;
            default -> 0;
        };
        if (photo!=0) addResourcePhoto(photo,"Фото продукта: "+p.name(),168);
        message("КБЖУ на 100 г");
        showNutrition(body,p.per100());
        ui.add(body,ui.action("Добавить в дневник",true,()->mealForm(p.name(),p.per100(),0,100,
                LocalDate.now().toString(),null,()->productDetail(p))),12);
        if (custom) {
            actions(body,"Редактировать",()->productForm(p),"Удалить",()->confirm("Удалить продукт?",()->{
                if (store.deleteProduct(owner,p.id())) showTab(Tab.PRODUCTS);
                else toast("Продукт используется в рецепте");
            }));
        }
    }

    private void productForm(Store.Product p) {
        startScreen(p==null ? "Новый продукт" : "Изменить продукт",
                p==null ? ()->showTab(Tab.PRODUCTS) : ()->productDetail(p));
        String[] labels={"Калории, ккал","Белки, г","Жиры, г","Углеводы, г"};
        EditText name=ui.field(body,"Название",p==null ? "" : p.name(),false);
        message("Укажите значения на 100 г.");
        Nutrition n=p==null ? Nutrition.ZERO : p.per100();
        double[] values={n.calories,n.protein,n.fat,n.carbs};
        EditText[] fields=new EditText[4];
        for (int i=0;i<fields.length;i++) fields[i]=ui.field(body,labels[i],p==null ? "" : inputNumber(values[i]),true);
        ui.add(body,ui.action("Сохранить продукт",true,()->{
            if (!required(name)) return;
            for (int i=0;i<fields.length;i++) {
                double v=parse(string(fields[i]));
                if (!Double.isFinite(v)||v<0||v>(i==0 ? 1000 : 100)) {
                    fields[i].setError(i==0 ? "Введите от 0 до 1000" : "Введите от 0 до 100");
                    return;
                }
                values[i]=v;
            }
            store.saveProduct(owner,p==null ? 0 : p.id(),string(name),
                new Nutrition(values[0],values[1],values[2],values[3]));
            showTab(Tab.PRODUCTS);
        }),13);
    }

    private void profile() {
        startScreen("Профиль",()->showTab(tab));
        if (owner==0) {
            message("Гостевой режим. Дневник хранится на этом устройстве.");
            actions(body,"Войти",()->account(false),"Создать аккаунт",()->account(true));
        } else {
            message("Вход выполнен · "+prefs.getString("login",""));
            ui.add(body,ui.action("Выйти в гостевой режим",false,()->{
                owner=0; prefs.edit().remove("owner").remove("login").apply(); showTab(Tab.TODAY);
            }),9);
        }
        section("Внешний вид");
        ui.add(body,ui.action("Настроить тему",false,()->choose("Тема",new String[]{"Как в системе","Светлая","Тёмная"},picked->{
            String value=switch (picked) {case "Светлая" -> "light";case "Тёмная" -> "dark";default -> "system";};
            prefs.edit().putString("theme",value).apply();
            profile();
        })),7);
        section("Данные");
        ui.add(body,ui.action("Экспорт дневника в CSV",false,this::exportDiary),7);
        ui.add(body,ui.action("О приложении",false,this::aboutApp),7);
        section("Распознавание фото");
        EditText endpoint=ui.field(body,"Адрес сервера",prefs.getString("server",DEFAULT_SERVER),false);
        ui.add(body,ui.action("Сохранить адрес",false,()->{
            if (!PhotoApi.validBase(string(endpoint))) {endpoint.setError("Укажите адрес http:// или https://");return;}
            prefs.edit().putString("server",string(endpoint)).apply();
            hideKeyboard();toast("Адрес сохранён");
        }),8);
    }

    private void aboutApp() {
        startScreen("О Nutric",this::profile);
        LinearLayout author=ui.row();
        author.setGravity(Gravity.CENTER_VERTICAL);
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inSampleSize=4;
        try (InputStream input=getAssets().open("about/author.jpg")) {
            Bitmap portrait=BitmapFactory.decodeStream(input,null,options);
            if (portrait!=null) {
                ImageView avatar=new ImageView(this);
                avatar.setImageBitmap(portrait);
                avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
                avatar.setContentDescription("Фотография автора");
                avatar.setBackground(ui.shape(ui.mint,0,48));
                avatar.setClipToOutline(true);
                LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(ui.dp(80),ui.dp(80));
                size.rightMargin=ui.dp(14);
                author.addView(avatar,size);
            }
        } catch (java.io.IOException ignored) {
            // The author details remain available if the portrait cannot be loaded.
        }
        LinearLayout credit=ui.column();
        ui.add(credit,ui.text("Владислав Чумаков",21,ui.ink,true),0);
        ui.add(credit,ui.text("Разработчик Nutric · 402-ИС-23",13,ui.muted,false),2);
        ui.weighted(author,credit,0);
        ui.add(body,author,12);
        ui.add(body,ui.action("Мудрость",false,this::wisdom),20);
    }

    private void wisdom() {
        startScreen("Мудрость",this::aboutApp);
        addResourcePhoto(R.drawable.wisdom_photo,"Мем со священником на гироскутере",445);
    }

    private void showSoapNote() {
        LinearLayout soap=ui.panel();
        ui.add(soap,ui.text("Несъедобно",14,ui.red,true),0);
        ui.add(soap,ui.text("Для сравнения: 100 г чистого пищевого жира",13,ui.muted,false),0);
        showNutrition(soap,new Nutrition(900,0,100,0));
        ui.add(soap,ui.text("Карточка не учитывается в питании и итогах дня.",14,ui.muted,false),5);
        ui.add(body,soap,6);
    }

    private void addResourcePhoto(int resource,String description,int height) {
        ImageView image=new ImageView(this);
        image.setImageResource(resource);
        image.setContentDescription(description);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,ui.dp(height));
        layout.topMargin=ui.dp(10);
        body.addView(image,layout);
    }

    private void account(boolean registration) {
        startScreen(registration ? "Новый аккаунт" : "Вход",this::profile);
        message("Локальный аккаунт отделяет ваш дневник от гостевого.");
        EditText login=ui.field(body,"Логин","",false);
        EditText pass=ui.field(body,"Пароль","",false);
        pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText confirm=registration ? ui.field(body,"Повторите пароль","",false) : null;
        if (confirm!=null) confirm.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        ui.add(body,ui.action(registration ? "Создать аккаунт" : "Войти",true,()->{
            if (!required(login)||!required(pass)) return;
            if (registration && (string(login).length()<3 || string(pass).length()<6)) {
                toast("Логин от 3 символов, пароль от 6");return;
            }
            if (confirm!=null && !string(pass).equals(string(confirm))) {confirm.setError("Пароли различаются");return;}
            char[] chars=string(pass).toCharArray();
            long id;
            try {
                id=registration ? store.register(string(login),chars) : store.login(string(login),chars);
            } finally { Arrays.fill(chars,'\0'); }
            if (id<1) { toast(registration ? "Такой логин уже есть" : "Логин или пароль неверны");return; }
            owner=id;
            prefs.edit().putLong("owner",id).putString("login",string(login)).apply();
            showTab(Tab.TODAY);
        }),13);
    }

    private void photoScreen() {
        startScreen("Распознать по фото",()->showTab(tab));
        message("Выберите снимок еды. Приложение отправит его на сервер распознавания. Продукт и вес можно подтвердить вручную.");
        actions(body,"Выбрать фото",()->pickPhoto(false,this::recognize),"Снять",()->pickPhoto(true,this::recognize));
        ui.add(body,ui.action("Ввести вручную",false,this::chooseSource),10);
    }

    private void recognize(byte[] photo) {
        startScreen("Распознать по фото",this::photoScreen);
        showPhoto(body,photo);
        TextView state=ui.text("Ищу продукты на фото…",16,ui.muted,false);
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ui.add(body,state,12);
        final int requestScreen=screenGeneration;
        final String base=prefs.getString("server",DEFAULT_SERVER);
        requests.execute(()->{
            try {
                List<String> guesses=PhotoApi.recognize(base,photo);
                runOnUiThread(()->{
                    if (isFinishing()||isDestroyed()||screenGeneration!=requestScreen) return;
                    state.setText(guesses.isEmpty() ? "Продукты не распознаны." : "Выберите продукт из справочника.");
                    for (String guess:guesses) {
                        ui.add(body,ui.action(guess,false,()->pickRecognized(guess,photo)),8);
                    }
                    ui.add(body,ui.action("Найти продукт вручную",true,()->pickRecognized(null,photo)),10);
                });
            } catch (Exception e) {
                runOnUiThread(()->{
                    if (isFinishing()||isDestroyed()||screenGeneration!=requestScreen) return;
                    state.setText("Сервер распознавания недоступен. Можно выбрать продукт вручную.");
                    ui.add(body,ui.action("Выбрать из справочника",true,()->pickRecognized(null,photo)),8);
                    ui.add(body,ui.action("Попробовать ещё раз",false,()->recognize(photo)),8);
                });
            }
        });
    }

    private void pickRecognized(String guess,byte[] photo) {
        chooseProduct("Подтвердите продукт",guess,p->
            mealForm(p.name(),p.per100(),0,100,LocalDate.now().toString(),photo,this::photoScreen));
    }

    private void pickPhoto(boolean camera,Consumer<byte[]> result) {
        Intent intent;
        if (camera) intent=new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        else {
            intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.setType("image/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
        }
        try {
            photoPicked=result;
            startActivityForResult(intent,camera ? TAKE_PHOTO : PICK_PHOTO);
        } catch (android.content.ActivityNotFoundException e) {
            photoPicked=null;
            toast(camera ? "Камера недоступна на этом устройстве" : "Нет приложения для выбора файлов");
        }
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request==PICK_PHOTO||request==TAKE_PHOTO) {
            Consumer<byte[]> next=photoPicked;
            photoPicked=null;
            if (result!=RESULT_OK||next==null||data==null) return;
            try {
                Bitmap bitmap=request==TAKE_PHOTO ? (Bitmap)data.getParcelableExtra("data") : decodePhoto(data.getData());
                if (bitmap==null) {toast("Фото не удалось прочитать");return;}
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                bitmap.compress(Bitmap.CompressFormat.JPEG,75,bytes);
                next.accept(bytes.toByteArray());
            } catch (Exception e) {
                toast("Фото не удалось открыть");
            }
        } else if (request==EXPORT && result==RESULT_OK && data!=null) {
            writeCsv(data.getData());
        }
    }

    private Bitmap decodePhoto(Uri uri) throws Exception {
        if (uri==null) return null;
        BitmapFactory.Options bounds=new BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        try (InputStream input=getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(input,null,bounds);
        }
        if (bounds.outWidth<=0||bounds.outHeight<=0) return null;
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inSampleSize=1;
        while (Math.max(bounds.outWidth,bounds.outHeight)/options.inSampleSize>1200) options.inSampleSize*=2;
        try (InputStream input=getContentResolver().openInputStream(uri)) {
            return BitmapFactory.decodeStream(input,null,options);
        }
    }

    private void showPhoto(LinearLayout into,byte[] photo) {
        ImageView image=new ImageView(this);
        image.setImageBitmap(BitmapFactory.decodeByteArray(photo,0,photo.length));
        image.setContentDescription("Фото блюда");
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,ui.dp(148));
        lp.topMargin=ui.dp(8);
        into.addView(image,lp);
    }

    private void exportDiary() {
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.setType("text/csv");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_TITLE,"Nutric-"+LocalDate.now()+".csv");
        try {
            startActivityForResult(intent,EXPORT);
        } catch (android.content.ActivityNotFoundException e) {toast("Не найдено приложение для сохранения файла");}
    }

    private void writeCsv(Uri uri) {
        if (uri==null) return;
        StringBuilder csv=new StringBuilder("\ufeffДата,Название,Вес_г,Калории_ккал,Белки_г,Жиры_г,Углеводы_г\r\n");
        for (Store.Meal m :store.meals(owner)) {
            if (m.noteOnly()) continue;
            Nutrition n=m.total();
            String name=m.name();
            if ("=+-@".indexOf(name.charAt(0))>=0) name="'"+name;
            csv.append(m.date()).append(",\"").append(name.replace("\"","\"\"")).append("\",")
                .append(m.grams()).append(',').append(n.calories).append(',').append(n.protein)
                .append(',').append(n.fat).append(',').append(n.carbs).append("\r\n");
        }
        try (OutputStream out=getContentResolver().openOutputStream(uri,"wt")) {
            if (out==null) throw new java.io.IOException();
            out.write(csv.toString().getBytes(StandardCharsets.UTF_8));
            toast("Дневник экспортирован");
        } catch (Exception e) {toast("Не удалось сохранить CSV");}
    }

    private void showNutrition(LinearLayout into,Nutrition n) {
        LinearLayout panel=ui.panel();
        ui.add(panel,ui.text(f(n.calories)+" ккал",23,ui.ink,true),0);
        ui.add(panel,macroColumns(n),5);
        ui.add(into,panel,8);
    }

    private void actions(LinearLayout into,String one,Runnable first,String two,Runnable second) {
        LinearLayout row=ui.row();
        ui.weighted(row,ui.action(one,true,first),0);
        ui.weighted(row,ui.action(two,false,second),8);
        ui.add(into,row,12);
    }

    private void card(LinearLayout into,String title,String subtitle,Runnable action) {
        LinearLayout item=ui.panel();
        ui.pressable(item,ui.card,ui.border,12);
        ui.add(item,ui.text(title,17,ui.ink,true),0);
        ui.add(item,ui.text(subtitle,13,ui.muted,false),2);
        item.setOnClickListener(v->action.run());
        item.setFocusable(true);
        ui.add(into,item,8);
    }

    private EditText search(String hint,String initial) {
        EditText input=ui.input(hint,initial,InputType.TYPE_CLASS_TEXT);
        input.setContentDescription(hint);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        ui.add(body,input,11);
        return input;
    }

    private static void onChange(EditText input,Runnable handler) {
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) {handler.run();}
            @Override public void afterTextChanged(Editable e) {}
        });
    }
    private void section(String text) {
        TextView title=ui.text(text,19,ui.ink,true);
        title.setAccessibilityHeading(true);
        ui.add(body,title,15);
    }
    private void message(String text) { ui.add(body,ui.text(text,15,ui.muted,false),6); }
    private void choose(String title,String[] options,Consumer<String> selection) {
        new AlertDialog.Builder(this).setTitle(title).setItems(options,(dialog,i)->selection.accept(options[i])).show();
    }
    private void confirm(String title,Runnable action) {
        new AlertDialog.Builder(this).setTitle(title).setNegativeButton("Отмена",null)
                .setPositiveButton("Удалить",(dialog,which)->action.run()).show();
    }
    private void hideKeyboard() {
        View focus=getCurrentFocus();
        if (focus!=null) getSystemService(InputMethodManager.class).hideSoftInputFromWindow(focus.getWindowToken(),0);
    }
    private void toast(String text) { Toast.makeText(this,text,Toast.LENGTH_SHORT).show(); }
    private static String string(EditText e) { return e.getText().toString().trim(); }
    private static String f(double number) {
        if (number==Math.rint(number)) return String.format(Locale.ROOT,"%.0f",number);
        return String.format(RU,"%.1f",number);
    }
    private static String inputNumber(double value) {
        return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
    private static double parse(String value) {
        try { return Double.parseDouble(value.replace(',','.')); }
        catch (NumberFormatException e) { return Double.NaN; }
    }
    private static boolean required(EditText input) {
        String value=string(input);
        if (value.isEmpty()||value.length()>140) {input.setError("Введите от 1 до 140 символов");return false;}
        return true;
    }
    private static boolean positive(EditText input) {
        double n=parse(string(input));
        if (!Double.isFinite(n)||n<=0||n>100_000) {input.setError("Укажите вес больше 0 и до 100 000 г");return false;}
        return true;
    }
    private static boolean validDate(EditText date) {
        try { return LocalDate.parse(string(date)).toString().equals(string(date)); }
        catch (java.time.format.DateTimeParseException e) {date.setError("Введите дату в формате ГГГГ-ММ-ДД");return false;}
    }
    private static boolean includes(String full,String part) {
        return full.toLowerCase(RU).contains(part.toLowerCase(RU));
    }
}
