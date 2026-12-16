package ru.chumakov.nutric;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import org.json.JSONArray;

import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class Store extends SQLiteOpenHelper {
    record Product(long id, String name, Nutrition per100) {
        @Override public String toString() { return name; }
    }

    record Ingredient(long productId, String name, double weight, Nutrition per100) {}
    record Recipe(long id, String name, double cooked, List<Ingredient> ingredients) {
        Nutrition total() {
            Nutrition result = Nutrition.ZERO;
            for (Ingredient i : ingredients) result = result.add(i.per100().portion(i.weight(), 100));
            return result;
        }
    }

    record Meal(long id, String name, String date, double grams, Nutrition per100, byte[] photo,
                boolean noteOnly) {
        Nutrition total() { return noteOnly ? Nutrition.ZERO : per100.portion(grams, 100); }
    }

    private final Context context;

    Store(Context context) {
        this(context,"nutric.db");
    }

    Store(Context context,String databaseName) {
        super(context, databaseName, null, 3);
        this.context = context.getApplicationContext();
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE account (id INTEGER PRIMARY KEY, login TEXT NOT NULL UNIQUE, salt BLOB NOT NULL, hash BLOB NOT NULL)");
        db.execSQL("CREATE TABLE product (id INTEGER PRIMARY KEY, owner INTEGER NOT NULL, name TEXT NOT NULL, kcal REAL NOT NULL, protein REAL NOT NULL, fat REAL NOT NULL, carbs REAL NOT NULL)");
        db.execSQL("CREATE TABLE recipe (id INTEGER PRIMARY KEY, owner INTEGER NOT NULL, name TEXT NOT NULL, cooked REAL NOT NULL CHECK(cooked>0))");
        db.execSQL("CREATE TABLE ingredient (id INTEGER PRIMARY KEY, recipe_id INTEGER NOT NULL REFERENCES recipe(id) ON DELETE CASCADE,"
                + " product_id INTEGER NOT NULL REFERENCES product(id) ON DELETE RESTRICT,"
                + " name TEXT NOT NULL, grams REAL NOT NULL CHECK(grams>0), kcal REAL NOT NULL, protein REAL NOT NULL, fat REAL NOT NULL, carbs REAL NOT NULL)");
        db.execSQL("CREATE TABLE meal (id INTEGER PRIMARY KEY, owner INTEGER NOT NULL, name TEXT NOT NULL, day TEXT NOT NULL,"
                + " grams REAL NOT NULL CHECK(grams>0), kcal REAL NOT NULL, protein REAL NOT NULL, fat REAL NOT NULL, carbs REAL NOT NULL, photo BLOB,"
                + " note_only INTEGER NOT NULL DEFAULT 0 CHECK(note_only IN (0,1)))");
        db.execSQL("CREATE INDEX meal_by_owner_day ON meal(owner, day)");
        try (InputStream input = context.getAssets().open("catalog.json")) {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int count; (count = input.read(buffer)) != -1;) data.write(buffer, 0, count);
            JSONArray rows = new JSONArray(new String(data.toByteArray(), StandardCharsets.UTF_8));
            for (int i = 0; i < rows.length(); i++) {
                JSONArray row = rows.getJSONArray(i);
                ContentValues values = foodValues(row.getString(0),
                        new Nutrition(row.getDouble(1), row.getDouble(2), row.getDouble(3), row.getDouble(4)));
                values.put("owner", -1);
                db.insertOrThrow("product", null, values);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Не удалось загрузить справочник продуктов", e);
        }
        insertSoapNote(db);
        addVersionThree(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion<2) {
            db.execSQL("ALTER TABLE meal ADD COLUMN note_only INTEGER NOT NULL DEFAULT 0 CHECK(note_only IN (0,1))");
            insertSoapNote(db);
        }
        if (oldVersion < 3) addVersionThree(db);
    }

    private void addVersionThree(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE account ADD COLUMN recovery BLOB");
        db.execSQL("CREATE TABLE photo_cache(owner INTEGER, fingerprint TEXT, labels TEXT, saved INTEGER, PRIMARY KEY(owner,fingerprint))");
        DiarySync.migrate(db);
    }

    // Only the digest of the random, single-use recovery code is stored.
    String newRecoveryCode(long owner) {
        String code = java.util.UUID.randomUUID().toString().replace("-", "");
        ContentValues v = new ContentValues();
        v.put("recovery", digest(code));
        if (getWritableDatabase().update("account",v,"id=?",new String[]{Long.toString(owner)})!=1)
            throw new IllegalStateException("Нет аккаунта");
        return code;
    }

    boolean resetPassword(String login, String code, char[] password) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        ContentValues v = new ContentValues();
        v.put("salt", salt);
        v.put("hash", passwordHash(password,salt));
        v.putNull("recovery");
        String normalized = code.toLowerCase(Locale.ROOT).replace("-","").replace(" ","");
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,recovery FROM account WHERE login=?",
                new String[]{login.toLowerCase(Locale.ROOT)})) {
            if (!c.moveToFirst() || c.isNull(1) || !MessageDigest.isEqual(c.getBlob(1),digest(normalized))) return false;
            return getWritableDatabase().update("account",v,"id=? AND recovery IS NOT NULL",
                    new String[]{c.getString(0)})==1;
        }
    }

    static byte[] digest(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    List<String> cachedLabels(long owner, String fingerprint) throws org.json.JSONException {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT labels FROM photo_cache WHERE owner=? AND fingerprint=? AND saved>?",
                new String[]{Long.toString(owner),fingerprint,Long.toString(System.currentTimeMillis()-604800000L)})) {
            if (!c.moveToFirst()) return null;
            JSONArray array = new JSONArray(c.getString(0));
            List<String> labels = new ArrayList<>();
            for (int i=0;i<array.length();i++) labels.add(array.getString(i));
            return labels;
        }
    }

    void cacheLabels(long owner, String fingerprint, List<String> labels) {
        if (labels.isEmpty()) return;
        SQLiteDatabase db=getWritableDatabase();
        db.execSQL("INSERT OR REPLACE INTO photo_cache VALUES(?,?,?,?)",
                new Object[]{owner,fingerprint,new JSONArray(labels).toString(),System.currentTimeMillis()});
        db.execSQL("DELETE FROM photo_cache WHERE owner=? AND rowid NOT IN "
                +"(SELECT rowid FROM photo_cache WHERE owner=? ORDER BY saved DESC,rowid DESC LIMIT 50)",
                new Object[]{owner,owner});
    }

    void clearCache(long owner) {
        getWritableDatabase().delete("photo_cache","owner=?",new String[]{Long.toString(owner)});
    }

    private void notifyChange(long owner) {
        if (owner>0 && getDatabaseName()!=null) SyncJob.schedule(context,owner);
    }

    int cacheCount(long owner) {
        return (int) android.database.DatabaseUtils.longForQuery(getReadableDatabase(),
            "SELECT count(*) FROM photo_cache WHERE owner=? AND saved>?",
            new String[]{Long.toString(owner),Long.toString(System.currentTimeMillis()-604800000L)});
    }

    private void insertSoapNote(SQLiteDatabase db) {
        ContentValues note=foodValues("Мыло из «Бойцовского клуба»",Nutrition.ZERO);
        note.put("owner",0);
        note.put("day",LocalDate.now().toString());
        note.put("grams",100);
        note.put("note_only",1);
        db.insertOrThrow("meal",null,note);
    }

    long register(String login, char[] password) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        ContentValues values = new ContentValues();
        values.put("login", login.toLowerCase(Locale.ROOT));
        values.put("salt", salt);
        values.put("hash", passwordHash(password, salt));
        return getWritableDatabase().insertWithOnConflict("account", null, values, SQLiteDatabase.CONFLICT_IGNORE);
    }

    long login(String login, char[] password) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,salt,hash FROM account WHERE login=?",
                new String[]{login.toLowerCase(Locale.ROOT)})) {
            if (c.moveToFirst() && MessageDigest.isEqual(c.getBlob(2), passwordHash(password, c.getBlob(1)))) {
                return c.getLong(0);
            }
            return -1;
        }
    }

    private static byte[] passwordHash(char[] password, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, 210_000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException("Не удалось обработать пароль", e);
        } finally {
            spec.clearPassword();
        }
    }

    List<Product> products(long owner) {
        List<Product> result = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,name,kcal,protein,fat,carbs FROM product WHERE owner IN (-1,?) ORDER BY name",
                new String[]{Long.toString(owner)})) {
            while (c.moveToNext()) result.add(new Product(c.getLong(0), c.getString(1), nutrients(c, 2)));
        }
        return result;
    }

    boolean customProduct(long owner, long id) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id FROM product WHERE id=? AND owner=?", ids(id, owner))) {
            return c.moveToFirst();
        }
    }

    void saveProduct(long owner, long id, String name, Nutrition per100) {
        writeOwned("product", owner, id, foodValues(name, per100));
    }

    boolean deleteProduct(long owner, long id) {
        try {
            return getWritableDatabase().delete("product", "id=? AND owner=?", ids(id, owner)) == 1;
        } catch (android.database.sqlite.SQLiteConstraintException e) {
            return false;
        }
    }

    List<Recipe> recipes(long owner) {
        List<Recipe> result = new ArrayList<>();
        String query = "SELECT r.id,r.name,r.cooked,i.product_id,i.name,i.grams,i.kcal,i.protein,i.fat,i.carbs "
                + "FROM recipe r LEFT JOIN ingredient i ON r.id=i.recipe_id WHERE r.owner=? ORDER BY r.name,r.id,i.id";
        try (Cursor c = getReadableDatabase().rawQuery(query, new String[]{Long.toString(owner)})) {
            Recipe current = null;
            while (c.moveToNext()) {
                if (current == null || current.id() != c.getLong(0)) {
                    current = new Recipe(c.getLong(0), c.getString(1), c.getDouble(2), new ArrayList<>());
                    result.add(current);
                }
                if (!c.isNull(3)) current.ingredients().add(new Ingredient(c.getLong(3), c.getString(4),
                        c.getDouble(5), nutrients(c, 6)));
            }
        }
        return result;
    }

    long saveRecipe(long owner, long id, String name, double cooked, List<Ingredient> ingredients) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues row = new ContentValues();
            row.put("name", name);
            row.put("cooked", cooked);
            long recipeId = writeOwned("recipe", owner, id, row);
            db.delete("ingredient", "recipe_id=?", new String[]{Long.toString(recipeId)});
            for (Ingredient i : ingredients) {
                ContentValues v = foodValues(i.name(), i.per100());
                v.put("recipe_id", recipeId);
                v.put("product_id", i.productId());
                v.put("grams", i.weight());
                db.insertOrThrow("ingredient", null, v);
            }
            db.setTransactionSuccessful();
            return recipeId;
        } finally {
            db.endTransaction();
        }
    }

    void deleteRecipe(long owner, long id) {
        getWritableDatabase().delete("recipe", "id=? AND owner=?", ids(id, owner));
    }

    List<Meal> meals(long owner) {
        List<Meal> result = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,name,day,grams,kcal,protein,fat,carbs,note_only FROM meal WHERE owner=? AND deleted=0 ORDER BY day DESC,id DESC",
                new String[]{Long.toString(owner)})) {
            while (c.moveToNext()) result.add(new Meal(c.getLong(0), c.getString(1), c.getString(2),
                    c.getDouble(3), nutrients(c, 4), null, c.getInt(8)!=0));
        }
        return result;
    }

    Meal meal(long owner, long id) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,name,day,grams,kcal,protein,fat,carbs,photo,note_only FROM meal WHERE id=? AND owner=? AND deleted=0",
                ids(id, owner))) {
            return c.moveToFirst() ? new Meal(c.getLong(0), c.getString(1), c.getString(2),
                    c.getDouble(3), nutrients(c, 4), c.getBlob(8), c.getInt(9)!=0) : null;
        }
    }

    long saveMeal(long owner, long id, String name, String date, double grams, Nutrition per100, byte[] photo) {
        ContentValues v = foodValues(name, per100);
        v.put("day", date);
        v.put("grams", grams);
        if (photo != null) v.put("photo", photo);
        else v.putNull("photo");
        SQLiteDatabase db=getWritableDatabase();
        long saved;
        db.beginTransaction();
        try {
            v.put("deleted",0);
            saved=writeOwned("meal",owner,id,v);
            DiarySync.mark(db,owner,saved);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        notifyChange(owner);
        return saved;
    }

    void deleteMeal(long owner, long id) {
        SQLiteDatabase db=getWritableDatabase();
        if (owner==0) {
            db.delete("meal","id=? AND owner=?",ids(id,owner));
            return;
        }
        db.beginTransaction();
        try {
            db.execSQL("UPDATE meal SET deleted=1,photo=NULL,name='',day='',grams=1,kcal=0,protein=0,fat=0,carbs=0 "
                    +"WHERE id=? AND owner=?",ids(id,owner));
            DiarySync.mark(db,owner,id);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        notifyChange(owner);
    }

    private long writeOwned(String table, long owner, long id, ContentValues v) {
        SQLiteDatabase db = getWritableDatabase();
        if (id == 0) {
            v.put("owner", owner);
            return db.insertOrThrow(table, null, v);
        }
        if (db.update(table, v, "id=? AND owner=?", ids(id, owner)) != 1) {
            throw new IllegalStateException("Запись больше недоступна");
        }
        return id;
    }

    private static ContentValues foodValues(String name, Nutrition n) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("kcal", n.calories);
        v.put("protein", n.protein);
        v.put("fat", n.fat);
        v.put("carbs", n.carbs);
        return v;
    }

    private static Nutrition nutrients(Cursor c, int i) {
        return new Nutrition(c.getDouble(i), c.getDouble(i+1), c.getDouble(i+2), c.getDouble(i+3));
    }

    private static String[] ids(long id, long owner) {
        return new String[]{Long.toString(id), Long.toString(owner)};
    }
}
