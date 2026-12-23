package com.luminalabs.Vella;
import android.content.Context;
import org.json.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.UUID;

class Engine {
    private static Process proc;
    private static int port;
    private static final String TOKEN = UUID.randomUUID().toString();

    private static File model(Context c) throws Exception {
        File out = new File(c.getFilesDir(), BuildConfig.MODEL_SHA + ".gguf");
        if (out.exists()) return out;
        File part = new File(out.getPath() + ".part");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new DigestInputStream(c.getAssets().open("model.gguf"), md);
             OutputStream os = new FileOutputStream(part)) {
            byte[] b = new byte[1 << 20];
            for (int n; (n = in.read(b)) > 0; ) os.write(b, 0, n);
        }
        String hex = String.format("%064x", new java.math.BigInteger(1, md.digest()));
        if (!hex.equals(BuildConfig.MODEL_SHA) || !part.renameTo(out))
            throw new IOException("Model verification failed");
        return out;
    }
    private static synchronized void start(Context c) throws Exception {
        if (proc != null && proc.isAlive()) return;
        String path = model(c).getPath();
        try (ServerSocket s = new ServerSocket(0)) { port = s.getLocalPort(); }
        proc = new ProcessBuilder(c.getApplicationInfo().nativeLibraryDir + "/libllama_server.so",
                "-m", path, "-c", "2048", "-t", "4", "--parallel", "1",
                "--host", "127.0.0.1", "--port", "" + port, "--api-key", TOKEN)
            .redirectErrorStream(true)
            .redirectOutput(new File(c.getCacheDir(), "llama.log")).start();
        for (int i = 0; i < 240 && proc.isAlive(); i++) {
            try { if (open("/health").getResponseCode() == 200) return; }
            catch (IOException ignored) {}
            Thread.sleep(500);
        }
        proc.destroy();
        throw new IOException("Model did not start");
    }
    private static HttpURLConnection open(String path) throws IOException {
        return (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
    }
    static synchronized void stop() { if (proc != null) proc.destroy(); proc = null; }
    static String ask(Context c, String system, String text, boolean json) throws Exception {
        start(c);
        JSONObject body = new JSONObject().put("max_tokens", 300).put("messages", new JSONArray()
            .put(new JSONObject().put("role", "system").put("content", system))
            .put(new JSONObject().put("role", "user").put("content", text)));
        if (json) body.put("response_format", new JSONObject().put("type", "json_object"));
        HttpURLConnection h = open("/v1/chat/completions");
        h.setReadTimeout(300000);
        h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/json");
        h.setRequestProperty("Authorization", "Bearer " + TOKEN);
        try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); }
        try (java.util.Scanner s = new java.util.Scanner(h.getInputStream(), "UTF-8")) {
            return new JSONObject(s.useDelimiter("\\A").next()).getJSONArray("choices")
                .getJSONObject(0).getJSONObject("message").getString("content");
        }
    }
}

