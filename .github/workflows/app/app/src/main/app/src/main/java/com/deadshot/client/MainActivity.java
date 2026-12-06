package com.deadshot.client;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.MimeTypeMap;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {

    private WebView gameView;
    private static final String CLIENT_DIR = Environment.getExternalStorageDirectory().getAbsolutePath() + "/OneClient";
    private static final String SOUNDS_DIR = CLIENT_DIR + "/sounds";
    private static final String TEXTURES_DIR = CLIENT_DIR + "/textures";

    // Reduces WebAudio buffer latency to instant interactive feedback
    private static final String AUDIO_LATENCY_PATCH =
            "(function() {" +
            "  const OrigAudio = window.AudioContext || window.webkitAudioContext;" +
            "  if (OrigAudio && !window.__audioPatched) {" +
            "    window.__audioPatched = true;" +
            "    window.AudioContext = window.webkitAudioContext = function(options) {" +
            "      options = options || {};" +
            "      options.latencyHint = 'interactive';" +
            "      return new OrigAudio(options);" +
            "    };" +
            "  }" +
            "})();";

    // Block telemetry and ads to keep ping stable and avoid frame drops
    private static final String[] BLOCKED_DOMAINS = new String[]{
            "google-analytics.com",
            "doubleclick.net",
            "googlesyndication.com",
            "adnxs.com",
            "criteo.com",
            "adroll.com"
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        enableImmersiveMode();
        forceHighRefreshRate();
        initStorageDirectories();

        gameView = new WebView(this);
        setContentView(gameView);
        setupOptimizedWebView();

        gameView.loadUrl("https://deadshot.io");
    }

    private void initStorageDirectories() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                try {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                    intent.setData(Uri.parse("package:" + getPackageName()));
                    startActivity(intent);
                } catch (Exception ignored) {}
            }
        }

        // Folder structure: /sdcard/OneClient/sounds & /sdcard/OneClient/textures
        new File(SOUNDS_DIR).mkdirs();
        new File(TEXTURES_DIR).mkdirs();
    }

    private void forceHighRefreshRate() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display display = getWindowManager().getDefaultDisplay();
            Display.Mode[] modes = display.getSupportedModes();
            Display.Mode highestMode = null;
            float maxRate = 60.0f;

            for (Display.Mode mode : modes) {
                if (mode.getRefreshRate() > maxRate) {
                    maxRate = mode.getRefreshRate();
                    highestMode = mode;
                }
            }

            if (highestMode != null) {
                WindowManager.LayoutParams params = getWindow().getAttributes();
                params.preferredDisplayModeId = highestMode.getModeId();
                getWindow().setAttributes(params);
            }
        }
    }

    private void setupOptimizedWebView() {
        WebSettings s = gameView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setMediaPlaybackRequiresUserGesture(false);

        gameView.setLayerType(View.LAYER_TYPE_HARDWARE, null);

        // Instant touch response (unbuffered polling)
        gameView.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    v.requestUnbufferedDispatch(event);
                }
                return false;
            }
        });

        gameView.setWebChromeClient(new WebChromeClient());

        gameView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                view.evaluateJavascript(AUDIO_LATENCY_PATCH, null);
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();

                for (String blocked : BLOCKED_DOMAINS) {
                    if (url.contains(blocked)) {
                        return new WebResourceResponse("text/plain", "utf-8", 200, "OK",
                                null, new ByteArrayInputStream(new byte[0]));
                    }
                }

                // Swapper Logic
                String fileName = Uri.parse(url).getLastPathSegment();
                if (fileName != null && fileName.contains(".")) {
                    String extension = MimeTypeMap.getFileExtensionFromUrl(url).toLowerCase();
                    File overrideFile = null;

                    if (extension.equals("mp3") || extension.equals("ogg") || extension.equals("wav")) {
                        File potentialSound = new File(SOUNDS_DIR, fileName);
                        if (potentialSound.exists() && potentialSound.length() > 0) {
                            overrideFile = potentialSound;
                        }
                    } else if (extension.equals("png") || extension.equals("jpg") || extension.equals("webp")) {
                        File potentialTexture = new File(TEXTURES_DIR, fileName);
                        if (potentialTexture.exists() && potentialTexture.length() > 0) {
                            overrideFile = potentialTexture;
                        }
                    }

                    if (overrideFile != null) {
                        try {
                            InputStream is = new FileInputStream(overrideFile);
                            String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
                            if (mime == null) mime = "application/octet-stream";

                            Map<String, String> headers = new HashMap<>();
                            headers.put("Access-Control-Allow-Origin", "*");
                            headers.put("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS");

                            return new WebResourceResponse(mime, "UTF-8", 200, "OK", headers, is);
                        } catch (Exception ignored) {}
                    }
                }

                return super.shouldInterceptRequest(view, request);
            }
        });
    }

    private void enableImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            );
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enableImmersiveMode();
    }

    @Override
    public void onBackPressed() {
        if (gameView.canGoBack()) gameView.goBack();
    }
              }
