package com.luminalabs.Vella;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;

class Db extends SQLiteOpenHelper {
    Db(Context c) { super(c.getApplicationContext(), "vella.db", null, 1); }

    @Override public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE audit(id INTEGER PRIMARY KEY, ts INTEGER, event TEXT)");
        d.execSQL("CREATE TABLE task(id INTEGER PRIMARY KEY, goal TEXT, status TEXT)");
        d.execSQL("CREATE TABLE capability(name TEXT PRIMARY KEY, enabled INTEGER)");
        for (String n : new String[]{"model", "generate", "mcp", "providers"})
            d.execSQL("INSERT INTO capability VALUES(?,1)", new Object[]{n});
    }
    @Override public void onUpgrade(SQLiteDatabase d, int a, int b) {}
    @Override public void onOpen(SQLiteDatabase d) {
        for (String n : new String[]{"web", "api", "command", "plugin", "browser"})
            d.execSQL("INSERT OR IGNORE INTO capability VALUES(?,1)", new Object[]{n});
    }

    void log(String event) {
        ContentValues v = new ContentValues();
        v.put("ts", System.currentTimeMillis());
        v.put("event", event);
        getWritableDatabase().insert("audit", null, v);
    }
    long startTask(String goal) {
        ContentValues v = new ContentValues();
        v.put("goal", goal.replaceAll("[A-Za-z0-9_\\-]{20,}", "[redacted]"));
        v.put("status", "Running");
        return getWritableDatabase().insert("task", null, v);
    }
    void status(long id, String s) {
        getWritableDatabase().execSQL("UPDATE task SET status=? WHERE id=?", new Object[]{s, id});
    }
    String interrupted() {
        List<String> r = rows("SELECT goal FROM task WHERE status='Running' ORDER BY id DESC");
        getWritableDatabase().execSQL("UPDATE task SET status='Paused' WHERE status='Running'");
        return r.isEmpty() ? null : r.get(0);
    }
    boolean enabled(String n) {
        return rows("SELECT enabled FROM capability WHERE name='" + n + "'").contains("1");
    }
    void toggle(String n) {
        getWritableDatabase().execSQL("UPDATE capability SET enabled=1-enabled WHERE name=?",
            new Object[]{n});
    }
    List<String> rows(String sql) {
        List<String> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(sql, null)) {
            while (c.moveToNext()) out.add(c.getString(0));
        }
        return out;
    }
}