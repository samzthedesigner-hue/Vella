package com.luminalabs.Vella;
class Registry {
    static String describe(String name) {
        switch (name) {
            case "model": return "Groq is the primary reasoning provider. If unavailable, Vella can use the bundled CPU-only SmolLM2 model; offline mode always stays on-device.";
            case "generate": return "Creates keys locally. No internet.";
            case "providers": return "Opens provider sites and saves keys. Internet. You sign in.";
            case "web": return "Search, fetch and official docs. Internet. Model use needs approval.";
            case "api": return "REST and OpenAPI. Internet. Saved keys need approval and unlock.";
            case "mcp": return "Remote MCP tools. Internet. Calls need approval.";
            case "command": return "Shell in an isolated process. No app files or network.";
            case "plugin": return "Signed plugins in an isolated process. Compute only.";
            case "browser": return "Guided page actions. Internet. Each model step needs approval.";
            default: return "No description";
        }
    }
}

