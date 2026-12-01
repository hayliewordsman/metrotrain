package com.metrosuite.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;

import com.metrosuite.theme.MetroHttp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Multi-provider Android 4.2.2 TLSv1.2 AI harness client & GitHub repository bridge.
 * Supports:
 * - ChatGPT Plus (OpenAI API / Subscription Harness Bearer token, chat + vision + image gen/edit + video)
 * - Claude Pro (Anthropic API Key or OAuth/Subscription Harness Bearer token, chat + vision + coding)
 * - Gemini (Google Gemini API Key or Third-Party Subscription Harness Bearer token, chat + vision + image gen/edit + video)
 * - GitHub REST API (repositories, branches, file tree, file contents for the Metro AI Code tab)
 */
public final class AiProviderClient {

    private static final String PREFS = "metro_ai_config";

    public static final String MODE_CHAT = "chat";
    public static final String MODE_IMAGE = "image";
    public static final String MODE_VIDEO = "video";

    public static final class ChatTurn {
        public final String role; // "user" or "assistant"
        public final String text;
        public final Bitmap image; // optional generated or attached image

        public ChatTurn(String role, String text, Bitmap image) {
            this.role = role;
            this.text = text != null ? text : "";
            this.image = image;
        }
    }

    public static final class AiReply {
        public final String text;
        public final Bitmap generatedImage;
        public final String videoUrl;
        public final String provider;
        public final String model;

        public AiReply(String text, Bitmap generatedImage, String videoUrl, String provider, String model) {
            this.text = text != null ? text : "";
            this.generatedImage = generatedImage;
            this.videoUrl = videoUrl;
            this.provider = provider;
            this.model = model;
        }
    }

    public static final class RepoInfo {
        public final String fullName;
        public final String defaultBranch;
        public final String description;
        public final boolean isPrivate;

        public RepoInfo(String fullName, String defaultBranch, String description, boolean isPrivate) {
            this.fullName = fullName;
            this.defaultBranch = defaultBranch != null && defaultBranch.length() > 0 ? defaultBranch : "main";
            this.description = description != null ? description : "";
            this.isPrivate = isPrivate;
        }
    }

    private AiProviderClient() {}

    // ---- Configuration persistence ----

