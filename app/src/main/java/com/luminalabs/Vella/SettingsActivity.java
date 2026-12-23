package com.luminalabs.Vella;
import android.app.*;
import android.content.Intent;
import android.os.Bundle;
import android.widget.*;
import java.io.*;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.util.Arrays;

public class SettingsActivity extends Activity {
    private Db db;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        db = new Db(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        add(root, "Capabilities (tap to toggle)", this::capabilities);
        add(root, "Task history", () -> list("Tasks",
            "SELECT status || ': ' || goal FROM task ORDER BY id DESC LIMIT 100"));
        add(root, "Audit history", () -> list("Audit",
            "SELECT datetime(ts/1000,'unixepoch','localtime') || ' ' || event FROM audit ORDER BY id DESC LIMIT 100"));
        add(root, "OAuth connection", () -> startActivity(new Intent(this, OAuthActivity.class)));
        add(root, "Install plugin (.dex)", () -> startActivityForResult(
            new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1));
        add(root, "Unload model", () -> { Engine.stop(); toast("Unloaded"); });
        add(root, "Storage", () -> toast("Model: " + size(getFilesDir()) / 1000000 + " MB, cache: "
            + size(getCacheDir()) / 1000000 + " MB"));
        add(root, "Clear history", () -> {
            db.getWritableDatabase().execSQL("DELETE FROM task");
            db.getWritableDatabase().execSQL("DELETE FROM audit");
            toast("Cleared");
        });
        setContentView(root);
    }
    private long size(File f) {
        if (f.isFile()) return f.length();
        long n = 0;
        File[] all = f.listFiles();
        if (all != null) for (File x : all) n += size(x);
        return n;
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        try (InputStream in = getContentResolver().openInputStream(data.getData())) {
            byte[] dex = new byte[500001];
            int n = 0, r;
            while (n < dex.length && (r = in.read(dex, n, dex.length - n)) > 0) n += r;
            if (n > 500000) { toast("Plugin is over 500 KB"); return; }
            byte[] code = Arrays.copyOf(dex, n);
            String hash = String.format("%064x",
                new BigInteger(1, MessageDigest.getInstance("SHA-256").digest(code)));
            EditText name = new EditText(this);
            name.setHint("Plugin name (one word)");
            new AlertDialog.Builder(this).setTitle("Trust this plugin?").setMessage("SHA-256 " + hash)
                .setView(name).setNegativeButton("Cancel", null)
                .setPositiveButton("Install", (d, i) -> {
                    String p = name.getText().toString().replaceAll("[^A-Za-z0-9_]", "");
                    File dir = new File(getFilesDir(), "plugins");
                    dir.mkdirs();
                    try (FileOutputStream o = new FileOutputStream(new File(dir, p + ".dex"))) {
                        o.write(code);
                        db.log("Installed plugin " + p + " " + hash);
                        toast("Installed " + p);
                    } catch (Exception e) { toast("Install failed"); }
                }).show();
        } catch (Exception e) { toast("Could not read file"); }
    }
    private void add(LinearLayout l, String name, Runnable r) {
        Button x = new Button(this);
        x.setText(name);
        x.setOnClickListener(v -> r.run());
        l.addView(x);
    }
    private void list(String title, String sql) {
        new AlertDialog.Builder(this).setTitle(title)
            .setItems(db.rows(sql).toArray(new String[0]), null).show();
    }
    private void capabilities() {
        String[] n = db.rows("SELECT name FROM capability ORDER BY name").toArray(new String[0]);
        String[] shown = new String[n.length];
        for (int i = 0; i < n.length; i++) shown[i] = n[i] + (db.enabled(n[i]) ? ": on" : ": off");
        new AlertDialog.Builder(this).setTitle("Capabilities")
            .setItems(shown, (d, i) -> { db.toggle(n[i]); db.log("Toggled " + n[i]); }).show();
    }
}