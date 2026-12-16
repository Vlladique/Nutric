package ru.chumakov.nutric;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/** Replicate serving snapshots. Pictures, passwords, notes and recipes stay on the device. */
final class DiarySync {
    private static final String[] VALUES = {"grams","kcal","protein","fat","carbs"};
    private static final int LIMIT = 4_000_000;

    static void migrate(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE meal ADD COLUMN uid TEXT");
        db.execSQL("ALTER TABLE meal ADD COLUMN version INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE meal ADD COLUMN dirty INTEGER NOT NULL DEFAULT 1");
        db.execSQL("ALTER TABLE meal ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0");
        db.execSQL("CREATE UNIQUE INDEX meal_uid ON meal(owner,uid)");
        db.execSQL("UPDATE meal SET uid=lower(hex(randomblob(16))),version=1 WHERE note_only=0");
    }

    static int pending(SQLiteDatabase db,long owner) {
        return (int)android.database.DatabaseUtils.longForQuery(db,
                "SELECT count(*) FROM meal WHERE owner=? AND dirty=1 AND note_only=0",
                new String[]{Long.toString(owner)});
    }

    // Make a revision increase even for two edits in the same millisecond.
    static void mark(SQLiteDatabase db, long owner, long id) {
        db.execSQL("UPDATE meal SET uid=coalesce(uid,lower(hex(randomblob(16)))), "
                +"version=max(version+1,?),dirty=1 WHERE owner=? AND id=?",
                new Object[]{System.currentTimeMillis(),owner,id});
    }

    static boolean validServer(String base) {
        if (!PhotoApi.validBase(base)) return false;
        URI uri=URI.create(base);
        return "127.0.0.1".equals(uri.getHost()) || "10.0.2.2".equals(uri.getHost());
    }

    static int exchange(SQLiteDatabase db,long owner,String base,String key) throws Exception {
        if (owner<=0 || !validServer(base) || !key.matches("[a-f0-9]{32}")) throw new IllegalArgumentException();
        String account=Long.toString(owner);
        Map<String,Long> sent=new HashMap<>();
        JSONArray changes=new JSONArray();
        try (Cursor c=db.rawQuery("SELECT uid,version,deleted,name,day,grams,kcal,protein,fat,carbs "
                +"FROM meal WHERE owner=? AND note_only=0 AND dirty=1",new String[]{account})) {
            while (c.moveToNext()) {
                String uid=c.getString(0);
                sent.put(uid,c.getLong(1));
                boolean removed=c.getInt(2)!=0;
                JSONObject item=new JSONObject().put("uid",uid).put("version",c.getLong(1)).put("deleted",removed);
                if (!removed) {
                    item.put("name",c.getString(3)).put("day",c.getString(4));
                    for (int i=0;i<VALUES.length;i++) item.put(VALUES[i],c.getDouble(i+5));
                }
                changes.put(item);
            }
        }
        JSONArray result=post(base,key,new JSONObject().put("changes",changes));
        db.beginTransaction();
        try {
            for (int i=0;i<result.length();i++) {
                JSONObject item=result.getJSONObject(i);
                String uid=item.getString("uid");
                long version=item.getLong("version");
                if (!uid.matches("[0-9a-f]{32}") || version<=0 || version>=1L<<53) throw new IOException();
                String[] args={account,uid};
                boolean exists;
                try (Cursor c=db.rawQuery("SELECT version,dirty FROM meal WHERE owner=? AND uid=?",args)) {
                    exists=c.moveToFirst();
                    if (exists) {
                        // Never acknowledge a local edit made while the HTTP request was in flight.
                        if (c.getInt(1)!=0 && sent.getOrDefault(uid,-1L)!=c.getLong(0)) continue;
                        if (c.getLong(0)>version) continue;
                    }
                }
                boolean removed=item.getBoolean("deleted");
                ContentValues row=new ContentValues();
                row.put("owner",owner);
                row.put("uid",uid);
                row.put("version",version);
                row.put("dirty",0);
                row.put("deleted",removed?1:0);
                if (removed) {
                    row.putNull("photo");
                    row.put("name","");
                    row.put("day","");
                    for (String field:VALUES) row.put(field,field.equals("grams")?1:0);
                } else {
                    String name=item.getString("name").trim();
                    if (name.isEmpty() || name.length()>140) throw new IOException();
                    row.put("name",name);
                    row.put("day",LocalDate.parse(item.getString("day")).toString());
                    for (String field:VALUES) {
                        double v=item.getDouble(field);
                        if (!Double.isFinite(v) || v<0 || (field.equals("grams") && (v==0||v>100000))) throw new IOException();
                        row.put(field,v);
                    }
                }
                if (exists) db.update("meal",row,"owner=? AND uid=?",args);
                else db.insertOrThrow("meal",null,row);
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        return pending(db,owner);
    }

    static class Rejected extends IOException {
        final int status;
        Rejected(int status) { this.status=status; }
    }

    private static JSONArray post(String base,String key,JSONObject payload) throws Exception {
        HttpURLConnection conn=(HttpURLConnection)new URL(base.replaceAll("/+$","")+"/sync").openConnection();
        conn.setConnectTimeout(4000);
        conn.setReadTimeout(10000);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type","application/json");
        conn.setRequestProperty("Authorization","Bearer "+key);
        conn.setDoOutput(true);
        try {
            byte[] data=payload.toString().getBytes(StandardCharsets.UTF_8);
            if (data.length>LIMIT) throw new Rejected(413);
            conn.setFixedLengthStreamingMode(data.length);
            try (OutputStream out=conn.getOutputStream()) { out.write(data); }
            int code=conn.getResponseCode();
            if (code!=200) throw new Rejected(code);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(InputStream in=conn.getInputStream()) {
                byte[] buffer=new byte[4096];
                for(int size;(size=in.read(buffer))!=-1;) {
                    if (bytes.size()+size>LIMIT) throw new IOException();
                    bytes.write(buffer,0,size);
                }
            }
            return new JSONObject(new String(bytes.toByteArray(),StandardCharsets.UTF_8)).getJSONArray("entries");
        } finally { conn.disconnect(); }
    }
}
