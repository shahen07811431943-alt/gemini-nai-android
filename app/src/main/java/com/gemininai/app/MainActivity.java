package com.gemininai.app;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private WebView web;
    private SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xFFF8F7FC);
        getWindow().setNavigationBarColor(0xFFF8F7FC);
        getWindow().getDecorView().setSystemUiVisibility(
            android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR |
            android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        );
        prefs = getSharedPreferences("gemini_nai_settings", MODE_PRIVATE);
        web = new WebView(this);
        web.setBackgroundColor(0xFFF8F7FC);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnable(true);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Bridge(), "AndroidBridge");
        setContentView(web);
        web.loadUrl("file:///android_asset/chat.html");
    }

    private void js(String script) {
        runOnUiThread(() -> web.evaluateJavaScript(script, null));
    }

    private class Bridge {
        @NotificationInterface public void saveConfig(String apiKey, String model) {
            prefs.edit().putString("api_key", apiKey == null ? "" : apiKey.trim())
                .putString("model", model == null || model.trim().isEmpty() ? "gemini-2.5-flash" : model.trim())
                .apply();
        }

        @NotificationInterface public String loadConfig() {
            JSONObject o = new JSONObject();
            try {
                o.put("apiKey", prefs.getString("api_key", ""));
                o.put("model", prefs.getString("model", "gemini-2.5-flash"));
            } catch (Exception ignored) {}
            return o.toString();
        }

        @JavascriptInterface public void sendMessage(String requestId, String prompt) {
            final String id = requestId == null ? UUID.randomUUID().toString() : requestId;
            final String key = prefs.getString("api_key", "");
            final String model = prefs.getString("model", "gemini-2.5-flash");
            if (key.isEmpty()) {
                js("window.nativeResult(" + JSONObject.quote(id) + ",false," +
                    JSONObject.quote("أضف مفتاح Gemini API من الإعدادات أولاً.") + ")");
                return;
            }
            executor.execute(() -> callGemini(id, prompt, key, model));
        }
    }

    private void callGemini(String id, String prompt, String key, String model) {
        HttpURLConnection conn = null;
        try {
            js("window.nativeStatus(" + JSONObject.quote(id) + ",'processing')");
            String safeModel = model.replaceAll("[^A-Za-z0-9._-]", "");
            URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/" +
                safeModel + ":generateContent?key=" + java.net.URLEncoder.encode(key, "UTF-8"));
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(90000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");

            JSONObject part = new JSONObject().put("text", prompt);
            JSONArray parts = new JSONArray().put(part);
            JSONObject content = new JSONObject().put("parts", parts);
            JSONObject body = new JSONObject().put("contents", new JSONArray().put(content));
            body.put("generationConfig", new JSONObject().put("temperature", 0.7));

            try (OutputStream out = conn.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }

            int code = conn.getResponseCode();
            InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            StringBuilder raw = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) raw.append(line);
            }

            JSONObject response = new JSONObject(raw.toString());
            if (code < 200 || code >= 300) {
                String message = response.optJSONObject("error") != null
                    ? response.getJSONObject("error").optString("message", "HTTP " + code)
                    : "HTTP " + code;
                throw new Exception(message);
            }

            JSONArray candidates = response.optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) throw new Exception("لم يصل رد من النموذج.");
            JSONObject candidate = candidates.getJSONObject(0);
            JSONObject responseContent = candidate.optJSONObject("content");
            JSONArray responseParts = responseContent == null ? null : responseContent.optJSONArray("parts");
            StringBuilder answer = new StringBuilder();
            if (responseParts != null) {
                for (int i = 0; i < responseParts.length(); i++) {
                    answer.append(responseParts.getJSONObject(i).optString("text", ""));
                }
            }
            if (answer.length() == 0) throw new Exception("الرد لا يحتوي على نص قابل للعرض.");
            js("window.nativeResult(" + JSONObject.quote(id) + ",true," +
                JSONObject.quote(answer.toString()) + ")");
        } catch (Exception e) {
            String message = e.getMessage() == null ? "تعذر الاتصال بالخدمة." : e.getMessage();
            js("window.nativeResult(" + JSONObject.quote(id) + ",false," +
                JSONObject.quote(message) + ")");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        executor.shutdownNow();
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
