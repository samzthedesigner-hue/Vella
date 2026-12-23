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
        d.execSQL("CREATE TABLE IF NOT EXISTS step(id INTEGER PRIMARY KEY, task INTEGER, call TEXT, result TEXT)");
        for (String n : new String[]{"web", "api", "command", "plugin", "browser"})
            d.execSQL("INSERT OR IGNORE INTO capability VALUES(?,1)", new Object[]{n});
    }

    void log(String event) {
        ContentValues v = new ContentValues();
        v.put("ts", System.currentTimeMillis());
        v.put("event", Seal.close(event));
        getWritableDatabase().insert("audit", null, v);
    }
    long startTask(String goal) {
        ContentValues v = new ContentValues();
        v.put("goal", Seal.close(Guard.redact(goal)));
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
    long begin(long task, String call) {
        ContentValues v = new ContentValues();
        v.put("task", task);
        v.put("call", Seal.close(Guard.redact(call)));
        return getWritableDatabase().insert("step", null, v);
    }
    void finish(long step, String result) {
        getWritableDatabase().execSQL("UPDATE step SET result=? WHERE id=?",
            new Object[]{Seal.close(Guard.redact(result)), step});
    }
    String previous(long task, String call) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT call, result FROM step WHERE task=? AND result IS NOT NULL", new String[]{"" + task})) {
            while (c.moveToNext())
                if (Seal.open(c.getString(0)).equals(Guard.redact(call))) return Seal.open(c.getString(1));
        }
        return null;
    }
    long paused() {
        List<String> r = rows("SELECT id FROM task WHERE status='Paused' ORDER BY id DESC LIMIT 1");
        return r.isEmpty() ? -1 : Long.parseLong(r.get(0));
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
            while (c.moveToNext()) {
                StringBuilder row = new StringBuilder(String.valueOf(Seal.open(c.getString(0))));
                for (int i = 1; i < c.getColumnCount(); i++) row.append(" | ").append(Seal.open(c.getString(i)));
                out.add(row.toString());
            }
        }
        return out;
    }
}

