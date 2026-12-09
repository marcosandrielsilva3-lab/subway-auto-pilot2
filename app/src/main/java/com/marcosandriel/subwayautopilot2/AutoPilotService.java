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

public class AutoPilotService extends AccessibilityService {
    private static final String GAME_PACKAGE = "ss.randomkzn.com.autopilot2";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;
    private View panel;
    private TextView status;
    private volatile String foregroundPackage = "";
    private boolean running = false;
    private boolean screenshotBusy = false;
    private long lastMoveAt = 0L;
    private int lane = 1;
    private boolean nextEscapeIsJump = true;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        handler.removeCallbacks(loop);
        handler.post(loop);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        String pkg = event.getPackageName().toString();
        if (pkg.isEmpty()) return;
        foregroundPackage = pkg;
        if (GAME_PACKAGE.equals(pkg)) {
            showPanel();
        } else {
            hidePanel();
            running = false;
        }
    }

    @Override
    public void onInterrupt() {
        running = false;
        updateStatus("Interrompido");
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        hidePanel();
        super.onDestroy();
    }

    private final Runnable loop = new Runnable() {
        @Override public void run() {
            if (!GAME_PACKAGE.equals(foregroundPackage)) {
                String rootPackage = "";
                try {
                    if (getRootInActiveWindow() != null &&
                        getRootInActiveWindow().getPackageName() != null) {
                        rootPackage = getRootInActiveWindow().getPackageName().toString();
                    }
                } catch (Throwable ignored) { }
                if (GAME_PACKAGE.equals(rootPackage)) {
                    foregroundPackage = rootPackage;
                    showPanel();
                }
            }

            if (running && GAME_PACKAGE.equals(foregroundPackage) &&
                Build.VERSION.SDK_INT >= 30 && !screenshotBusy) {
                screenshotBusy = true;
                try {
                    takeScreenshot(android.view.Display.DEFAULT_DISPLAY, getMainExecutor(),
                        new TakeScreenshotCallback() {
                            @Override public void onSuccess(ScreenshotResult result) {
                                try {
                                    Bitmap bitmap = Bitmap.wrapHardwareBuffer(
                                        result.getHardwareBuffer(), result.getColorSpace());
                                    if (bitmap != null) {
                                        try { analyze(bitmap); }
                                        finally { bitmap.recycle(); }
                                    }
                                } catch (Throwable ignored) {
                                } finally {
                                    result.getHardwareBuffer().close();
                                    screenshotBusy = false;
                                }
                            }
                            @Override public void onFailure(int errorCode) {
                                screenshotBusy = false;
                                updateStatus("Captura indisponível: " + errorCode);
                            }
                        });
                } catch (Throwable ignored) {
                    screenshotBusy = false;
                }
            }
            handler.postDelayed(this, 800L);
        }
    };

    private void showPanel() {
        if (windowManager == null || panel != null) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(12, 8, 12, 8);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE5222630);
        bg.setCornerRadius(18f);
        bg.setStroke(2, 0xFF47C6AC);
        box.setBackground(bg);

        TextView title = new TextView(this);
        title.setText("SUBWAY AUTO PILOT2");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(12f);
        title.setPadding(4, 0, 4, 5);
        box.addView(title);

        status = new TextView(this);
        status.setText("Bot desligado");
        status.setTextColor(0xFFE2E8F0);
        status.setTextSize(11f);
        status.setPadding(4, 0, 4, 5);
        box.addView(status);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button start = new Button(this);
        start.setText("INICIAR");
        start.setTextSize(10f);
        start.setOnClickListener(v -> {
            running = true;
            updateStatus("Bot ligado");
        });
        Button stop = new Button(this);
        stop.setText("PARAR");
        stop.setTextSize(10f);
        stop.setOnClickListener(v -> {
            running = false;
            updateStatus("Bot parado");
        });
        row.addView(start, new LinearLayout.LayoutParams(0, 44, 1f));
        row.addView(stop, new LinearLayout.LayoutParams(0, 44, 1f));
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
        params.x = 18;
        params.y = 90;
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
        if (status != null) status.setText(value);
    }

    private void analyze(Bitmap bitmap) {
        long now = System.currentTimeMillis();
        if (now - lastMoveAt < 650L) return;
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        if (w < 3 || h < 3) return;

        double[] risk = new double[3];
        for (int laneIndex = 0; laneIndex < 3; laneIndex++) {
            int centerX = Math.max(1, Math.min(w - 2, (int)(w * (0.25 + laneIndex * 0.25))));
            double sum = 0;
            int count = 0;
            int y0 = Math.min(h - 1, (int)(h * 0.56));
            int y1 = Math.min(h - 1, (int)(h * 0.73));
            for (int y = y0; y <= y1; y += 7) {
                for (int x = centerX - w / 18; x <= centerX + w / 18; x += 7) {
                    if (x < 0 || x >= w) continue;
                    int c = bitmap.getPixel(x, y);
                    int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
                    int max = Math.max(r, Math.max(g, b));
                    int min = Math.min(r, Math.min(g, b));
                    int sat = max == 0 ? 0 : (max - min) * 100 / max;
                    sum += (sat > 55 ? 1.0 : 0.0) + (max < 65 ? 0.7 : 0.0);
                    count++;
                }
            }
            risk[laneIndex] = count == 0 ? 1.0 : sum / count;
        }

        int safest = 0;
        for (int i = 1; i < 3; i++) if (risk[i] < risk[safest]) safest = i;
        if (risk[lane] > 0.24 && safest != lane && risk[safest] < risk[lane] * 0.78) {
            swipe(safest < lane ? -1 : 1);
            lane = safest;
            lastMoveAt = now;
            updateStatus("Desviando de faixa");
        } else if (risk[lane] > 0.34) {
            if (nextEscapeIsJump) {
                verticalSwipe(true);
                updateStatus("Tentando pular");
            } else {
                verticalSwipe(false);
                updateStatus("Tentando deslizar");
            }
            nextEscapeIsJump = !nextEscapeIsJump;
            lastMoveAt = now;
        } else {
            updateStatus("Procurando caminho");
        }
    }

    private void swipe(int direction) {
        float w = getResources().getDisplayMetrics().widthPixels;
        float h = getResources().getDisplayMetrics().heightPixels;
        Path p = new Path();
        p.moveTo(w * 0.5f, h * 0.72f);
        p.lineTo(w * 0.5f + direction * w * 0.24f, h * 0.72f);
        dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p, 0, 120)).build(), null, null);
    }

    private void verticalSwipe(boolean up) {
        float w = getResources().getDisplayMetrics().widthPixels;
        float h = getResources().getDisplayMetrics().heightPixels;
        float startY = up ? h * 0.78f : h * 0.43f;
        float endY = up ? h * 0.43f : h * 0.78f;
        Path p = new Path();
        p.moveTo(w * 0.5f, startY);
        p.lineTo(w * 0.5f, endY);
        dispatchGesture(new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p, 0, 150)).build(), null, null);
    }
}
