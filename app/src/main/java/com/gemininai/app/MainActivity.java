package com.gemininai.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.Toast;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private static final String GEMINI_URL = "https://gemini.google.com/app";
    private static final int FILE_CHOOSER_REQUEST = 4101;
    private static final int MEDIA_PERMISSION_REQUEST = 4102;
    private static final int EXPORT_REPORT_REQUEST = 4103;
    private static final int MAX_EVENTS = 2500;

    private WebView web;
    private ValueCallback<Uri[]> filePathCallback;
    private PermissionRequest pendingPermissionRequest;
    private final Object eventLock = new Object();
    private final JSONArray networkEvents = new JSONArray();
    private JSONObject pendingReport;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xFFF8F7FC);
        getWindow().setNavigationBarColor(0xFFF8F7FC);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR |
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        );

        FrameLayout root = new FrameLayout(this);
        web = new WebView(this);
        web.setBackgroundColor(0xFFF8F7FC);

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            settings.setSafeBrowsingEnabled(true);
        }
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true);
        }

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cookies.setAcceptThirdPartyCookies(web, true);
        }

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleUrl(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(Uri.parse(url));
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                JSONObject event = new JSONObject();
                try {
                    event.put("type", "request_observed");
                    event.put("time", System.currentTimeMillis());
                    event.put("url", safeUrl(request.getUrl()));
                    event.put("method", request.getMethod());
                    event.put("main_frame", request.isForMainFrame());
                    event.put("redirect", Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && request.isRedirect());
                    // Deliberately do not record headers, cookies, authorization, or request bodies.
                } catch (JSONException ignored) {}
                addEvent(event);
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                addSimpleEvent("navigation_started", safeUrl(Uri.parse(url)), null);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                addSimpleEvent("navigation_finished", safeUrl(Uri.parse(url)), null);
                installInteractionProbe();
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            android.webkit.WebResourceResponse response) {
                JSONObject event = new JSONObject();
                try {
                    event.put("type", "http_error");
                    event.put("time", System.currentTimeMillis());
                    event.put("url", safeUrl(request.getUrl()));
                    event.put("status", response.getStatusCode());
                    event.put("reason", response.getReasonPhrase());
                    event.put("main_frame", request.isForMainFrame());
                } catch (JSONException ignored) {}
                addEvent(event);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                JSONObject event = new JSONObject();
                try {
                    event.put("type", "web_error");
                    event.put("time", System.currentTimeMillis());
                    event.put("url", safeUrl(request.getUrl()));
                    event.put("code", error.getErrorCode());
                    event.put("description", String.valueOf(error.getDescription()));
                    event.put("main_frame", request.isForMainFrame());
                } catch (JSONException ignored) {}
                addEvent(event);
            }

            private boolean handleUrl(Uri uri) {
                String scheme = uri.getScheme() == null ? "" : uri.getScheme();
                if ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)) {
                    String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
                    if (host.equals("google.com") || host.endsWith(".google.com") ||
                        host.equals("googleapis.com") || host.endsWith(".googleapis.com") ||
                        host.equals("gstatic.com") || host.endsWith(".gstatic.com") ||
                        host.equals("googleusercontent.com") || host.endsWith(".googleusercontent.com")) {
                        return false;
                    }
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Exception ignored) {
                    Toast.makeText(MainActivity.this, "تعذر فتح الرابط.", Toast.LENGTH_SHORT).show();
                }
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                try {
                    startActivityForResult(params.createIntent(), FILE_CHOOSER_REQUEST);
                    return true;
                } catch (Exception e) {
                    filePathCallback = null;
                    Toast.makeText(MainActivity.this, "تعذر فتح منتقي الملفات.", Toast.LENGTH_SHORT).show();
                    return false;
                }
            }

            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage message) {
                JSONObject event = new JSONObject();
                try {
                    event.put("type", "page_console");
                    event.put("time", System.currentTimeMillis());
                    event.put("level", message.messageLevel().name());
                    event.put("line", message.lineNumber());
                    event.put("source", safeUrl(Uri.parse(message.sourceId())));
                    // Do not retain console message text because it may contain page or user data.
                    if (message.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR ||
                        message.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.WARNING) {
                        addEvent(event);
                    }
                } catch (JSONException ignored) {}
                return true;
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> handleWebPermission(request));
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingPermissionRequest == request) pendingPermissionRequest = null;
            }
        });

        root.addView(web, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        Button exportButton = new Button(this);
        exportButton.setText("مختبر فحص Gemini");
        exportButton.setTextSize(12);
        exportButton.setAllCaps(false);
        exportButton.setTextColor(Color.WHITE);
        exportButton.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF4B55A5));
        exportButton.setOnClickListener(v -> exportDiagnostics());
        FrameLayout.LayoutParams buttonParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(48), Gravity.TOP | Gravity.END);
        buttonParams.setMargins(dp(8), dp(10), dp(10), dp(8));
        root.addView(exportButton, buttonParams);

        setContentView(root);
        if (state == null) {
            web.loadUrl(GEMINI_URL);
        } else {
            web.restoreState(state);
            if (web.getUrl() == null) web.loadUrl(GEMINI_URL);
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private static String truncate(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String safeUrl(Uri uri) {
        if (uri == null) return "";
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getPath() == null ? "/" : uri.getPath();
        // Remove query/fragment and mask likely identifiers in URL path segments.
        String[] parts = path.split("/");
        StringBuilder clean = new StringBuilder();
        Pattern idLike = Pattern.compile("(?i)^[a-f0-9-]{20,}$|^\\d{6,}$");
        for (String part : parts) {
            clean.append('/');
            if (idLike.matcher(part).matches()) clean.append(":id");
            else clean.append(truncate(part, 80));
        }
        return (uri.getScheme() == null ? "https" : uri.getScheme()) + "://" + host + clean;
    }

    private void addSimpleEvent(String type, String url, String detail) {
        JSONObject event = new JSONObject();
        try {
            event.put("type", type);
            event.put("time", System.currentTimeMillis());
            event.put("url", url);
            if (detail != null) event.put("detail", detail);
        } catch (JSONException ignored) {}
        addEvent(event);
    }

    private void addEvent(JSONObject event) {
        synchronized (eventLock) {
            if (networkEvents.length() >= MAX_EVENTS) return;
            networkEvents.put(event);
        }
    }

    private void installInteractionProbe() {
        if (web == null) return;
        String probe = "(function(){try{if(window.__geminiNaiLabInstalled)return;window.__geminiNaiLabInstalled=true;window.__geminiNaiLabEvents=[];" +
            "var clean=function(u){try{var x=new URL(u,location.href);return x.origin+x.pathname.replace(/\\/[a-f0-9-]{20,}(?=\\/|$)/ig,'/:id').replace(/\\/\\d{6,}(?=\\/|$)/g,'/:id');}catch(e){return '';}};" +
            "var push=function(k,e){if(window.__geminiNaiLabEvents.length>=1000)return;var n=e&&e.target?e.target:null;if(!n)return;var o={kind:k,time:Date.now(),tag:(n.tagName||'').toLowerCase(),id:n.id||'',role:n.getAttribute?n.getAttribute('role')||'':'',type:n.getAttribute?n.getAttribute('type')||'':'',name:n.getAttribute?n.getAttribute('name')||'':'',testId:n.getAttribute?n.getAttribute('data-testid')||'':''};if(k==='click'){var a=n.closest?n.closest('a'):null;if(a)o.href=clean(a.href);}if(k==='input'||k==='change')o.valueLength=n.value==null?null:String(n.value).length;window.__geminiNaiLabEvents.push(o);};" +
            "document.addEventListener('click',function(e){push('click',e);},true);document.addEventListener('input',function(e){push('input',e);},true);document.addEventListener('change',function(e){push('change',e);},true);document.addEventListener('submit',function(e){push('submit',e);},true);" +
            "}catch(e){}})();";
        web.evaluateJavascript(probe, null);
    }

    private void exportDiagnostics() {
        if (web == null) return;
        Toast.makeText(this, "يجمع معلومات الصفحة والموارد... لا يتم حفظ الرسائل أو رموز الدخول.", Toast.LENGTH_LONG).show();
        String js = "(function(){try{" +
            "var counts={},attrCounts={},dataAttrs={},customTags={},ids=[],classes=[],svgSymbols=[],outline=[],shadowCount=0;" +
            "var seen=new Set(),maxNodes=3500;" +
            "function walk(root,depth){if(!root||depth>12)return;var nodes=root.querySelectorAll?root.querySelectorAll('*'):[];" +
            "for(var i=0;i<nodes.length&&outline.length<maxNodes;i++){var e=nodes[i],t=e.tagName.toLowerCase();counts[t]=(counts[t]||0)+1;" +
            "if(t.indexOf('-')>0)customTags[t]=(customTags[t]||0)+1;" +
            "if(e.id&&ids.length<500&&!seen.has('i:'+e.id)){ids.push(e.id);seen.add('i:'+e.id);}" +
            "if(e.classList)Array.from(e.classList).forEach(function(x){if(classes.length<700&&!seen.has('c:'+x)){classes.push(x);seen.add('c:'+x);}});" +
            "Array.from(e.attributes||[]).forEach(function(a){attrCounts[a.name]=(attrCounts[a.name]||0)+1;if(a.name.indexOf('data-')===0)dataAttrs[a.name]=(dataAttrs[a.name]||0)+1;});" +
            "var item={tag:t};if(e.id)item.id=e.id;if(e.getAttribute('role'))item.role=e.getAttribute('role');" +
            "['aria-label','data-testid','name','type','href','src','action'].forEach(function(k){var v=e.getAttribute(k);if(v){if(k==='href'||k==='src'||k==='action')item[k]=clean(v);else item[k]=String(v).slice(0,160);}});" +
            "if(e.value!==undefined&&e.value!==null)item.valueLength=String(e.value).length;outline.push(item);" +
            "if(t==='svg'||t==='symbol'||t==='use'){var sid=e.id||e.getAttribute('href')||e.getAttribute('xlink:href')||'';if(svgSymbols.length<500)svgSymbols.push({tag:t,id:e.id||'',reference:String(sid).slice(0,180)});}" +
            "if(e.shadowRoot){shadowCount++;walk(e.shadowRoot,depth+1);}}}" +
            "var clean=function(u){try{var x=new URL(u,location.href);return x.origin+x.pathname.replace(/\\/[a-f0-9-]{20,}(?=\\/|$)/ig,'/:id').replace(/\\/\\d{6,}(?=\\/|$)/g,'/:id');}catch(e){return '';}};" +
            "walk(document,0);" +
            "var scripts=Array.from(document.scripts).map(function(s){return clean(s.src);}).filter(Boolean);" +
            "var styles=Array.from(document.querySelectorAll('link[rel=stylesheet]')).map(function(s){return clean(s.href);}).filter(Boolean);" +
            "var frames=Array.from(document.querySelectorAll('iframe')).map(function(f){return clean(f.src);}).filter(Boolean);" +
            "var metas=Array.from(document.querySelectorAll('meta')).map(function(m){return {name:m.name||m.getAttribute('property')||m.getAttribute('http-equiv')||'',contentLength:(m.content||'').length};});" +
            "var perf=performance.getEntriesByType('resource').map(function(r){return {name:clean(r.name),kind:r.initiatorType||'',durationMs:Math.round(r.duration),startMs:Math.round(r.startTime),responseEndMs:Math.round(r.responseEnd),transferBytes:r.transferSize||0,encodedBytes:r.encodedBodySize||0};});" +
            "var css={sheets:[],ruleSelectors:[],cssVariableNames:[]};Array.from(document.styleSheets||[]).slice(0,300).forEach(function(s){var q={href:clean(s.href||location.href),disabled:!!s.disabled,accessible:false,ruleCount:0};try{var rules=s.cssRules;q.accessible=true;q.ruleCount=rules.length;for(var j=0;j<rules.length&&css.ruleSelectors.length<1200;j++){var r=rules[j];if(r.selectorText)css.ruleSelectors.push(String(r.selectorText).slice(0,220));if(r.style)for(var z=0;z<r.style.length;z++){var pn=r.style[z];if(pn.indexOf('--')===0&&css.cssVariableNames.indexOf(pn)<0&&css.cssVariableNames.length<500)css.cssVariableNames.push(pn);}}}catch(e){q.accessError=String(e.name||'blocked');}css.sheets.push(q);});" +
            "var forms=Array.from(document.forms||[]).map(function(f){return {method:(f.method||'get').toUpperCase(),action:clean(f.action),controlCount:f.elements?f.elements.length:0};});" +
            "var controls=Array.from(document.querySelectorAll('button,input,textarea,select,[contenteditable=true],[role=button],[role=textbox]')).slice(0,800).map(function(e){return {tag:e.tagName.toLowerCase(),role:e.getAttribute('role')||'',type:e.getAttribute('type')||'',name:e.getAttribute('name')||'',id:e.id||'',ariaLabel:(e.getAttribute('aria-label')||'').slice(0,160),contentEditable:e.getAttribute('contenteditable')||'',valueLength:e.value==null?null:String(e.value).length};});" +
            "return JSON.stringify({capturedAt:new Date().toISOString(),page:{origin:location.origin,path:location.pathname,title:document.title,readyState:document.readyState},document:{elementCounts:counts,attributeCounts:attrCounts,dataAttributeCounts:dataAttrs,uniqueIdSamples:ids,uniqueClassSamples:classes,customElementCounts:customTags,shadowRootCount:shadowCount,domOutline:outline,svgAndSymbolInventory:svgSymbols,scriptCount:scripts.length,stylesheetCount:styles.length,iframeCount:frames.length,meta:metas},scripts:Array.from(new Set(scripts)),stylesheets:Array.from(new Set(styles)),frames:frames,cssInventory:css,forms:forms,interactiveControls:controls,interactionEvents:window.__geminiNaiLabEvents||[],performanceResources:perf});" +
            "}catch(e){return JSON.stringify({captureError:String(e)});}})();";
        web.evaluateJavascript(js, value -> {
            JSONObject snapshot = new JSONObject();
            try {
                Object parsed = new JSONTokener(value == null ? "null" : value).nextValue();
                if (parsed instanceof String) snapshot = new JSONObject((String) parsed);
                else if (parsed instanceof JSONObject) snapshot = (JSONObject) parsed;
            } catch (Exception ignored) {}
            JSONObject report = new JSONObject();
            try {
                report.put("reportType", "Gemini Nai WebView Diagnostics");
                report.put("reportVersion", 2);
                report.put("generatedAt", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(new Date()));
                report.put("app", "Gemini Nai");
                String webViewVersion = "unknown";
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    android.content.pm.PackageInfo webViewPackage = WebView.getCurrentWebViewPackage();
                    if (webViewPackage != null) webViewVersion = webViewPackage.versionName;
                }
                report.put("webViewVersion", webViewVersion);
                report.put("scope", "Browser-visible metadata only. No cookies, authorization headers, request/response bodies, passwords, chat text, or backend source code are collected.");
                report.put("pageSnapshot", snapshot);
                JSONArray eventsCopy = new JSONArray();
                synchronized (eventLock) {
                    for (int i = 0; i < networkEvents.length(); i++) eventsCopy.put(networkEvents.opt(i));
                }
                report.put("observedEvents", eventsCopy);
                report.put("limitations", new JSONArray()
                    .put("WebView request interception does not expose every fetch/XHR body, response body, WebSocket frame, or service-worker exchange.")
                    .put("The browser only receives client-side files; Gemini server implementation and private source code are not downloadable from the page.")
                    .put("Resource URLs are listed with query strings removed and likely identifiers masked."));
            } catch (JSONException ignored) {}
            pendingReport = report;
            Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            create.addCategory(Intent.CATEGORY_OPENABLE);
            create.setType("application/json");
            create.putExtra(Intent.EXTRA_TITLE, "gemini_page_diagnostics.json");
            startActivityForResult(create, EXPORT_REPORT_REQUEST);
        });
    }

    private void handleWebPermission(PermissionRequest request) {
        Uri origin = request.getOrigin();
        String host = origin == null ? "" : origin.getHost();
        if (host == null || !(host.equals("gemini.google.com") || host.endsWith(".google.com"))) {
            request.deny();
            return;
        }
        boolean needsCamera = false;
        boolean needsAudio = false;
        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) needsCamera = true;
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) needsAudio = true;
        }
        if (Build.VERSION.SDK_INT < 23) {
            request.grant(request.getResources());
            return;
        }
        boolean cameraOk = !needsCamera || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        boolean audioOk = !needsAudio || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (cameraOk && audioOk) {
            request.grant(request.getResources());
            return;
        }
        pendingPermissionRequest = request;
        ArrayList<String> permissions = new ArrayList<>();
        if (needsCamera && !cameraOk) permissions.add(Manifest.permission.CAMERA);
        if (needsAudio && !audioOk) permissions.add(Manifest.permission.RECORD_AUDIO);
        requestPermissions(permissions.toArray(new String[0]), MEDIA_PERMISSION_REQUEST);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == MEDIA_PERMISSION_REQUEST && pendingPermissionRequest != null) {
            boolean allGranted = true;
            for (int result : grantResults) if (result != PackageManager.PERMISSION_GRANTED) allGranted = false;
            PermissionRequest request = pendingPermissionRequest;
            pendingPermissionRequest = null;
            if (allGranted) request.grant(request.getResources()); else request.deny();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CHOOSER_REQUEST && filePathCallback != null) {
            Uri[] results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        } else if (requestCode == EXPORT_REPORT_REQUEST && resultCode == RESULT_OK && data != null && data.getData() != null) {
            try (OutputStream out = getContentResolver().openOutputStream(data.getData())) {
                if (out != null && pendingReport != null) {
                    out.write(pendingReport.toString(2).getBytes(StandardCharsets.UTF_8));
                    Toast.makeText(this, "تم حفظ تقرير التحليل.", Toast.LENGTH_LONG).show();
                }
            } catch (Exception e) {
                Toast.makeText(this, "تعذر حفظ التقرير: " + e.getMessage(), Toast.LENGTH_LONG).show();
            } finally {
                pendingReport = null;
            }
        } else if (requestCode == EXPORT_REPORT_REQUEST) {
            pendingReport = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        if (web != null) web.saveState(outState);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        if (filePathCallback != null) filePathCallback.onReceiveValue(null);
        if (pendingPermissionRequest != null) pendingPermissionRequest.deny();
        if (web != null) {
            web.stopLoading();
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
