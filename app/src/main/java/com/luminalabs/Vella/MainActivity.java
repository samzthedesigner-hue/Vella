package com.luminalabs.Vella;
import android.app.AlertDialog;
import android.content.*;
import android.os.*;
import android.util.Base64;
import android.view.WindowManager;
import android.view.Gravity;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.graphics.Color;
import android.media.MediaPlayer;
import java.io.*;
import java.net.*;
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
    private TextView notice;
    private MediaPlayer player;
    private final Handler noticeHandler = new Handler(Looper.getMainLooper());
    private Vault vault;
    private Db db;
    private volatile String lastAssistantText = "";

    // The app itself stays accessible. Biometrics are requested only when
    // the user explicitly opens a protected Vault credential.
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 73);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        vault = new Vault(this);
        db = new Db(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 24, 24, 24);
        notice = new TextView(this);
        notice.setTextColor(Color.GREEN);
        notice.setGravity(Gravity.END);
        notice.setVisibility(android.view.View.GONE);
        root.addView(notice, new LinearLayout.LayoutParams(-1, -2));
        log = new TextView(this);
        log.setTextIsSelectable(true);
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
        button(root, "Copy displayed text", this::copyDisplayedText);
        button(root, "Ask Groq for feedback", this::askGroqForFeedback);
        button(root, "Check for updates", () -> UpdateManager.check(this));
        button(root, "Vault", this::showVault);
        button(root, "Connect provider", () -> {
            if (db.enabled("providers"))
                startActivity(new Intent(this, ProviderActivity.class));
            else say("Providers are turned off");
        });
        button(root, "Calm AI Assistant voice: " + (getSharedPreferences("settings", 0).getBoolean("voice_output", false) ? "ON" : "OFF"), () -> {
            boolean on = !getSharedPreferences("settings", 0).getBoolean("voice_output", false);
            getSharedPreferences("settings", 0).edit().putBoolean("voice_output", on).apply();
            say("Calm voice output " + (on ? "enabled" : "disabled"));
            recreate();
        });
        button(root, "Voice agents (Orion / Iris)", this::chooseVoiceAgent);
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
        try { TaskService.start(this); } catch (Exception ignored) {}
        new Thread(() -> {
            String out, state = "Completed";
            try { out = new Agent(this, db, id).handle(resume ? null : t); }
            catch (Exception e) {
                out = "Error: " + e.getMessage();
                state = "Failed";
                providerNotice("GROQ", e.getMessage());
            }
            db.status(id, state);
            try {
                TaskService.completed(getApplicationContext(), state.equals("Completed"));
                TaskService.stop(getApplicationContext());
            } catch (Exception ignored) {}
            String o = out;
            if (getSharedPreferences("settings", 0).getBoolean("voice_output", false)
                    && state.equals("Completed") && !o.isEmpty()) speakCalm(o);
            if (state.equals("Completed")) lastAssistantText = o;
            runOnUiThread(() -> say("Vella: " + o));
        }).start();
    }
    private void copyDisplayedText() {
        String text = lastAssistantText == null ? "" : lastAssistantText.trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "There is no Vella response to copy yet.", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        clipboard.setPrimaryClip(ClipData.newPlainText("Vella response", text));
        Toast.makeText(this, "Displayed response copied.", Toast.LENGTH_SHORT).show();
    }

    private void askGroqForFeedback() {
        EditText issue = new EditText(this);
        issue.setMinLines(4);
        issue.setGravity(Gravity.TOP | Gravity.START);
        issue.setHint("Describe the issue or paste the text you want Groq to review.");
        if (lastAssistantText != null && !lastAssistantText.trim().isEmpty())
            issue.setText(lastAssistantText);
        LinearLayout form = new LinearLayout(this);
        form.setPadding(24, 8, 24, 8);
        form.setOrientation(LinearLayout.VERTICAL);
        form.addView(issue, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Ask Groq")
            .setMessage("Send this text to Groq for feedback? API keys and Vault credentials are never included.")
            .setView(form).setNegativeButton("Cancel", null)
            .setPositiveButton("Send", null).create();
        dialog.setOnShowListener(v -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b -> {
            String prompt = issue.getText().toString().trim();
            if (prompt.isEmpty()) { issue.setError("Enter the issue or text to review."); return; }
            dialog.dismiss();
            say("Groq: reviewing your feedback request...");
            new Thread(() -> {
                String answer;
                try {
                    answer = Engine.askGroqOnly(this,
                        "You are Groq providing a technical review for the Vella Android assistant. "
                        + "Analyse the user's reported issue or supplied text, identify likely causes, "
                        + "give actionable feedback and distinguish facts from assumptions. "
                        + "Do not request or expose API keys, tokens, passwords, or other secrets.",
                        prompt);
                } catch (Exception e) {
                    answer = "Groq feedback request failed: " + (e.getMessage() == null ? "Unknown error" : e.getMessage());
                    providerNotice("GROQ", e.getMessage());
                }
                String result = answer;
                if (!answer.startsWith("Groq feedback request failed:")) lastAssistantText = answer;
                runOnUiThread(() -> say("Groq feedback: " + result));
            }).start();
        }));
        dialog.show();
    }

    void providerFallback(String message) { say(message); }

    private void chooseVoiceAgent() {
        String[] names = {"Orion", "Iris"};
        String[] ids = {"agent_8301m4mvkm43fp3t0g1vqwtdxv75", "agent_0501makv4d7afw1b4gtggz0f8jkw"};
        new AlertDialog.Builder(this).setTitle("Choose a voice agent").setItems(names, (d, which) ->
            startActivity(new Intent(this, VoiceActivity.class)
                .putExtra("agent_id", ids[which]).putExtra("agent_name", names[which]))).show();
    }

    void providerNotice(String provider, String detail) {
        String d = detail == null ? "" : detail.toLowerCase();
        String label = provider == null ? "PROVIDER" : provider.toUpperCase();
        boolean quota = d.contains("quota") || d.contains("insufficient_quota")
            || d.contains("credit") || d.contains("monthly limit") || d.contains("usage limit");
        boolean rate = d.contains("429") || d.contains("rate limit") || d.contains("too many requests");
        if (!quota && !rate) return;
        runOnUiThread(() -> {
            notice.clearAnimation();
            notice.setText(label + (quota ? " QUOTA EXHAUSTED" : " RATE LIMITED"));
            notice.setVisibility(android.view.View.VISIBLE);
            AlphaAnimation flash = new AlphaAnimation(0.2f, 1f);
            flash.setDuration(450);
            flash.setRepeatMode(Animation.REVERSE);
            flash.setRepeatCount(Animation.INFINITE);
            notice.startAnimation(flash);
            noticeHandler.removeCallbacksAndMessages(null);
            noticeHandler.postDelayed(() -> {
                AlphaAnimation fade = new AlphaAnimation(1f, 0f);
                fade.setDuration(500);
                fade.setFillAfter(true);
                fade.setAnimationListener(new Animation.AnimationListener() {
                    @Override public void onAnimationStart(Animation animation) {}
                    @Override public void onAnimationRepeat(Animation animation) {}
                    @Override public void onAnimationEnd(Animation animation) {
                        notice.clearAnimation();
                        notice.setVisibility(android.view.View.GONE);
                    }
                });
                notice.startAnimation(fade);
            }, 9500);
        });
    }

    private void speakCalm(String text) {
        new Thread(() -> {
            File audio = new File(getCacheDir(), "vella-calm.mp3");
            try {
                JSONArray items = vault.list();
                JSONObject credential = null;
                for (int i = items.length() - 1; i >= 0; i--) {
                    JSONObject candidate = items.getJSONObject(i);
                    if ("ElevenLabs key".equals(candidate.optString("name"))) {
                        credential = candidate;
                        break;
                    }
                }
                if (credential == null) throw new IOException("Add an ElevenLabs API key in Connect provider");
                // Provider voice use must not trigger an unsolicited biometric prompt.
                String apiKey = vault.open(credential);
                HttpURLConnection h = (HttpURLConnection) new URL(
                    "https://api.elevenlabs.io/v1/text-to-speech/wr4xdLHuF6YzoF8oYc0H").openConnection();
                h.setRequestMethod("POST");
                h.setConnectTimeout(15000);
                h.setReadTimeout(60000);
                h.setDoOutput(true);
                h.setRequestProperty("xi-api-key", apiKey);
                h.setRequestProperty("Accept", "audio/mpeg");
                h.setRequestProperty("Content-Type", "application/json");
                JSONObject body = new JSONObject().put("text", text)
                    .put("model_id", "eleven_multilingual_v2");
                try (OutputStream out = h.getOutputStream()) {
                    out.write(body.toString().getBytes("UTF-8"));
                }
                int code = h.getResponseCode();
                if (code < 200 || code >= 300) {
                    InputStream err = h.getErrorStream();
                    String detail = "";
                    if (err != null) try (java.util.Scanner sc = new java.util.Scanner(err, "UTF-8")) {
                        detail = sc.useDelimiter("\\A").hasNext() ? sc.next() : "";
                    }
                    throw new IOException("ElevenLabs HTTP " + code + ": " + detail);
                }
                try (InputStream in = h.getInputStream(); FileOutputStream out = new FileOutputStream(audio)) {
                    byte[] buffer = new byte[8192];
                    for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
                }
                runOnUiThread(() -> {
                    try {
                        if (player != null) { player.release(); player = null; }
                        player = new MediaPlayer();
                        player.setDataSource(audio.getAbsolutePath());
                        player.setOnPreparedListener(MediaPlayer::start);
                        player.setOnCompletionListener(p -> { p.release(); player = null; audio.delete(); });
                        player.prepareAsync();
                    } catch (Exception e) { providerNotice("ELEVENLABS", e.getMessage()); }
                });
            } catch (Exception e) {
                providerNotice("ELEVENLABS", e.getMessage());
                String message = e.getMessage() == null ? "Voice service unavailable" : e.getMessage();
                if (!message.toLowerCase().contains("quota") && !message.contains("429")
                        && !message.toLowerCase().contains("rate limit")) {
                    runOnUiThread(() -> say("Calm AI Assistant voice unavailable: " + message));
                }
            }
        }).start();
    }

    @Override protected void onDestroy() {
        if (player != null) { player.release(); player = null; }
        noticeHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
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
        new BiometricPrompt(this, getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
            @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                showVaultContents();
            }
            @Override public void onAuthenticationError(int code, CharSequence message) {
                if (code != BiometricPrompt.ERROR_USER_CANCELED
                        && code != BiometricPrompt.ERROR_NEGATIVE_BUTTON)
                    Toast.makeText(MainActivity.this, "Vault remains locked.", Toast.LENGTH_SHORT).show();
            }
        }).authenticate(new BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Vault")
            .setSubtitle("Authenticate to view your saved credentials.")
            .setAllowedAuthenticators(0x800F).build());
    }

    private void showVaultContents() {
        try {
            JSONArray a = vault.list();
            String[] names = new String[a.length()];
            for (int i = 0; i < names.length; i++) {
                JSONObject o = a.getJSONObject(i);
                names[i] = o.getString("name") + " (" + o.getString("state") + ") ****";
            }
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            final AlertDialog[] vaultDialog = new AlertDialog[1];
            Button add = new Button(this);
            add.setText("Add API key manually");
            add.setOnClickListener(v -> {
                if (vaultDialog[0] != null) vaultDialog[0].dismiss();
                addVaultCredential();
            });
            box.addView(add);
            Button browse = new Button(this);
            browse.setText("Connect provider");
            browse.setOnClickListener(v -> startActivity(new Intent(this, ProviderActivity.class)));
            box.addView(browse);
            for (int i = 0; i < names.length; i++) {
                final int index = i;
                Button item = new Button(this);
                item.setText(names[i]);
                item.setOnClickListener(v -> unlock(index));
                box.addView(item);
            }
            AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Vault — " + names.length + " saved credentials")
                .setView(box).setNegativeButton("Close", null).create();
            vaultDialog[0] = dialog;
            dialog.show();
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } catch (Exception e) { say("Error: " + e.getMessage()); }
    }
    private void addVaultCredential() {
        String[] providers = {"Groq", "ElevenLabs", "GitHub", "OpenAI", "Anthropic", "Gemini", "Hugging Face", "Cloudflare", "Supabase", "Render", "Vercel"};
        Spinner choice = new Spinner(this);
        choice.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, providers));
        EditText secret = new EditText(this);
        secret.setHint("Paste API key / token");
        secret.setSingleLine(true);
        secret.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(24, 8, 24, 8);
        form.addView(choice);
        form.addView(secret);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Save encrypted credential")
            .setView(form).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = secret.getText().toString().trim();
            if (value.length() < 8 || value.matches("(?s).*\\s.*")) {
                secret.setError("Enter a valid key without spaces");
                return;
            }
            String name = providers[choice.getSelectedItemPosition()] + " key";
            try {
                vault.save(name, value, "manually saved");
                db.log("Saved credential " + name);
                secret.setText("");
                dialog.dismiss();
                say(name + " saved securely. Vault now contains " + vault.list().length() + " credentials.");
                showVaultContents();
            } catch (Exception e) {
                secret.setError("Save failed: " + e.getMessage());
            }
        }));
        dialog.show();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    private void unlock(int i) {
        try {
            String v = vault.open(vault.list().getJSONObject(i));
            db.log("Vault item opened");
            secure(new AlertDialog.Builder(MainActivity.this).setMessage(v)
                .setPositiveButton("Copy", (d, w) -> copy(v))
                .setNeutralButton("Delete", (d, w) -> {
                    try { vault.delete(i); db.log("Vault item deleted"); showVaultContents(); }
                    catch (Exception e) { say("Delete failed"); }
                }));
        } catch (Exception e) { say("Error: " + e.getMessage()); }
    }
}

