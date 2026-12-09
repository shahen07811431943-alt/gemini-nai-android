package com.gemininai.app;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final String MODEL = "gemini-2.5-flash";
    private static final String API_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/" + MODEL + ":generateContent";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private EditText apiKeyInput;
    private EditText questionInput;
    private Button sendButton;
    private TextView answerView;
    private TextView statusView;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.WHITE);
        getWindow().setNavigationBarColor(Color.WHITE);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR |
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        );
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        buildScreen();
    }

    private void buildScreen() {
        int pad = dp(18);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        page.setPadding(pad, pad, pad, pad);
        page.setBackgroundColor(Color.WHITE);

        TextView title = new TextView(this);
        title.setText("Gemini Flash 2.5");
        title.setTextColor(Color.rgb(35, 42, 65));
        title.setTextSize(23);
        title.setGravity(Gravity.RIGHT);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        page.addView(title, matchWrap());

        TextView keyLabel = label("مفتاح Gemini API");
        page.addView(keyLabel, topMargin(18));
        apiKeyInput = new EditText(this);
        apiKeyInput.setSingleLine(true);
        apiKeyInput.setTextDirection(View.TEXT_DIRECTION_LTR);
        apiKeyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        apiKeyInput.setHint("ألصق المفتاح هنا");
        apiKeyInput.setTextSize(15);
        apiKeyInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        apiKeyInput.setSaveEnabled(false);
        page.addView(apiKeyInput, matchWrap());

        page.addView(label("السؤال"), topMargin(14));
        questionInput = new EditText(this);
        questionInput.setGravity(Gravity.TOP | Gravity.RIGHT);
        questionInput.setTextDirection(View.TEXT_DIRECTION_RTL);
        questionInput.setInputType(InputType.TYPE_CLASS_TEXT |
                InputType.TYPE_TEXT_FLAG_MULTI_LINE |
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        questionInput.setMinLines(3);
        questionInput.setMaxLines(6);
        questionInput.setHint("اكتب سؤالك...");
        questionInput.setTextSize(16);
        questionInput.setPadding(dp(12), dp(12), dp(12), dp(12));
        questionInput.setSaveEnabled(false);
        page.addView(questionInput, matchWrap());

        sendButton = new Button(this);
        sendButton.setText("إرسال السؤال");
        sendButton.setAllCaps(false);
        sendButton.setTextSize(16);
        sendButton.setOnClickListener(v -> sendQuestion());
        page.addView(sendButton, topMargin(12));

        statusView = new TextView(this);
        statusView.setTextColor(Color.GRAY);
        statusView.setTextSize(13);
        statusView.setGravity(Gravity.RIGHT);
        page.addView(statusView, topMargin(8));

        TextView answerLabel = label("الرد");
        page.addView(answerLabel, topMargin(14));

        answerView = new TextView(this);
        answerView.setText("سيظهر رد النموذج هنا.");
        answerView.setTextColor(Color.rgb(30, 30, 30));
        answerView.setTextSize(16);
        answerView.setGravity(Gravity.TOP | Gravity.RIGHT);
        answerView.setTextIsSelectable(true);
        answerView.setPadding(dp(12), dp(12), dp(12), dp(12));
        answerView.setBackgroundColor(Color.rgb(246, 247, 250));

        ScrollView answerScroll = new ScrollView(this);
        answerScroll.setFillViewport(true);
        answerScroll.addView(answerView, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams answerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        answerParams.topMargin = dp(8);
        page.addView(answerScroll, answerParams);

        setContentView(page);
    }

    private TextView label(String value) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(Color.rgb(45, 50, 65));
        v.setTextSize(15);
        v.setGravity(Gravity.RIGHT);
        v.setTypeface(null, android.graphics.Typeface.BOLD);
        return v;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams topMargin(int dpValue) {
        LinearLayout.LayoutParams p = matchWrap();
        p.topMargin = dp(dpValue);
        return p;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void sendQuestion() {
        final String apiKey = apiKeyInput.getText().toString().trim();
        final String question = questionInput.getText().toString().trim();

        if (apiKey.isEmpty()) {
            statusView.setText("أدخل مفتاح API أولاً.");
            return;
        }
        if (question.isEmpty()) {
            statusView.setText("اكتب السؤال أولاً.");
            return;
        }

        sendButton.setEnabled(false);
        statusView.setText("جارٍ إرسال السؤال...");
        answerView.setText("");

        executor.execute(() -> {
            String answer;
            try {
                answer = callGemini(apiKey, question);
            } catch (Exception e) {
                answer = "تعذر إكمال الطلب: " + safeMessage(e);
            }
            final String result = answer;
            mainHandler.post(() -> {
                answerView.setText(result);
                statusView.setText("انتهى الطلب. لم يتم حفظ السؤال أو الرد.");
                sendButton.setEnabled(true);
            });
        });
    }

    private String callGemini(String apiKey, String question) throws Exception {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(API_URL + "?key=" + java.net.URLEncoder.encode(apiKey, "UTF-8"));
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(30000);
            connection.setReadTimeout(90000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            connection.setRequestProperty("Accept", "application/json");

            // Stateless request: only this question is sent. No previous turns or local history.
            JSONObject part = new JSONObject();
            part.put("text", question);
            JSONArray parts = new JSONArray().put(part);
            JSONObject content = new JSONObject();
            content.put("parts", parts);
            JSONArray contents = new JSONArray().put(content);
            JSONObject body = new JSONObject();
            body.put("contents", contents);

            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(payload);
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String responseText = readAll(stream);
            JSONObject response = new JSONObject(responseText);

            if (status < 200 || status >= 300) {
                JSONObject error = response.optJSONObject("error");
                if (error != null) {
                    return "خطأ API (" + status + "): " + error.optString("message", "طلب غير ناجح");
                }
                return "خطأ API: HTTP " + status;
            }

            JSONArray candidates = response.optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) {
                JSONObject feedback = response.optJSONObject("promptFeedback");
                if (feedback != null) {
                    return "لم يُرجع النموذج إجابة. " + feedback.toString();
                }
                return "لم يُرجع النموذج نصاً في هذه الاستجابة.";
            }

            JSONObject candidate = candidates.optJSONObject(0);
            JSONObject candidateContent = candidate == null ? null : candidate.optJSONObject("content");
            JSONArray responseParts = candidateContent == null ? null : candidateContent.optJSONArray("parts");
            if (responseParts == null) return "وصل رد من النموذج، لكن لا يوجد نص قابل للعرض.";

            StringBuilder text = new StringBuilder();
            for (int i = 0; i < responseParts.length(); i++) {
                JSONObject responsePart = responseParts.optJSONObject(i);
                if (responsePart != null && responsePart.has("text")) {
                    if (text.length() > 0) text.append("\n");
                    text.append(responsePart.optString("text"));
                }
            }
            return text.length() == 0 ? "الرد لا يحتوي على نص." : text.toString();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private String readAll(InputStream stream) throws Exception {
        if (stream == null) return "";
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) result.append(line);
        }
        return result.toString();
    }

    private String safeMessage(Exception error) {
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) return error.getClass().getSimpleName();
        return message;
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
