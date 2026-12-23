package com.luminalabs.Vella;
import android.app.AlertDialog;
import android.content.*;
import android.os.*;
import android.util.Base64;
import android.view.WindowManager;
import android.widget.*;
import androidx.biometric.BiometricPrompt;
import androidx.fragment.app.FragmentActivity;
import org.json.*;
import java.math.BigInteger;
import java.security.*;
import java.security.interfaces.*;
import java.security.spec.*;

public class MainActivity extends FragmentActivity {
    private TextView log;
    private Vault vault;
    private Db db;
    private long left;
    private boolean prompting;

    @Override protected void onStart() {
        super.onStart();
        int after = getSharedPreferences("settings", 0).getInt("lock", 60);
        if (prompting || after == 0 || System.currentTimeMillis() - left < after * 1000L) return;
        prompting = true;
        getWindow().getDecorView().setVisibility(android.view.View.INVISIBLE);
        Unlock.then(this, () -> {
            prompting = false;
            left = System.currentTimeMillis();
            getWindow().getDecorView().setVisibility(android.view.View.VISIBLE);
        }, this::finishAffinity);
    }
    @Override protected void onStop() {
        super.onStop();
        if (!prompting) left = System.currentTimeMillis();
    }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        vault = new Vault(this);
        db = new Db(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 24, 24, 24);
        log = new TextView(this);
        log.setText("Vella\nAsk anything, or use: generate, connect, web, fetch, api, mcp, open, run, plugin.");
        ScrollView scroll = new ScrollView(this);
        scroll.addView(log);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        EditText input = new EditText(this);
        input.setHint("Message Vella");
        if (b == null && db.interrupted() != null)
            say("A task was interrupted. Send: resume");
        root.addView(input);
        button(root, "Send", () -> {
            String t = input.getText().toString().trim();
            if (t.isEmpty()) return;
            input.setText("");
            say("You: " + t);
            handle(t);
        });
        button(root, "Vault", this::showVault);
        button(root, "Connect provider", () -> {
            if (db.enabled("providers"))
                startActivity(new Intent(this, ProviderActivity.class));
            else say("Providers are turned off");
        });
        button(root, "Settings",
            () -> startActivity(new Intent(this, SettingsActivity.class)));
        setContentView(root);
    }
    private void button(LinearLayout l, String name, Runnable r) {
        Button x = new Button(this);
        x.setText(name);
        x.setOnClickListener(v -> r.run());
        l.addView(x);
    }
    private void say(String s) { log.append("\n\n" + s); }

    private void handle(String t) {
        boolean resume = t.equalsIgnoreCase("resume");
        long id = resume ? db.paused() : db.startTask(t);
        if (id < 0) { say("Nothing to resume"); return; }
        if (resume) db.status(id, "Running");
        say("Vella: working...");
        new Thread(() -> {
            String out, state = "Completed";
            try { out = new Agent(this, db, id).handle(resume ? null : t); }
            catch (Exception e) { out = "Error: " + e.getMessage(); state = "Failed"; }
            db.status(id, state);
            String o = out;
            runOnUiThread(() -> say("Vella: " + o));
        }).start();
    }
    void generate(String kind) {
        try {
            if (!kind.equals("vapid")) {
                byte[] r = new byte[32];
                new SecureRandom().nextBytes(r);
                keep("Random secret", url(r));
                return;
            }
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(new ECGenParameterSpec("secp256r1"));
            KeyPair k = g.generateKeyPair();
            ECPoint w = ((ECPublicKey) k.getPublic()).getW();
            byte[] pub = new byte[65];
            pub[0] = 4;
            System.arraycopy(fix(w.getAffineX()), 0, pub, 1, 32);
            System.arraycopy(fix(w.getAffineY()), 0, pub, 33, 32);
            keep("VAPID public", url(pub));
            keep("VAPID private", url(fix(((ECPrivateKey) k.getPrivate()).getS())));
        } catch (Exception e) { say("Error: " + e.getMessage()); }
    }
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level == TRIM_MEMORY_RUNNING_CRITICAL) Engine.stop();
    }
    private static byte[] fix(BigInteger n) {
        byte[] s = n.toByteArray(), o = new byte[32];
        int len = Math.min(s.length, 32);
        System.arraycopy(s, s.length - len, o, 32 - len, len);
        return o;
    }
    private static String url(byte[] x) {
        return Base64.encodeToString(x, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }
    private void keep(String name, String value) throws Exception {
        vault.save(name, value, "generated locally");
        db.log("Generated " + name);
        say("Saved " + name);
        secure(new AlertDialog.Builder(this).setTitle(name).setMessage(value)
            .setPositiveButton("Copy", (d, i) -> copy(value))
            .setNegativeButton("Close", null));
    }
    private void secure(AlertDialog.Builder b) {
        AlertDialog d = b.create();
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.show();
    }
    private void copy(String v) {
        ClipboardManager c = getSystemService(ClipboardManager.class);
        ClipData data = ClipData.newPlainText("secret", v);
        PersistableBundle x = new PersistableBundle();
        x.putBoolean("android.content.extra.IS_SENSITIVE", true);
        data.getDescription().setExtras(x);
        c.setPrimaryClip(data);
        new Handler(Looper.getMainLooper()).postDelayed(c::clearPrimaryClip,
            getSharedPreferences("settings", 0).getInt("clip", 60) * 1000L);
    }
    private void showVault() {
        try {
            JSONArray a = vault.list();
            String[] names = new String[a.length()];
            for (int i = 0; i < names.length; i++) {
                JSONObject o = a.getJSONObject(i);
                names[i] = o.getString("name") + " (" + o.getString("state") + ") ****";
            }
            secure(new AlertDialog.Builder(this).setTitle("Vault")
                .setItems(names, (d, i) -> unlock(i)));
        } catch (Exception e) { say("Error: " + e.getMessage()); }
    }
    private void unlock(int i) {
        new BiometricPrompt(this, getMainExecutor(),
            new BiometricPrompt.AuthenticationCallback() {
                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                    try {
                        String v = vault.open(vault.list().getJSONObject(i));
                        db.log("Vault item opened");
                        secure(new AlertDialog.Builder(MainActivity.this).setMessage(v)
                            .setPositiveButton("Copy", (d, w) -> copy(v))
                            .setNeutralButton("Delete", (d, w) -> {
                                try { vault.delete(i); db.log("Vault item deleted"); }
                                catch (Exception e) { say("Delete failed"); }
                            }));
                    } catch (Exception e) { say("Error: " + e.getMessage()); }
                }
            }).authenticate(new BiometricPrompt.PromptInfo.Builder().setTitle("Unlock credential")
                .setAllowedAuthenticators(0x800F).build());
    }
}

