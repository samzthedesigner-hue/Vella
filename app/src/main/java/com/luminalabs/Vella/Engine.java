package com.luminalabs.Vella;

import org.json.*;
import androidx.fragment.app.FragmentActivity;
import android.widget.Toast;
import java.io.*;
import java.net.*;

class Engine {
    private static final String ENDPOINT = "https://api.groq.com/openai/v1/chat/completions";
    private static final String MODEL = "openai/gpt-oss-120b";

    private static String key(FragmentActivity activity) throws Exception {
        Vault vault = new Vault(activity);
        JSONArray items = vault.list();
        JSONObject item = null;
        for (int i = items.length() - 1; i >= 0; i--) {
            JSONObject candidate = items.getJSONObject(i);
            if ("Groq key".equals(candidate.optString("name"))) {
                item = candidate;
                break;
            }
        }
        if (item == null) throw new IOException("Groq key not configured");
        if (!Unlock.await(activity)) throw new IOException("Vault unlock cancelled");
        return vault.open(item);
    }

    static String ask(FragmentActivity activity, String system, String text, boolean json) throws Exception {
        boolean localEnabled = activity.getSharedPreferences("settings", 0).getBoolean("local_fallback", true);
        if (activity.getSharedPreferences("settings", 0).getBoolean("offline", false)) {
            if (!localEnabled) throw new IOException("Offline mode is enabled but local model fallback is disabled");
            fallbackNotice(activity, "Offline mode: using the on-device model.");
            return LocalModel.ask(activity, system, text, json);
        }
        Exception cloudFailure;
        try {
            return cloud(activity, system, text, json);
        } catch (Exception e) {
            cloudFailure = e;
            providerNotice(activity, "GROQ", e.getMessage());
        }
        if (!localEnabled) throw cloudFailure;
        try {
            fallbackNotice(activity, "Groq unavailable; using the on-device model.");
            return LocalModel.ask(activity, system, text, json);
        } catch (Exception localFailure) {
            throw new IOException("Groq unavailable (" + cloudFailure.getMessage()
                + ") and local model failed (" + localFailure.getMessage() + ")", localFailure);
        }
    }


    private static void fallbackNotice(FragmentActivity activity, String message) {
        if (activity instanceof MainActivity) {
            activity.runOnUiThread(() -> ((MainActivity) activity).providerFallback(message));
        } else {
            activity.runOnUiThread(() -> Toast.makeText(activity, message, Toast.LENGTH_SHORT).show());
        }
    }

    private static void providerNotice(FragmentActivity activity, String provider, String detail) {
        if (activity instanceof MainActivity) {
            ((MainActivity) activity).providerNotice(provider, detail);
            return;
        }
        String d = detail == null ? "" : detail.toLowerCase();
        boolean quota = d.contains("quota") || d.contains("credit") || d.contains("usage limit");
        boolean rate = d.contains("429") || d.contains("rate limit") || d.contains("too many requests");
        if (quota || rate) activity.runOnUiThread(() -> Toast.makeText(activity,
            provider + (quota ? " QUOTA EXHAUSTED" : " RATE LIMITED"), Toast.LENGTH_LONG).show());
    }

    static String askGroqOnly(FragmentActivity activity, String system, String text) throws Exception {
        return cloud(activity, system, text, false);
    }

    private static String cloud(FragmentActivity activity, String system, String text, boolean json) throws Exception {
        String apiKey = key(activity);
        JSONObject body = new JSONObject()
            .put("model", MODEL)
            .put("max_completion_tokens", 700)
            .put("messages", new JSONArray()
                .put(new JSONObject().put("role", "system").put("content", system))
                .put(new JSONObject().put("role", "user").put("content", text)));
        if (json) body.put("response_format", new JSONObject().put("type", "json_object"));

        HttpURLConnection h = (HttpURLConnection) new URL(ENDPOINT).openConnection();
        h.setRequestMethod("POST");
        h.setInstanceFollowRedirects(false);
        h.setConnectTimeout(20000);
        h.setReadTimeout(120000);
        h.setDoOutput(true);
        h.setRequestProperty("Authorization", "Bearer " + apiKey);
        h.setRequestProperty("Content-Type", "application/json");
        try (OutputStream out = h.getOutputStream()) {
            out.write(body.toString().getBytes("UTF-8"));
        }
        int status = h.getResponseCode();
        InputStream stream = status < 400 ? h.getInputStream() : h.getErrorStream();
        String response = "";
        if (stream != null) try (java.util.Scanner scanner = new java.util.Scanner(stream, "UTF-8")) {
            response = scanner.useDelimiter("\\A").hasNext() ? scanner.next() : "";
        }
        if (status < 200 || status >= 300)
            throw new IOException("Groq API HTTP " + status + ": " + response.substring(0, Math.min(response.length(), 1200)));
        JSONObject result = new JSONObject(response);
        JSONArray choices = result.getJSONArray("choices");
        if (choices.length() == 0) throw new IOException("Groq returned no response");
        return choices.getJSONObject(0).getJSONObject("message").optString("content", "");
    }

    static void stop() { LocalModel.stop(); }
}
