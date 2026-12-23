package com.luminalabs.Vella;
import org.json.*;
import java.io.*;
import java.net.*;

class Mcp {
    private final String url;
    private String session;
    private int id;

    Mcp(String url) throws Exception {
        if (!url.startsWith("https://")) throw new Exception("HTTPS only");
        this.url = url;
        send("initialize", new JSONObject().put("protocolVersion", "2025-06-18")
            .put("capabilities", new JSONObject())
            .put("clientInfo", new JSONObject().put("name", "Vella").put("version", "0.3")), true);
        send("notifications/initialized", new JSONObject(), false);
    }
    JSONObject tools() throws Exception { return send("tools/list", new JSONObject(), true); }
    JSONObject call(String name, JSONObject args) throws Exception {
        return send("tools/call", new JSONObject().put("name", name).put("arguments", args), true);
    }
    private JSONObject send(String method, JSONObject params, boolean reply) throws Exception {
        JSONObject m = new JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params);
        if (reply) m.put("id", ++id);
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setInstanceFollowRedirects(false);
        h.setReadTimeout(60000);
        h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/json");
        h.setRequestProperty("Accept", "application/json, text/event-stream");
        h.setRequestProperty("MCP-Protocol-Version", "2025-06-18");
        if (session != null) h.setRequestProperty("Mcp-Session-Id", session);
        try (OutputStream o = h.getOutputStream()) { o.write(m.toString().getBytes("UTF-8")); }
        if (h.getResponseCode() >= 300) throw new Exception("MCP HTTP " + h.getResponseCode());
        if (session == null) session = h.getHeaderField("Mcp-Session-Id");
        if (!reply) return null;
        boolean sse = String.valueOf(h.getContentType()).startsWith("text/event-stream");
        StringBuilder all = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(h.getInputStream(), "UTF-8"))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (!sse) all.append(line);
                else if (line.startsWith("data:")) {
                    JSONObject o = new JSONObject(line.substring(5));
                    if (o.optInt("id") == id) return o;
                }
            }
        }
        return new JSONObject(all.toString());
    }
}