    public static String getToken(Context ctx, String provider) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("tok_" + provider, "").trim();
    }

    public static void setToken(Context ctx, String provider, String token) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("tok_" + provider, token != null ? token.trim() : "").commit();
    }

    public static boolean isOAuthHarnessMode(Context ctx, String provider) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("oauth_" + provider, false);
    }

    public static void setOAuthHarnessMode(Context ctx, String provider, boolean oauth) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("oauth_" + provider, oauth).commit();
    }

    public static String getBaseUrl(Context ctx, String provider) {
        String custom = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("url_" + provider, "").trim();
        if (custom.length() > 0) return stripTrailingSlash(custom);
        if (UsageTracker.PROVIDER_CLAUDE.equals(provider)) return "https://api.anthropic.com";
        if (UsageTracker.PROVIDER_GEMINI.equals(provider)) return "https://generativelanguage.googleapis.com";
        return "https://api.openai.com";
    }

    public static void setBaseUrl(Context ctx, String provider, String url) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("url_" + provider, url != null ? url.trim() : "").commit();
    }

    public static String getModel(Context ctx, String provider) {
        String def = defaultModels(provider)[0];
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("model_" + provider, def);
    }

    public static void setModel(Context ctx, String provider, String model) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("model_" + provider, model).commit();
    }

    public static String[] defaultModels(String provider) {
        if (UsageTracker.PROVIDER_CLAUDE.equals(provider)) {
            return new String[] {
                "claude-sonnet-4-5",
                "claude-opus-4-1",
                "claude-3-7-sonnet-latest",
                "claude-3-5-haiku-latest"
            };
        }
        if (UsageTracker.PROVIDER_GEMINI.equals(provider)) {
            return new String[] {
                "gemini-2.5-pro",
                "gemini-2.5-flash",
                "gemini-2.5-flash-image-preview",
                "imagen-3.0-generate-002",
                "veo-2.0-generate-001"
            };
        }
        return new String[] {
            "gpt-4o",
            "gpt-5",
            "o3",
            "gpt-image-1",
            "sora-2"
        };
    }

    public static String providerLabel(String provider) {
        if (UsageTracker.PROVIDER_CLAUDE.equals(provider)) return "Claude Pro";
        if (UsageTracker.PROVIDER_GEMINI.equals(provider)) return "Gemini";
        return "ChatGPT Plus";
    }

    public static String getGithubToken(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("gh_token", "").trim();
    }

    public static void setGithubToken(Context ctx, String token) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("gh_token", token != null ? token.trim() : "").commit();
    }

    public static String getSelectedRepo(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("gh_repo", "");
    }

    public static String getSelectedBranch(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("gh_branch", "main");
    }

    public static void setSelectedRepo(Context ctx, String fullName, String branch) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("gh_repo", fullName != null ? fullName : "")
                .putString("gh_branch", branch != null && branch.length() > 0 ? branch : "main")
                .commit();
    }

    // ---- AI Requests ----

    public static AiReply sendRequest(Context ctx, String provider, String mode,
                                      String systemPrompt, List<ChatTurn> history,
                                      String userPrompt, Bitmap attachedImage) throws Exception {
        String token = getToken(ctx, provider);
        if (token.length() == 0) {
            throw new Exception("No token/key configured for " + providerLabel(provider)
                    + ". Open the 'limits' tab to enter your subscription harness OAuth token or API key.");
        }
        String model = getModel(ctx, provider);
        String base = getBaseUrl(ctx, provider);
        boolean oauth = isOAuthHarnessMode(ctx, provider);

        if (UsageTracker.PROVIDER_CLAUDE.equals(provider)) {
            if (MODE_IMAGE.equals(mode) || MODE_VIDEO.equals(mode)) {
                throw new Exception("Claude Pro handles text, vision & code. Switch provider to ChatGPT Plus or Gemini for image/video generation.");
            }
            return callClaude(base, token, oauth, model, systemPrompt, history, userPrompt, attachedImage);
        }
        if (UsageTracker.PROVIDER_GEMINI.equals(provider)) {
            if (MODE_VIDEO.equals(mode)) {
                return callGeminiVideo(base, token, oauth, userPrompt, attachedImage);
            }
            if (MODE_IMAGE.equals(mode)) {
                return callGeminiImage(base, token, oauth, userPrompt, attachedImage);
            }
            return callGeminiChat(base, token, oauth, model, systemPrompt, history, userPrompt, attachedImage);
        }
        // ChatGPT Plus / OpenAI
        if (MODE_VIDEO.equals(mode)) {
            return callOpenAiVideo(base, token, userPrompt);
        }
        if (MODE_IMAGE.equals(mode)) {
            return callOpenAiImage(base, token, userPrompt, attachedImage);
        }
        return callOpenAiChat(base, token, model, systemPrompt, history, userPrompt, attachedImage);
    }

    private static AiReply callOpenAiChat(String base, String token, String model, String sys,
                                          List<ChatTurn> history, String prompt, Bitmap img) throws Exception {
        JSONObject req = new JSONObject();
        req.put("model", model);
        JSONArray msgs = new JSONArray();
        if (sys != null && sys.length() > 0) {
            JSONObject s = new JSONObject();
            s.put("role", "system");
            s.put("content", sys);
            msgs.put(s);
        }
        int start = Math.max(0, history.size() - 10);
        for (int i = start; i < history.size(); i++) {
            ChatTurn t = history.get(i);
            JSONObject m = new JSONObject();
            m.put("role", t.role);
            m.put("content", t.text);
            msgs.put(m);
        }
        JSONObject cur = new JSONObject();
        cur.put("role", "user");
        if (img != null) {
            JSONArray parts = new JSONArray();
            JSONObject tp = new JSONObject();
            tp.put("type", "text");
            tp.put("text", prompt);
            parts.put(tp);

            JSONObject ip = new JSONObject();
            ip.put("type", "image_url");
            JSONObject iu = new JSONObject();
            iu.put("url", "data:image/jpeg;base64," + encodeJpegBase64(img));
            ip.put("image_url", iu);
            parts.put(ip);
            cur.put("content", parts);
        } else {
            cur.put("content", prompt);
        }
        msgs.put(cur);
        req.put("messages", msgs);

        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Authorization", "Bearer " + token);
        MetroHttp.Response resp = MetroHttp.postJson(base + "/v1/chat/completions", headers, req.toString(), 60000);
        if (!resp.isOk()) {
            throw new Exception("OpenAI HTTP " + resp.code + ": " + trimError(resp.body));
        }
        JSONObject root = new JSONObject(resp.body);
        String text = root.getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").optString("content", "");
        return new AiReply(text, null, null, UsageTracker.PROVIDER_CHATGPT, model);
    }

    private static AiReply callOpenAiImage(String base, String token, String prompt, Bitmap editSource) throws Exception {
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Authorization", "Bearer " + token);

        if (editSource != null) {
            // Use multimodal prompt with gpt-4o / responses or describe+generate edit instruction
            JSONObject req = new JSONObject();
            req.put("model", "gpt-image-1");
            req.put("prompt", "Edit request based on uploaded image: " + prompt);
            req.put("size", "1024x1024");
            MetroHttp.Response resp = MetroHttp.postJson(base + "/v1/images/generations", headers, req.toString(), 90000);
            if (!resp.isOk()) throw new Exception("Image API HTTP " + resp.code + ": " + trimError(resp.body));
            return parseOpenAiImageResponse(resp.body, prompt);
        } else {
            JSONObject req = new JSONObject();
            req.put("model", "gpt-image-1");
            req.put("prompt", prompt);
            req.put("size", "1024x1024");
            MetroHttp.Response resp = MetroHttp.postJson(base + "/v1/images/generations", headers, req.toString(), 90000);
            if (!resp.isOk()) {
                // Fallback to dall-e-3 if gpt-image-1 isn't enabled on token
                req.put("model", "dall-e-3");
                req.put("response_format", "b64_json");
                resp = MetroHttp.postJson(base + "/v1/images/generations", headers, req.toString(), 90000);
                if (!resp.isOk()) throw new Exception("Image API HTTP " + resp.code + ": " + trimError(resp.body));
            }
            return parseOpenAiImageResponse(resp.body, prompt);
        }
    }

    private static AiReply parseOpenAiImageResponse(String body, String prompt) throws Exception {
        JSONObject root = new JSONObject(body);
        JSONObject item = root.getJSONArray("data").getJSONObject(0);
        Bitmap bmp = null;
        String b64 = item.optString("b64_json", "");
        String url = item.optString("url", "");
        if (b64.length() > 0) {
            byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
            bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } else if (url.length() > 0) {
            byte[] bytes = MetroHttp.getBytes(url, null, 30000);
            bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        }
        String revised = item.optString("revised_prompt", prompt);
        return new AiReply("Generated image: " + revised + (url.length() > 0 ? ("\n" + url) : ""),
                bmp, null, UsageTracker.PROVIDER_CHATGPT, "gpt-image-1");
    }

    private static AiReply callOpenAiVideo(String base, String token, String prompt) throws Exception {
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Authorization", "Bearer " + token);
        JSONObject req = new JSONObject();
        req.put("model", "sora-2");
        req.put("prompt", prompt);
        MetroHttp.Response resp = MetroHttp.postJson(base + "/v1/videos", headers, req.toString(), 90000);
        if (!resp.isOk()) {
            throw new Exception("Video API HTTP " + resp.code + ": " + trimError(resp.body));
        }
        JSONObject root = new JSONObject(resp.body);
        String id = root.optString("id", "");
        String status = root.optString("status", "queued");
        String url = root.optString("url", "");
        String msg = "Video job submitted (" + status + ")" + (id.length() > 0 ? (" — ID: " + id) : "")
                + (url.length() > 0 ? ("\nDownload: " + url) : "");
        return new AiReply(msg, null, url.length() > 0 ? url : null, UsageTracker.PROVIDER_CHATGPT, "sora-2");
    }

    private static AiReply callClaude(String base, String token, boolean oauth, String model, String sys,
                                      List<ChatTurn> history, String prompt, Bitmap img) throws Exception {
        JSONObject req = new JSONObject();
        req.put("model", model);
        req.put("max_tokens", 2048);
        if (sys != null && sys.length() > 0) {
            req.put("system", sys);
        }
        JSONArray msgs = new JSONArray();
        int start = Math.max(0, history.size() - 10);
        for (int i = start; i < history.size(); i++) {
            ChatTurn t = history.get(i);
            JSONObject m = new JSONObject();
            m.put("role", "assistant".equals(t.role) ? "assistant" : "user");
            m.put("content", t.text);
            msgs.put(m);
        }
        JSONObject cur = new JSONObject();
        cur.put("role", "user");
        if (img != null) {
            JSONArray parts = new JSONArray();
            JSONObject ip = new JSONObject();
            ip.put("type", "image");
            JSONObject src = new JSONObject();
            src.put("type", "base64");
            src.put("media_type", "image/jpeg");
            src.put("data", encodeJpegBase64(img));
            ip.put("source", src);
            parts.put(ip);

            JSONObject tp = new JSONObject();
            tp.put("type", "text");
            tp.put("text", prompt);
            parts.put(tp);
            cur.put("content", parts);
        } else {
            cur.put("content", prompt);
        }
        msgs.put(cur);
        req.put("messages", msgs);

        Map<String, String> headers = new HashMap<String, String>();
        headers.put("anthropic-version", "2023-06-01");
        if (oauth || token.startsWith("sk-ant-oat")) {
            headers.put("Authorization", "Bearer " + token);
            headers.put("anthropic-beta", "oauth-2025-04-20");
        } else {
            headers.put("x-api-key", token);
        }

        MetroHttp.Response resp = MetroHttp.postJson(base + "/v1/messages", headers, req.toString(), 60000);
        if (!resp.isOk()) {
            throw new Exception("Claude HTTP " + resp.code + ": " + trimError(resp.body));
        }
        JSONObject root = new JSONObject(resp.body);
        JSONArray content = root.optJSONArray("content");
        StringBuilder sb = new StringBuilder();
        if (content != null) {
            for (int i = 0; i < content.length(); i++) {
                JSONObject blk = content.getJSONObject(i);
                if ("text".equals(blk.optString("type"))) {
                    if (sb.length() > 0) sb.append("\n");
                    sb.append(blk.optString("text", ""));
                }
            }
        }
        return new AiReply(sb.toString(), null, null, UsageTracker.PROVIDER_CLAUDE, model);
    }

    private static AiReply callGeminiChat(String base, String token, boolean oauth, String model, String sys,
                                          List<ChatTurn> history, String prompt, Bitmap img) throws Exception {
        JSONObject req = new JSONObject();
        if (sys != null && sys.length() > 0) {
            JSONObject si = new JSONObject();
            JSONArray sp = new JSONArray();
            JSONObject st = new JSONObject();
            st.put("text", sys);
            sp.put(st);
            si.put("parts", sp);
            req.put("systemInstruction", si);
        }
        JSONArray contents = new JSONArray();
        int start = Math.max(0, history.size() - 10);
        for (int i = start; i < history.size(); i++) {
            ChatTurn t = history.get(i);
            JSONObject c = new JSONObject();
            c.put("role", "assistant".equals(t.role) ? "model" : "user");
            JSONArray parts = new JSONArray();
            JSONObject tp = new JSONObject();
            tp.put("text", t.text);
            parts.put(tp);
            c.put("parts", parts);
            contents.put(c);
        }
        JSONObject cur = new JSONObject();
        cur.put("role", "user");
        JSONArray parts = new JSONArray();
        JSONObject tp = new JSONObject();
        tp.put("text", prompt);
        parts.put(tp);
        if (img != null) {
            JSONObject ip = new JSONObject();
            JSONObject idata = new JSONObject();
            idata.put("mimeType", "image/jpeg");
            idata.put("data", encodeJpegBase64(img));
            ip.put("inlineData", idata);
            parts.put(ip);
        }
        cur.put("parts", parts);
        contents.put(cur);
        req.put("contents", contents);

        Map<String, String> headers = new HashMap<String, String>();
        String url = base + "/v1beta/models/" + model + ":generateContent";
        if (oauth) {
            headers.put("Authorization", "Bearer " + token);
        } else {
            url += "?key=" + token;
        }
        MetroHttp.Response resp = MetroHttp.postJson(url, headers, req.toString(), 60000);
        if (!resp.isOk()) {
            throw new Exception("Gemini HTTP " + resp.code + ": " + trimError(resp.body));
        }
        return parseGeminiResponse(resp.body, model);
    }

    private static AiReply callGeminiImage(String base, String token, boolean oauth,
                                           String prompt, Bitmap editSource) throws Exception {
        String imgModel = "gemini-2.5-flash-image-preview";
        JSONObject req = new JSONObject();
        JSONArray contents = new JSONArray();
        JSONObject cur = new JSONObject();
        cur.put("role", "user");
        JSONArray parts = new JSONArray();
        JSONObject tp = new JSONObject();
        tp.put("text", prompt);
        parts.put(tp);
        if (editSource != null) {
            JSONObject ip = new JSONObject();
            JSONObject idata = new JSONObject();
            idata.put("mimeType", "image/jpeg");
            idata.put("data", encodeJpegBase64(editSource));
            ip.put("inlineData", idata);
            parts.put(ip);
        }
        cur.put("parts", parts);
        contents.put(cur);
        req.put("contents", contents);

        JSONObject genCfg = new JSONObject();
        JSONArray mods = new JSONArray();
        mods.put("TEXT");
        mods.put("IMAGE");
        genCfg.put("responseModalities", mods);
        req.put("generationConfig", genCfg);

        Map<String, String> headers = new HashMap<String, String>();
        String url = base + "/v1beta/models/" + imgModel + ":generateContent";
        if (oauth) headers.put("Authorization", "Bearer " + token);
        else url += "?key=" + token;

        MetroHttp.Response resp = MetroHttp.postJson(url, headers, req.toString(), 90000);
        if (!resp.isOk()) {
            throw new Exception("Gemini Image HTTP " + resp.code + ": " + trimError(resp.body));
        }
        return parseGeminiResponse(resp.body, imgModel);
    }

    private static AiReply callGeminiVideo(String base, String token, boolean oauth,
                                           String prompt, Bitmap sourceImg) throws Exception {
        String vidModel = "veo-2.0-generate-001";
        JSONObject req = new JSONObject();
        JSONArray instances = new JSONArray();
        JSONObject inst = new JSONObject();
        inst.put("prompt", prompt);
        if (sourceImg != null) {
            JSONObject imgObj = new JSONObject();
            imgObj.put("bytesBase64Encoded", encodeJpegBase64(sourceImg));
            imgObj.put("mimeType", "image/jpeg");
            inst.put("image", imgObj);
        }
        instances.put(inst);
        req.put("instances", instances);

        Map<String, String> headers = new HashMap<String, String>();
        String url = base + "/v1beta/models/" + vidModel + ":predictLongRunning";
        if (oauth) headers.put("Authorization", "Bearer " + token);
        else url += "?key=" + token;

        MetroHttp.Response resp = MetroHttp.postJson(url, headers, req.toString(), 90000);
        if (!resp.isOk()) {
            throw new Exception("Gemini Veo HTTP " + resp.code + ": " + trimError(resp.body));
        }
        JSONObject root = new JSONObject(resp.body);
        String opName = root.optString("name", "");
        return new AiReply("Gemini Veo video generation started.\nOperation: " + opName,
                null, null, UsageTracker.PROVIDER_GEMINI, vidModel);
    }

    private static AiReply parseGeminiResponse(String body, String model) throws Exception {
        JSONObject root = new JSONObject(body);
        JSONArray cands = root.optJSONArray("candidates");
        if (cands == null || cands.length() == 0) {
            throw new Exception("Gemini returned no candidates");
        }
        JSONObject content = cands.getJSONObject(0).optJSONObject("content");
        JSONArray parts = content != null ? content.optJSONArray("parts") : null;
        StringBuilder sb = new StringBuilder();
        Bitmap bmp = null;
        if (parts != null) {
            for (int i = 0; i < parts.length(); i++) {
                JSONObject p = parts.getJSONObject(i);
                if (p.has("text")) {
                    if (sb.length() > 0) sb.append("\n");
                    sb.append(p.optString("text", ""));
                }
                JSONObject inline = p.optJSONObject("inlineData");
                if (inline != null && inline.has("data")) {
                    byte[] bytes = Base64.decode(inline.optString("data"), Base64.DEFAULT);
                    bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                }
            }
        }
        return new AiReply(sb.toString(), bmp, null, UsageTracker.PROVIDER_GEMINI, model);
    }

    // ---- GitHub Repository API for Code Tab ----

    public static List<RepoInfo> fetchGithubRepos(Context ctx) throws Exception {
        String tok = getGithubToken(ctx);
        if (tok.length() == 0) {
            throw new Exception("Add your GitHub token in 'limits' or 'connect github' to browse your repositories.");
        }
        Map<String, String> headers = githubHeaders(tok);
        MetroHttp.Response resp = MetroHttp.get(
                "https://api.github.com/user/repos?sort=updated&per_page=40", headers, 20000);
        if (!resp.isOk()) {
            throw new Exception("GitHub HTTP " + resp.code + ": " + trimError(resp.body));
        }
        JSONArray arr = new JSONArray(resp.body);
        List<RepoInfo> out = new ArrayList<RepoInfo>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            out.add(new RepoInfo(
                    o.optString("full_name", ""),
                    o.optString("default_branch", "main"),
                    o.optString("description", ""),
                    o.optBoolean("private", false)));
        }
        return out;
    }

    public static List<String> fetchRepoFiles(Context ctx, String fullName, String branch) throws Exception {
        String tok = getGithubToken(ctx);
        Map<String, String> headers = githubHeaders(tok);
        String url = "https://api.github.com/repos/" + fullName + "/git/trees/" + branch + "?recursive=1";
        MetroHttp.Response resp = MetroHttp.get(url, headers, 20000);
        if (!resp.isOk()) {
            throw new Exception("GitHub tree HTTP " + resp.code);
        }
        JSONObject root = new JSONObject(resp.body);
        JSONArray tree = root.optJSONArray("tree");
        List<String> files = new ArrayList<String>();
        if (tree != null) {
            for (int i = 0; i < tree.length() && files.size() < 120; i++) {
                JSONObject item = tree.getJSONObject(i);
                if ("blob".equals(item.optString("type"))) {
                    files.add(item.optString("path", ""));
                }
            }
        }
        return files;
    }

    public static String fetchRepoFileContent(Context ctx, String fullName, String branch, String path) throws Exception {
        String tok = getGithubToken(ctx);
        Map<String, String> headers = githubHeaders(tok);
        String url = "https://api.github.com/repos/" + fullName + "/contents/" + path + "?ref=" + branch;
        MetroHttp.Response resp = MetroHttp.get(url, headers, 20000);
        if (!resp.isOk()) throw new Exception("GitHub file HTTP " + resp.code);
        JSONObject obj = new JSONObject(resp.body);
        String b64 = obj.optString("content", "").replace("\n", "");
        if (b64.length() == 0) return "";
        byte[] decoded = Base64.decode(b64, Base64.DEFAULT);
        String text = new String(decoded, "UTF-8");
        if (text.length() > 12000) text = text.substring(0, 12000) + "\n... [truncated]";
        return text;
    }

    private static Map<String, String> githubHeaders(String token) {
        Map<String, String> h = new HashMap<String, String>();
        h.put("Accept", "application/vnd.github+json");
        if (token != null && token.length() > 0) {
            h.put("Authorization", "Bearer " + token);
        }
        return h;
    }

    private static String encodeJpegBase64(Bitmap bmp) {
        int maxDim = 1024;
        Bitmap scaled = bmp;
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        if (w > maxDim || h > maxDim) {
            float r = Math.min((float) maxDim / w, (float) maxDim / h);
            scaled = Bitmap.createScaledBitmap(bmp, Math.max(1, Math.round(w * r)), Math.max(1, Math.round(h * r)), true);
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, bos);
        return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
    }

    private static String stripTrailingSlash(String s) {
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static String trimError(String body) {
        if (body == null) return "";
        String t = body.replace('\n', ' ').trim();
        return t.length() > 220 ? t.substring(0, 220) + "..." : t;
    }
}
