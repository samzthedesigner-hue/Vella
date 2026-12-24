package com.luminalabs.Vella;
import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.text.InputType;
import android.widget.*;
import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.security.*;
import org.json.JSONObject;

public class SettingsActivity extends Activity {
    private Db db;
    private SharedPreferences prefs;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        db = new Db(this);
        prefs = getSharedPreferences("settings", 0);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        add(root, "Capability registry", this::capabilities);
        add(root, "Accounts, MCP servers, backup", () -> startActivity(new Intent(this, ManageActivity.class)));
        add(root, "OAuth connection", () -> startActivity(new Intent(this, OAuthActivity.class)));
        add(root, "Trusted plugin publisher", () -> ask("Public key (base64 DER)",
            v -> prefs.edit().putString("publisher", v).apply()));
        add(root, "Install signed plugin", () -> startActivityForResult(
            new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1));
        add(root, "Session lock seconds (0 = off)", () -> number("lock"));
        add(root, "Clipboard clear seconds", () -> number("clip"));
        add(root, "Privacy: offline mode on/off", () -> {
            boolean on = !prefs.getBoolean("offline", false);
            prefs.edit().putBoolean("offline", on).apply();
            toast("Offline mode " + (on ? "on" : "off"));
        });
        add(root, "Local model fallback on/off", () -> {
            boolean on = !prefs.getBoolean("local_fallback", true);
            prefs.edit().putBoolean("local_fallback", on).apply();
            toast("Local model fallback " + (on ? "on" : "off"));
        });
        add(root, "Task history", () -> list("Tasks",
            "SELECT status, goal FROM task ORDER BY id DESC LIMIT 100"));
        add(root, "Audit history", () -> list("Audit",
            "SELECT datetime(ts/1000,'unixepoch','localtime'), event FROM audit ORDER BY id DESC LIMIT 100"));
        add(root, "Storage", () -> toast("Files: " + size(getFilesDir()) / 1000000 + " MB, cache: "
            + size(getCacheDir()) / 1000000 + " MB"));
        add(root, "Clear history", () -> {
            for (String t : new String[]{"task", "step", "audit"})
                db.getWritableDatabase().execSQL("DELETE FROM " + t);
            toast("Cleared");
        });
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }
    interface Value { void got(String v); }
    private void add(LinearLayout l, String name, Runnable r) {
        Button x = new Button(this);
        x.setText(name);
        x.setOnClickListener(v -> r.run());
        l.addView(x);
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
    private void ask(String hint, Value then) {
        EditText e = new EditText(this);
        e.setHint(hint);
        new AlertDialog.Builder(this).setView(e).setNegativeButton("Cancel", null)
            .setPositiveButton("OK", (d, w) -> then.got(e.getText().toString().trim())).show();
    }
    private void number(String key) {
        ask("Seconds", v -> {
            if (v.matches("\\d{1,5}")) prefs.edit().putInt(key, Integer.parseInt(v)).apply();
            else toast("Enter a number");
        });
    }
    private void list(String title, String sql) {
        new AlertDialog.Builder(this).setTitle(title)
            .setItems(db.rows(sql).toArray(new String[0]), null).show();
    }
    private void capabilities() {
        String[] n = db.rows("SELECT name FROM capability ORDER BY name").toArray(new String[0]);
        String[] shown = new String[n.length];
        for (int i = 0; i < n.length; i++) shown[i] = n[i] + (db.enabled(n[i]) ? ": on" : ": off");
        new AlertDialog.Builder(this).setTitle("Capabilities").setItems(shown, (d, i) ->
            new AlertDialog.Builder(this).setTitle(shown[i]).setMessage(Registry.describe(n[i]))
                .setNegativeButton("Close", null)
                .setPositiveButton("Turn on/off", (x, y) -> { db.toggle(n[i]); db.log("Toggled " + n[i]); })
                .show()).show();
    }
    private long size(File f) {
        if (f.isFile()) return f.length();
        long n = 0;
        File[] all = f.listFiles();
        if (all != null) for (File x : all) n += size(x);
        return n;
    }
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        try (InputStream in = getContentResolver().openInputStream(data.getData())) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0 && buf.size() <= 700000; ) buf.write(b, 0, n);
            if (buf.size() > 700000) { toast("Plugin too large"); return; }
            JSONObject o = new JSONObject(buf.toString("UTF-8"));
            byte[] dex = PluginPackage.verify(o, prefs.getString("publisher", ""));
            String name = o.getString("name").replaceAll("[^A-Za-z0-9_]", "");
            File dir = new File(getFilesDir(), "plugins");
            dir.mkdirs();
            try (FileOutputStream os = new FileOutputStream(new File(dir, name + ".dex"))) { os.write(dex); }
            db.log("Installed plugin " + name + " " + o.getString("version"));
            toast("Installed " + name);
        } catch (Exception e) { toast("Rejected: " + e.getMessage()); }
    }
}

