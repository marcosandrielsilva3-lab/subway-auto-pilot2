package com.marcosandriel.subwayautopilot2;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityService.ScreenshotResult;
import android.accessibilityservice.GestureDescription;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

public class AutoPilotService extends AccessibilityService {
    private static final String GAME_PACKAGE = "ss.randomkzn.com.autopilot4";
    private static final long CAPTURE_INTERVAL_MS = 650L;
    private static final long ACTION_COOLDOWN_MS = 620L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;
    private View panel;
    private TextView status;
    private volatile String foregroundPackage = "";
    private volatile boolean running = false;
    private volatile boolean userPaused = false;
    private volatile boolean screenshotBusy = false;
    private volatile long autoStartAt = 0L;

    private long lastMoveAt = 0L;
    private int lane = 1; // 0 = esquerda, 1 = centro, 2 = direita
    private int dangerFrames = 0;
    private int captures = 0;
    private int gestures = 0;
    private boolean lastGestureAccepted = true;
    private float lastLeftRisk = 0f, lastCenterRisk = 0f, lastRightRisk = 0f;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        String rootPackage = activeRootPackage();
        if (GAME_PACKAGE.equals(rootPackage)) {
            foregroundPackage = GAME_PACKAGE;
            beginAutomaticMode();
            showPanel();
        }
        handler.removeCallbacks(loop);
        handler.post(loop);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        String pkg = event.getPackageName().toString();
        if (pkg.isEmpty()) return;

