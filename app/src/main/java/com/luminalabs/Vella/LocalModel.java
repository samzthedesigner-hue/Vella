package com.luminalabs.Vella;

import android.content.Context;
import org.json.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;

final class LocalModel {
    private static final String MODEL_SHA = "7add77b8d3736d6b2fd21dc96e69be026f19bde843e9988b43cef1315fc5eebe";
    private static final int PORT = 8080;
    private static Process server;
    private LocalModel() {}

    static synchronized String ask(Context context, String system, String prompt, boolean json) throws Exception {
        start(context);
        JSONObject body = new JSONObject()
            .put("model", "smollm2-135m-instruct")
            .put("messages", new JSONArray()
                .put(new JSONObject().put("role", "system").put("content", system))
                .put(new JSONObject().put("role", "user").put("content", prompt)))
            .put("temperature", 0.2)
            .put("max_tokens", 350);
        HttpURLConnection h = (HttpURLConnection) new URL(
            "http://127.0.0.1:" + PORT + "/v1/chat/completions").openConnection();
        h.setRequestMethod("POST");
        h.setConnectTimeout(5000);
        h.setReadTimeout(90000);
        h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/json");
        try (OutputStream out = h.getOutputStream()) {
            out.write(body.toString().getBytes("UTF-8"));
        }
        int status = h.getResponseCode();
        InputStream stream = status < 400 ? h.getInputStream() : h.getErrorStream();
        String response = "";
        if (stream != null) try (java.util.Scanner sc = new java.util.Scanner(stream, "UTF-8")) {
            response = sc.useDelimiter("\\A").hasNext() ? sc.next() : "";
        }
        if (status < 200 || status >= 300)
            throw new IOException("Local model HTTP " + status + ": " + response);
        JSONArray choices = new JSONObject(response).getJSONArray("choices");
        if (choices.length() == 0) throw new IOException("Local model returned no response");
        String answer = choices.getJSONObject(0).getJSONObject("message").optString("content", "").trim();
        if (answer.isEmpty()) throw new IOException("Local model returned an empty answer");
        return answer;
    }

    private static synchronized void start(Context context) throws Exception {
        if (server != null && server.isAlive() && healthy()) return;
        if (server != null) server.destroyForcibly();
        File model = new File(context.getFilesDir(), "smollm2-135m-q3ks.gguf");
        if (!model.exists() || model.length() != 88202080L || !MODEL_SHA.equals(sha256(model))) {
            File temp = new File(context.getFilesDir(), "smollm2-model.tmp");
            try (InputStream in = context.getAssets().open("model.gguf");
                 FileOutputStream out = new FileOutputStream(temp)) {
                byte[] b = new byte[1024 * 1024];
                for (int n; (n = in.read(b)) != -1; ) out.write(b, 0, n);
            }
            if (temp.length() != 88202080L || !MODEL_SHA.equals(sha256(temp))) {
                temp.delete();
                throw new IOException("Bundled local model failed integrity verification");
            }
            if (model.exists()) model.delete();
            if (!temp.renameTo(model)) throw new IOException("Could not install local model");
        }
        File binary = new File(context.getApplicationInfo().nativeLibraryDir, "libllama_server.so");
        if (!binary.exists()) throw new IOException("Local inference engine is missing");
        binary.setExecutable(true, false);
        File log = new File(context.getFilesDir(), "local-model.log");
        server = new ProcessBuilder(binary.getAbsolutePath(),
            "--model", model.getAbsolutePath(),
            "--host", "127.0.0.1",
            "--port", String.valueOf(PORT),
            "--ctx-size", "1024",
            "--batch-size", "128",
            "--ubatch-size", "128",
            "--threads", "4",
            "--threads-batch", "4",
            "--parallel", "1",
            "--n-gpu-layers", "0")
            .redirectErrorStream(true).redirectOutput(log).start();
        long until = System.currentTimeMillis() + 90000;
        while (System.currentTimeMillis() < until) {
            if (!server.isAlive()) throw new IOException("Local inference engine stopped. " + tail(log));
            if (healthy()) return;
            Thread.sleep(500);
        }
        server.destroyForcibly();
        throw new IOException("Local model startup timed out. " + tail(log));
    }

    private static boolean healthy() {
        try {
            HttpURLConnection h = (HttpURLConnection) new URL("http://127.0.0.1:" + PORT + "/health").openConnection();
            h.setConnectTimeout(500);
            h.setReadTimeout(500);
            int code = h.getResponseCode();
            h.disconnect();
            return code == 200;
        } catch (Exception e) { return false; }
    }

    private static String sha256(File f) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[1024 * 1024];
            for (int n; (n = in.read(b)) != -1; ) d.update(b, 0, n);
        }
        StringBuilder s = new StringBuilder();
        for (byte x : d.digest()) s.append(String.format("%02x", x & 255));
        return s.toString();
    }

    private static String tail(File f) {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            long n = Math.max(0, r.length() - 3000);
            r.seek(n);
            byte[] b = new byte[(int)(r.length() - n)];
            r.readFully(b);
            return new String(b, "UTF-8");
        } catch (Exception e) { return "No engine log"; }
    }

    static synchronized void stop() {
        if (server != null) { server.destroy(); server = null; }
    }
}
