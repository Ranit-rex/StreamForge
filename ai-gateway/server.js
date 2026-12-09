import http from "node:http";
import { URL } from "node:url";

const PORT = Number(process.env.PORT || 10000);
const ACCESS_TOKEN = String(process.env.AI_LAB_ACCESS_TOKEN || "");
const MAX_BODY = 8 * 1024 * 1024;
const PROVIDERS = {
  openai: { label: "OpenAI", base: "https://api.openai.com/v1", kind: "openai" },
  openrouter: { label: "OpenRouter", base: "https://openrouter.ai/api/v1", kind: "openai" },
  gemini: { label: "Google Gemini", base: "https://generativelanguage.googleapis.com/v1beta", kind: "gemini" },
  groq: { label: "Groq", base: "https://api.groq.com/openai/v1", kind: "openai" },
  anthropic: { label: "Anthropic Claude", base: "https://api.anthropic.com/v1", kind: "anthropic" },
  fireworks: { label: "Fireworks AI", base: "https://api.fireworks.ai/inference/v1", kind: "openai" },
  huggingface: { label: "Hugging Face", base: "https://router.huggingface.co/v1", kind: "openai" },
  cerebras: { label: "Cerebras", base: "https://api.cerebras.ai/v1", kind: "openai" }
};
const send = (res, status, data) => {
  res.writeHead(status, { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", "access-control-allow-origin": "*", "access-control-allow-methods": "GET,POST,OPTIONS", "access-control-allow-headers": "content-type,authorization,x-provider-key" });
  res.end(JSON.stringify(data));
};
async function body(req) {
  let raw = "";
  for await (const part of req) { raw += part; if (raw.length > MAX_BODY) throw new Error("Request body is too large."); }
  return raw ? JSON.parse(raw) : {};
}
function authorized(req) {
  if (!ACCESS_TOKEN) return false;
  const supplied = String(req.headers.authorization || "").replace(/^Bearer\s+/i, "");
  const a = Buffer.from(supplied), b = Buffer.from(ACCESS_TOKEN);
  return a.length === b.length && a.length > 0 && a.equals(b);
}
function providerFor(id) {
  const p = PROVIDERS[String(id || "").toLowerCase()];
  if (!p) throw new Error("Unsupported provider.");
  return p;
}
async function requestJson(url, options) {
  const response = await fetch(url, { ...options, signal: AbortSignal.timeout(90000) });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    const message = data?.error?.message || data?.message || "Provider request failed.";
    const error = new Error(message); error.status = response.status; throw error;
  }
  return data;
}
const server = http.createServer(async (req, res) => {
  if (req.method === "OPTIONS") return send(res, 204, {});
  const url = new URL(req.url || "/", "http://localhost");
  if (req.method === "GET" && url.pathname === "/health") return send(res, 200, { ok: true, service: "castdoo-ai-gateway", accessConfigured: Boolean(ACCESS_TOKEN), providers: Object.keys(PROVIDERS).length });
  if (!url.pathname.startsWith("/api/")) return send(res, 404, { error: "Not found." });
  if (!authorized(req)) return send(res, ACCESS_TOKEN ? 401 : 503, { error: ACCESS_TOKEN ? "Private AI Lab access required." : "AI Lab access token is not configured on the server." });
  try {
    if (req.method === "GET" && url.pathname === "/api/providers") {
      return send(res, 200, { providers: Object.entries(PROVIDERS).map(([id, p]) => ({ id, name: p.label, capabilities: ["models", "chat", ...(id === "openai" || id === "gemini" ? ["image-generation"] : [])] })) });
    }
    if (req.method !== "POST") return send(res, 405, { error: "Method not allowed." });
    const input = await body(req);
    const provider = providerFor(input.provider);
    const key = String(req.headers["x-provider-key"] || "").trim();
    if (!key) return send(res, 400, { error: "Add the provider API key for this test." });

    if (url.pathname === "/api/models") {
      let data;
      if (provider.kind === "gemini") {
        data = await requestJson(provider.base + "/models", { headers: { "x-goog-api-key": key } });
        return send(res, 200, { models: (data.models || []).map(m => ({ id: m.name, name: m.displayName || m.name })).filter(m => m.id) });
      }
      const headers = provider.kind === "anthropic"
        ? { "x-api-key": key, "anthropic-version": "2023-06-01" }
        : { authorization: "Bearer " + key };
      if (provider.kind === "anthropic") {
        return send(res, 200, { models: [{ id: "claude-sonnet-4-5", name: "Claude Sonnet 4.5" }, { id: "claude-haiku-4-5", name: "Claude Haiku 4.5" }, { id: "claude-opus-4-5", name: "Claude Opus 4.5" }] });
      }
      data = await requestJson(provider.base + "/models", { headers });
      return send(res, 200, { models: (data.data || []).map(m => ({ id: m.id, name: m.name || m.id })).filter(m => m.id).sort((a,b) => a.name.localeCompare(b.name)) });
    }

    if (url.pathname === "/api/chat") {
      const model = String(input.model || "");
      const messages = Array.isArray(input.messages) ? input.messages : [];
      if (!model || !messages.length) return send(res, 400, { error: "Choose a model and enter a message." });
      let endpoint, headers, payload;
      if (provider.kind === "gemini") {
        endpoint = provider.base + "/" + model + ":generateContent";
        headers = { "x-goog-api-key": key, "content-type": "application/json" };
        payload = { contents: messages.filter(m => m.role !== "system").map(m => ({ role: m.role === "assistant" ? "model" : "user", parts: [{ text: String(m.content || "") }] })) };
        const sys = messages.find(m => m.role === "system");
        if (sys) payload.systemInstruction = { parts: [{ text: String(sys.content || "") }] };
      } else if (provider.kind === "anthropic") {
        endpoint = provider.base + "/messages";
        headers = { "x-api-key": key, "anthropic-version": "2023-06-01", "content-type": "application/json" };
        const sys = messages.find(m => m.role === "system");
        payload = { model, max_tokens: 2048, ...(sys ? { system: String(sys.content || "") } : {}), messages: messages.filter(m => m.role !== "system").map(m => ({ role: m.role, content: String(m.content || "") })) };
      } else {
        endpoint = provider.base + "/chat/completions";
        headers = { authorization: "Bearer " + key, "content-type": "application/json" };
        payload = { model, messages, temperature: 0.7 };
      }
      const data = await requestJson(endpoint, { method: "POST", headers, body: JSON.stringify(payload) });
      const text = provider.kind === "gemini" ? data.candidates?.[0]?.content?.parts?.map(p => p.text || "").join("\n") : provider.kind === "anthropic" ? data.content?.map(p => p.text || "").join("\n") : data.choices?.[0]?.message?.content;
      return send(res, 200, { text: text || "The provider returned an empty response.", usage: data.usage || null, model });
    }

    if (url.pathname === "/api/image") {
      const prompt = String(input.prompt || "").trim();
      const width = Math.max(256, Math.min(4096, Number(input.width) || 1024));
      const height = Math.max(256, Math.min(4096, Number(input.height) || 1024));
      if (!prompt) return send(res, 400, { error: "Enter an image prompt." });
      if (input.provider === "openai") {
        const size = width === height ? "1024x1024" : width > height ? "1536x1024" : "1024x1536";
        const data = await requestJson("https://api.openai.com/v1/images/generations", { method: "POST", headers: { authorization: "Bearer " + key, "content-type": "application/json" }, body: JSON.stringify({ model: input.model || "gpt-image-1", prompt, size, quality: input.quality || "medium", n: 1 }) });
        return send(res, 200, { images: (data.data || []).map(x => ({ url: x.url || null, b64_json: x.b64_json || null, revised_prompt: x.revised_prompt || null })), note: "Requested dimensions were mapped to the closest supported aspect ratio. Exact pixel dimensions depend on the selected model." });
      }
      if (input.provider === "gemini") {
        const model = String(input.model || "gemini-2.5-flash-image");
        const data = await requestJson(provider.base + "/" + model + ":generateContent", { method: "POST", headers: { "x-goog-api-key": key, "content-type": "application/json" }, body: JSON.stringify({ contents: [{ parts: [{ text: prompt }] }], generationConfig: { responseModalities: ["TEXT", "IMAGE"], imageConfig: { aspectRatio: width === height ? "1:1" : width > height ? "16:9" : "9:16" } } }) });
        const parts = data.candidates?.[0]?.content?.parts || [];
        return send(res, 200, { images: parts.filter(p => p.inlineData?.data).map(p => ({ mimeType: p.inlineData.mimeType, b64_json: p.inlineData.data })), text: parts.filter(p => p.text).map(p => p.text).join("\n"), note: "Requested dimensions were mapped to the closest supported aspect ratio." });
      }
      return send(res, 400, { error: "Image generation is currently enabled for OpenAI and Gemini in this first test build." });
    }
    return send(res, 404, { error: "Unknown AI endpoint." });
  } catch (error) {
    return send(res, Number(error.status) || 502, { error: error.message || "AI provider request failed." });
  }
});
server.listen(PORT, "0.0.0.0", () => console.log("CastDoo AI Gateway listening on " + PORT));