        // Content-change events can originate from overlays and Unity's surface.
        // Only a real foreground-window transition may stop the bot.
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            foregroundPackage = pkg;
            if (GAME_PACKAGE.equals(pkg)) {
                if (!userPaused) beginAutomaticMode();
                showPanel();
            } else {
                running = false;
                autoStartAt = 0L;
                userPaused = false;
                hidePanel();
            }
        } else if (GAME_PACKAGE.equals(pkg)) {
            foregroundPackage = GAME_PACKAGE;
            if (!userPaused && !running) beginAutomaticMode();
            if (panel == null) showPanel();
        }
    }

    @Override
    public void onInterrupt() {
        running = false;
        updateStatus("Serviço interrompido");
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        hidePanel();
        super.onDestroy();
    }

    private String activeRootPackage() {
        try {
            if (getRootInActiveWindow() != null &&
                getRootInActiveWindow().getPackageName() != null) {
                return getRootInActiveWindow().getPackageName().toString();
            }
        } catch (Throwable ignored) { }
        return "";
    }

    private final Runnable loop = new Runnable() {
        @Override public void run() {
            if (!GAME_PACKAGE.equals(foregroundPackage)) {
                String root = activeRootPackage();
                if (GAME_PACKAGE.equals(root)) {
                    foregroundPackage = GAME_PACKAGE;
                    if (!userPaused && !running) beginAutomaticMode();
                    showPanel();
                }
            }

            if (running && System.currentTimeMillis() >= autoStartAt &&
                GAME_PACKAGE.equals(foregroundPackage) &&
                Build.VERSION.SDK_INT >= 30 && !screenshotBusy) {
                screenshotBusy = true;
                try {
                    takeScreenshot(android.view.Display.DEFAULT_DISPLAY, getMainExecutor(),
                        new TakeScreenshotCallback() {
                            @Override public void onSuccess(ScreenshotResult result) {
                                try {
                                    Bitmap hardwareBitmap = Bitmap.wrapHardwareBuffer(
                                        result.getHardwareBuffer(), result.getColorSpace());
                                    if (hardwareBitmap == null) {
                                        updateStatus("Captura vazia (buffer sem imagem)");
                                    } else {
                                        Bitmap softwareBitmap = null;
                                        try {
                                            // Hardware-backed screenshots cannot be read by CPU pixel scanners.
                                            softwareBitmap = hardwareBitmap.copy(Bitmap.Config.ARGB_8888, false);
                                            if (softwareBitmap == null) {
                                                updateStatus("Não foi possível converter a imagem");
                                            } else {
                                                captures++;
                                                analyze(softwareBitmap);
                                            }
                                        } finally {
                                            if (softwareBitmap != null) softwareBitmap.recycle();
                                            hardwareBitmap.recycle();
                                        }
                                    }
                                } catch (Throwable error) {
                                    String detail = error.getClass().getSimpleName();
                                    if (error.getMessage() != null && !error.getMessage().isEmpty()) {
                                        detail += ": " + error.getMessage();
                                    }
                                    updateStatus("Falha leitura: " + detail);
                                } finally {
                                    try { result.getHardwareBuffer().close(); }
                                    catch (Throwable ignored) { }
                                    screenshotBusy = false;
                                }
                            }

                            @Override public void onFailure(int errorCode) {
                                screenshotBusy = false;
                                updateStatus("Captura falhou (" + errorCode + ")");
                            }
                        });
                } catch (Throwable error) {
                    screenshotBusy = false;
                    updateStatus("Falha ao iniciar captura");
                }
            }
            handler.postDelayed(this, CAPTURE_INTERVAL_MS);
        }
    };

    private void beginAutomaticMode() {
        if (userPaused) return;
        running = true;
        if (autoStartAt == 0L) {
            autoStartAt = System.currentTimeMillis() + 4500L;
            updateStatus("Auto ligado: iniciando em 4s");
        }
    }

    private void showPanel() {
        if (windowManager == null || panel != null) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(10, 7, 10, 7);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE51B2230);
        bg.setCornerRadius(16f);
        bg.setStroke(2, 0xFF45D6B0);
        box.setBackground(bg);

        TextView title = new TextView(this);
        title.setText("SUBWAY AUTO PILOT2");
        title.setTextColor(Color.WHITE);
        title.setTextSize(11f);
        box.addView(title);

        status = new TextView(this);
        status.setText(running ? "Bot automático ligado" : "Pronto para iniciar");
        status.setTextColor(0xFFE2E8F0);
        status.setTextSize(10f);
        status.setPadding(0, 3, 0, 3);
        box.addView(status);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button start = new Button(this);
        start.setText("INICIAR");
        start.setTextSize(10f);
        start.setOnClickListener(v -> {
            lane = 1;
            dangerFrames = 0;
            captures = 0;
            gestures = 0;
            lastMoveAt = 0L;
            userPaused = false;
            autoStartAt = 0L;
            running = true;
            updateStatus("Ligado: analisando pista");
        });

        Button stop = new Button(this);
        stop.setText("PARAR");
        stop.setTextSize(10f);
        stop.setOnClickListener(v -> {
            running = false;
            userPaused = true;
            autoStartAt = 0L;
            dangerFrames = 0;
            updateStatus("Bot parado");
        });
        row.addView(start, new LinearLayout.LayoutParams(0, 42, 1f));
        row.addView(stop, new LinearLayout.LayoutParams(0, 42, 1f));
        box.addView(row);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = 12;
        params.y = 84;
        try {
            windowManager.addView(box, params);
            panel = box;
        } catch (Throwable ignored) {
            panel = null;
        }
    }

    private void hidePanel() {
        if (windowManager != null && panel != null) {
            try { windowManager.removeView(panel); } catch (Throwable ignored) { }
        }
        panel = null;
        status = null;
    }

    private void updateStatus(String value) {
        if (status != null) {
            final String msg = value;
            handler.post(() -> {
                if (status != null) status.setText(msg);
            });
        }
    }

    private static final class LaneRisk {
        final float far;
        final float near;
        final float total;
        LaneRisk(float far, float near) {
            this.far = far;
            this.near = near;
            this.total = far * 0.42f + near * 0.58f;
        }
    }

    private void analyze(Bitmap bitmap) {
        long now = System.currentTimeMillis();
        if (now - lastMoveAt < ACTION_COOLDOWN_MS) return;
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        if (w < 120 || h < 200) {
            updateStatus("Imagem muito pequena");
            return;
        }

        LaneRisk[] risks = new LaneRisk[3];
        for (int i = 0; i < 3; i++) {
            float far = scoreLaneBand(bitmap, i, 0.50f, 0.65f);
            float near = scoreLaneBand(bitmap, i, 0.65f, 0.765f);
            risks[i] = new LaneRisk(far, near);
        }

        lastLeftRisk = risks[0].total;
        lastCenterRisk = risks[1].total;
        lastRightRisk = risks[2].total;

        int safest = 0;
        for (int i = 1; i < 3; i++) {
            if (risks[i].total < risks[safest].total) safest = i;
        }

        float current = risks[lane].total;
        int nextLane = safest < lane ? lane - 1 : safest > lane ? lane + 1 : lane;
        float nextRisk = risks[nextLane].total;
        float advantage = current - nextRisk;
        boolean laneThreat = nextLane != lane && current > 0.14f && advantage > 0.035f;

        if (laneThreat) {
            dangerFrames++;
        } else {
            dangerFrames = Math.max(0, dangerFrames - 1);
        }

        // Move one lane per swipe. The previous build could record a two-lane
        // jump in software after sending only one physical swipe.
        if (dangerFrames >= 1 && nextLane != lane) {
            int direction = nextLane < lane ? -1 : 1;
            boolean sent = swipe(direction);
            if (sent) {
                lane = nextLane;
                gestures++;
                lastMoveAt = now;
                dangerFrames = 0;
                updateStatus(String.format(Locale.US,
                    "Desvio para %s | E/M/D %.2f / %.2f / %.2f | %d gestos",
                    laneName(lane), lastLeftRisk, lastCenterRisk, lastRightRisk, gestures));
                return;
            } else {
                updateStatus("Android recusou o gesto de faixa");
            }
        }

        // Emergency evasive movement if all three lanes are visually occupied.
        float best = risks[safest].total;
        if (current > 0.29f && best > 0.25f) {
            boolean jump = risks[lane].near >= risks[lane].far;
            boolean sent = verticalSwipe(jump);
            if (sent) {
                gestures++;
                lastMoveAt = now;
                dangerFrames = 0;
                updateStatus((jump ? "Pulando" : "Deslizando") +
                    String.format(Locale.US, " | E/M/D %.2f %.2f %.2f | %d gestos",
                        lastLeftRisk, lastCenterRisk, lastRightRisk, gestures));
                return;
            } else {
                updateStatus("Android recusou o gesto vertical");
            }
        }

        updateStatus(String.format(Locale.US,
            "Lendo pista %s | E/M/D %.2f %.2f %.2f | %d gestos",
            laneName(lane), lastLeftRisk, lastCenterRisk, lastRightRisk, gestures));
    }

    private float scoreLaneBand(Bitmap bitmap, int laneIndex, float top, float bottom) {
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        int edgeCount = 0, saturatedCount = 0, count = 0;
        long sum = 0L, sumSquares = 0L;

        int y0 = Math.max(2, (int)(h * top));
        int y1 = Math.min(h - 3, (int)(h * bottom));
        for (int y = y0; y <= y1; y += 5) {
            float progress = clamp((y / (float)h - 0.46f) / 0.31f);
            float spread = 0.095f + 0.155f * progress;
            float center = laneIndex == 0 ? 0.5f - spread :
                           laneIndex == 2 ? 0.5f + spread : 0.5f;
            int centerX = (int)(w * center);
            int halfWidth = Math.max(8, (int)(w * (0.052f + 0.020f * progress)));

            for (int x = Math.max(2, centerX - halfWidth);
                 x <= Math.min(w - 3, centerX + halfWidth); x += 5) {
                int c = bitmap.getPixel(x, y);
                int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
                int luminance = (r * 30 + g * 59 + b * 11) / 100;
                int max = Math.max(r, Math.max(g, b));
                int min = Math.min(r, Math.min(g, b));
                int saturation = max == 0 ? 0 : (max - min) * 100 / max;

                int right = bitmap.getPixel(x + 3, y);
                int down = bitmap.getPixel(x, y + 3);
                int lumRight = (Color.red(right) * 30 + Color.green(right) * 59 +
                    Color.blue(right) * 11) / 100;
                int lumDown = (Color.red(down) * 30 + Color.green(down) * 59 +
                    Color.blue(down) * 11) / 100;
                if (Math.abs(luminance - lumRight) + Math.abs(luminance - lumDown) > 58)
                    edgeCount++;
                if (saturation > 42 && max > 70) saturatedCount++;
                sum += luminance;
                sumSquares += (long)luminance * luminance;
                count++;
            }
        }

        if (count == 0) return 0f;
        float edgeRate = edgeCount / (float)count;
        float saturatedRate = saturatedCount / (float)count;
        float mean = sum / (float)count;
        float variance = Math.max(0f, sumSquares / (float)count - mean * mean);
        float normalizedStdDev = Math.min(1f, (float)Math.sqrt(variance) / 75f);
        return 0.46f * edgeRate + 0.24f * saturatedRate + 0.30f * normalizedStdDev;
    }

    private boolean swipe(int direction) {
        float w = getResources().getDisplayMetrics().widthPixels;
        float h = getResources().getDisplayMetrics().heightPixels;
        Path path = new Path();
        path.moveTo(w * 0.5f, h * 0.73f);
        path.lineTo(w * 0.5f + direction * w * 0.23f, h * 0.73f);
        return dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(path, 0, 115))
            .build(), new GestureResultCallback() {
                @Override public void onCompleted(GestureDescription gesture) {
                    lastGestureAccepted = true;
                }
                @Override public void onCancelled(GestureDescription gesture) {
                    lastGestureAccepted = false;
                    updateStatus("O Android cancelou o movimento");
                }
            }, null);
    }

    private boolean verticalSwipe(boolean up) {
        float w = getResources().getDisplayMetrics().widthPixels;
        float h = getResources().getDisplayMetrics().heightPixels;
        float startY = up ? h * 0.80f : h * 0.45f;
        float endY = up ? h * 0.44f : h * 0.80f;
        Path path = new Path();
        path.moveTo(w * 0.5f, startY);
        path.lineTo(w * 0.5f, endY);
        return dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(path, 0, 145))
            .build(), new GestureResultCallback() {
                @Override public void onCompleted(GestureDescription gesture) {
                    lastGestureAccepted = true;
                }
                @Override public void onCancelled(GestureDescription gesture) {
                    lastGestureAccepted = false;
                    updateStatus("O Android cancelou o movimento");
                }
            }, null);
    }

    private String laneName(int value) {
        return value == 0 ? "esquerda" : value == 1 ? "centro" : "direita";
    }

    private float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
