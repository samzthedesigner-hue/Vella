package com.luminalabs.Vella;
import android.app.AlertDialog;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.*;
import androidx.fragment.app.FragmentActivity;
import org.json.*;
import java.io.*;

public class ManageActivity extends FragmentActivity {
    private Vault vault;
    private char[] pass;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        vault = new Vault(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        add(root, "Accounts and keys", this::accounts);
        add(root, "MCP servers", this::servers);
        add(root, "Export encrypted backup", () -> askPass(() -> pick(Intent.ACTION_CREATE_DOCUMENT, 1)));
        add(root, "Restore backup", () -> askPass(() -> pick(Intent.ACTION_OPEN_DOCUMENT, 2)));
        setContentView(root);
    }
    private void add(LinearLayout l, String name, Runnable r) {
        Button x = new Button(this);
        x.setText(name);
        x.setOnClickListener(v -> r.run());
        l.addView(x);
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        return e;
    }
    private void accounts() {
        try {
            JSONArray a = vault.list();
            String[] names = new String[a.length()];
            for (int i = 0; i < names.length; i++) {
                JSONObject o = a.getJSONObject(i);
                boolean old = Guard.expired(o.optLong("expires"), System.currentTimeMillis());
                names[i] = o.getString("name") + (old ? " (EXPIRED)" : "");
            }
            new AlertDialog.Builder(this).setTitle("Accounts")
                .setItems(names, (d, i) -> account(i, names[i])).show();
        } catch (JSONException e) { toast("Could not read vault"); }
    }
    private void account(int i, String name) {
        String[] actions = {"Set expiry", "Rotate", "Disconnect", "Details", "Set scopes"};
        new AlertDialog.Builder(this).setTitle(name).setItems(actions, (d, w) -> {
            if (w == 3) {
                try {
                    JSONObject o = vault.list().getJSONObject(i);
                    new AlertDialog.Builder(this).setMessage("State: " + o.optString("state")
                        + "\nSource: " + o.optString("source") + "\nScopes: " + o.optString("scopes")
                        + "\nCreated: " + new java.util.Date(o.optLong("created"))
                        + "\nExpires: " + (o.optLong("expires") > 0 ? new java.util.Date(o.optLong("expires")) : "not set")
                        + "\nFingerprint: " + o.optString("fp")).show();
                } catch (JSONException e) { toast("Could not read"); }
            } else if (w == 4) {
                EditText scopes = field("Scopes");
                new AlertDialog.Builder(this).setView(scopes).setPositiveButton("Save", (x, y) -> {
                    try { vault.setField(i, "scopes", scopes.getText().toString()); }
                    catch (JSONException e) { toast("Save failed"); }
                }).show();
            } else if (w == 0) {
                EditText days = field("Days until expiry");
                days.setInputType(InputType.TYPE_CLASS_NUMBER);
                new AlertDialog.Builder(this).setView(days).setPositiveButton("Save", (x, y) -> {
                    try {
                        vault.setExpiry(i, System.currentTimeMillis()
                            + Long.parseLong(days.getText().toString()) * 86400000L);
                    } catch (Exception e) { toast("Invalid number"); }
                }).show();
            } else if (w == 1 && name.startsWith("GitLab key")) {
                new AlertDialog.Builder(this).setMessage("Rotate now? The old token stops working.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Rotate", (x, y) ->
                        Unlock.then(this, () -> work(() -> rotate(i)), () -> toast("Cancelled"))).show();
            } else if (w == 1) {
                toast("Create a new key, save it, then disconnect the old one");
                startActivity(new Intent(this, ProviderActivity.class));
            } else {
                new AlertDialog.Builder(this).setMessage("Delete from Vella? Also revoke it on the provider's site.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete", (x, y) -> {
                        try { vault.delete(i); new Db(this).log("Disconnected " + name); }
                        catch (JSONException e) { toast("Delete failed"); }
                    }).show();
            }
        }).show();
    }
    private String rotate(int i) {
        try {
            String old = vault.open(vault.list().getJSONObject(i));
            java.net.HttpURLConnection h = (java.net.HttpURLConnection)
                new java.net.URL("https://gitlab.com/api/v4/personal_access_tokens/self/rotate").openConnection();
            h.setRequestMethod("POST");
            h.setInstanceFollowRedirects(false);
            h.setRequestProperty("Authorization", "Bearer " + old);
            try (java.util.Scanner s = new java.util.Scanner(h.getInputStream(), "UTF-8")) {
                vault.save("GitLab key", new JSONObject(s.useDelimiter("\\A").next()).getString("token"), "valid");
            }
            vault.delete(i);
            new Db(this).log("Rotated GitLab key");
            return "Rotated";
        } catch (Exception e) { return "Rotation failed. Check the token on GitLab."; }
    }
    private void servers() {
        SharedPreferences p = getSharedPreferences("mcp", 0);
        String[] names = p.getAll().keySet().toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("MCP servers (tap to remove)")
            .setItems(names, (d, i) -> p.edit().remove(names[i]).apply())
            .setPositiveButton("Add", (d, w) -> {
                LinearLayout l = new LinearLayout(this);
                l.setOrientation(LinearLayout.VERTICAL);
                EditText name = field("Short name"), url = field("https://...");
                l.addView(name);
                l.addView(url);
                new AlertDialog.Builder(this).setView(l).setPositiveButton("Save", (x, y) -> {
                    String u = url.getText().toString().trim();
                    String n = name.getText().toString().replaceAll("\\s", "");
                    if (n.isEmpty() || Guard.host(u).isEmpty()) toast("Name and HTTPS URL needed");
                    else p.edit().putString(n, u).apply();
                }).show();
            }).show();
    }
    private void askPass(Runnable next) {
        EditText e = field("Passphrase (12+ characters)");
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this).setView(e).setPositiveButton("OK", (d, w) -> {
            if (e.length() < 12) { toast("Too short"); return; }
            pass = e.getText().toString().toCharArray();
            next.run();
        }).show();
    }
    private void pick(String action, int req) {
        startActivityForResult(new Intent(action).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, "vella.backup"), req);
    }
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || pass == null) return;
        Uri uri = data.getData();
        if (req == 1) Unlock.then(this, () -> work(() -> export(uri)), () -> toast("Cancelled"));
        else if (req == 2) work(() -> restore(uri));
    }
    interface Job { String run() throws Exception; }
    private void work(Job job) {
        new Thread(() -> {
            String msg;
            try { msg = job.run(); }
            catch (Exception e) { msg = "Backup failed. Check the passphrase."; }
            String m = msg;
            runOnUiThread(() -> toast(m));
        }).start();
    }
    private String export(Uri uri) throws Exception {
        JSONArray a = vault.list(), out = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            out.put(new JSONObject().put("name", o.getString("name")).put("state", o.getString("state"))
                .put("expires", o.optLong("expires")).put("source", o.optString("source"))
                .put("scopes", o.optString("scopes")).put("value", vault.open(o)));
        }
        try (OutputStream os = getContentResolver().openOutputStream(uri)) {
            os.write(Backup.seal(out.toString().getBytes("UTF-8"), pass));
        }
        return "Exported " + out.length();
    }
    private String restore(Uri uri) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0 && buf.size() < 5000000; ) buf.write(b, 0, n);
        }
        JSONArray a = new JSONArray(new String(Backup.open(buf.toByteArray(), pass), "UTF-8"));
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            vault.save(o.getString("name"), o.getString("value"), o.getString("state"));
            int last = vault.list().length() - 1;
            vault.setExpiry(last, o.optLong("expires"));
            vault.setField(last, "source", o.optString("source"));
            vault.setField(last, "scopes", o.optString("scopes"));
        }
        return "Restored " + a.length();
    }
}

