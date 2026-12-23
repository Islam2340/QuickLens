package com.quicklens.app;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ScreenTriggerService extends AccessibilityService {

    private WindowManager windowManager;
    private View centerZoneView;
    private View leftZoneView;
    private View rightZoneView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService translateExecutor = Executors.newSingleThreadExecutor();

    private boolean liveTranslateActive = false;
    private boolean liveCaptureInProgress = false;
    private long lastLiveCaptureMs = 0;
    private LiveTranslationView liveTranslationView;
    private LinearLayout liveControlPill;
    private WindowManager.LayoutParams livePillParams;
    private TextView liveStatusText;

    private static final long LONG_PRESS_MS = 450;
    private static final float MOVE_CANCEL_DP = 18f;
    private static final long DOUBLE_PRESS_WINDOW_MS = 380;
    private static final long LIVE_DEBOUNCE_MS = 520;
    private static final long LIVE_MIN_INTERVAL_MS = 1150;

    private long lastVolUpTime = 0;
    private long lastVolDownTime = 0;
    private boolean volUpPressed = false;
    private boolean volDownPressed = false;

    private final Runnable liveCaptureRunnable = this::performLiveTranslateCapture;

    private final BroadcastReceiver serviceReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Prefs.ACTION_RELOAD_SETTINGS.equals(action)) {
                updateAllTriggerZones();
            } else if (Prefs.ACTION_START_LIVE_TRANSLATE.equals(action)) {
                startLiveTranslateMode();
            } else if (Prefs.ACTION_STOP_LIVE_TRANSLATE.equals(action)) {
                stopLiveTranslateMode();
            }
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        IntentFilter filter = new IntentFilter();
        filter.addAction(Prefs.ACTION_RELOAD_SETTINGS);
        filter.addAction(Prefs.ACTION_START_LIVE_TRANSLATE);
        filter.addAction(Prefs.ACTION_STOP_LIVE_TRANSLATE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(serviceReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(serviceReceiver, filter);
        }
        updateAllTriggerZones();
    }

    private void safeRemoveView(View v) {
        if (v != null && windowManager != null) {
            try {
                windowManager.removeView(v);
            } catch (Exception ignored) {}
        }
    }

    private void updateAllTriggerZones() {
        safeRemoveView(centerZoneView); centerZoneView = null;
        safeRemoveView(leftZoneView); leftZoneView = null;
        safeRemoveView(rightZoneView); rightZoneView = null;

        boolean visible = Prefs.isZoneVisible(this);

        if (Prefs.isZoneEnabled(this)) {
            centerZoneView = createZoneView(
                    Prefs.getZoneWidthDp(this),
                    Prefs.getZoneHeightDp(this),
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL,
                    visible ? Color.argb(105, 79, 195, 247) : Color.argb(1, 255, 255, 255),
                    this::triggerCapture
            );
        }

        if (Prefs.isLeftEnabled(this)) {
            leftZoneView = createZoneView(
                    Prefs.getLeftWidthDp(this),
                    Prefs.getLeftHeightDp(this),
                    Gravity.BOTTOM | Gravity.START,
                    visible ? Color.argb(105, 76, 175, 80) : Color.argb(1, 255, 255, 255),
                    () -> launchAppByPackage(Prefs.getLeftPkg(this))
            );
        }

        if (Prefs.isRightEnabled(this)) {
            rightZoneView = createZoneView(
                    Prefs.getRightWidthDp(this),
                    Prefs.getRightHeightDp(this),
                    Gravity.BOTTOM | Gravity.END,
                    visible ? Color.argb(105, 255, 152, 0) : Color.argb(1, 255, 255, 255),
                    () -> launchAppByPackage(Prefs.getRightPkg(this))
            );
        }
    }

    private View createZoneView(int widthDp, int heightDp, int gravity, int bgColor, Runnable onLongPress) {
        float density = getResources().getDisplayMetrics().density;
        int widthPx = (int) (widthDp * density);
        int heightPx = (int) (heightDp * density);
        float cancelSlopPx = MOVE_CANCEL_DP * density;

        View view = new View(this);
        view.setBackgroundColor(bgColor);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                widthPx,
                heightPx,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
        );
        params.gravity = gravity;

        final float[] downPos = new float[2];
        final boolean[] triggered = new boolean[1];
        final Runnable task = () -> {
            triggered[0] = true;
            onLongPress.run();
        };

        view.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    triggered[0] = false;
                    downPos[0] = event.getRawX();
                    downPos[1] = event.getRawY();
                    handler.postDelayed(task, LONG_PRESS_MS);
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float dx = Math.abs(event.getRawX() - downPos[0]);
                    float dy = Math.abs(event.getRawY() - downPos[1]);
                    if (dx > cancelSlopPx || dy > cancelSlopPx) {
                        handler.removeCallbacks(task);
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(task);
                    return triggered[0];
            }
            return false;
        });

        windowManager.addView(view, params);
        return view;
    }

    // ==================== ЖИВОЙ ПЕРЕВОД С ПРОКРУТКОЙ ====================

    private void startLiveTranslateMode() {
        stopLiveTranslateMode();
        liveTranslateActive = true;

        float d = getResources().getDisplayMetrics().density;

        liveTranslationView = new LiveTranslationView(this);
        WindowManager.LayoutParams overlayLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
        );
        overlayLp.gravity = Gravity.TOP | Gravity.START;
        overlayLp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        overlayLp.setFitInsetsTypes(0);
        windowManager.addView(liveTranslationView, overlayLp);

        // Компактная перетаскиваемая плашка внизу справа (удобно под большой палец)
        liveControlPill = new LinearLayout(this);
        liveControlPill.setOrientation(LinearLayout.HORIZONTAL);
        liveControlPill.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#E0161D28"));
        bg.setCornerRadius(22 * d);
        bg.setStroke((int) (1.2f * d), Color.parseColor("#994FC3F7"));
        liveControlPill.setBackground(bg);
        liveControlPill.setPadding((int) (12 * d), (int) (7 * d), (int) (10 * d), (int) (7 * d));

        liveStatusText = new TextView(this);
        String langShort = TranslationHelper.getLangShortName(Prefs.getSourceLang(this));
        liveStatusText.setText(langShort);
        liveStatusText.setTextColor(Color.parseColor("#E2E8F0"));
        liveStatusText.setTextSize(12);
        liveStatusText.setTypeface(Typeface.DEFAULT_BOLD);
        liveControlPill.addView(liveStatusText);

        TextView btnStop = new TextView(this);
        btnStop.setText("  ✕");
        btnStop.setTextColor(Color.parseColor("#4FC3F7"));
        btnStop.setTextSize(15);
        btnStop.setTypeface(Typeface.DEFAULT_BOLD);
        liveControlPill.addView(btnStop);

        livePillParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        livePillParams.gravity = Gravity.BOTTOM | Gravity.END;
        livePillParams.x = (int) (14 * d);
        livePillParams.y = (int) (88 * d);

        // Перетаскивание плашки пальцем; короткий тап — выход из режима
        final float[] startTouch = new float[2];
        final int[] startPos = new int[2];
        final boolean[] moved = new boolean[1];
        liveControlPill.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    startTouch[0] = event.getRawX();
                    startTouch[1] = event.getRawY();
                    startPos[0] = livePillParams.x;
                    startPos[1] = livePillParams.y;
                    moved[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - startTouch[0];
                    float dy = event.getRawY() - startTouch[1];
                    if (Math.hypot(dx, dy) > 10 * d) {
                        moved[0] = true;
                        livePillParams.x = Math.max(0, (int) (startPos[0] - dx));
                        livePillParams.y = Math.max(0, (int) (startPos[1] - dy));
                        try {
                            windowManager.updateViewLayout(liveControlPill, livePillParams);
                        } catch (Exception ignored) {}
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!moved[0]) {
                        stopLiveTranslateMode();
                    }
                    return true;
            }
            return false;
        });

        windowManager.addView(liveControlPill, livePillParams);
        scheduleLiveTranslateCapture(260);
    }

    private void stopLiveTranslateMode() {
        liveTranslateActive = false;
        liveCaptureInProgress = false;
        handler.removeCallbacks(liveCaptureRunnable);
        safeRemoveView(liveTranslationView); liveTranslationView = null;
        safeRemoveView(liveControlPill); liveControlPill = null;
        liveStatusText = null;
    }

    private void scheduleLiveTranslateCapture(long delayMs) {
        if (!liveTranslateActive) return;
        handler.removeCallbacks(liveCaptureRunnable);
        long now = SystemClock.uptimeMillis();
        long waitForCooldown = Math.max(0, (lastLiveCaptureMs + LIVE_MIN_INTERVAL_MS) - now);
        handler.postDelayed(liveCaptureRunnable, Math.max(delayMs, waitForCooldown));
    }

    private void performLiveTranslateCapture() {
        if (!liveTranslateActive || liveCaptureInProgress) return;
        liveCaptureInProgress = true;
        lastLiveCaptureMs = SystemClock.uptimeMillis();

        // Прячем слой перевода и плашку заранее (110 мс), чтобы они гарантированно не попали в скриншот
        if (liveTranslationView != null) liveTranslationView.setVisibility(View.INVISIBLE);
        if (liveControlPill != null) liveControlPill.setVisibility(View.INVISIBLE);

        handler.postDelayed(() -> {
            if (!liveTranslateActive) {
                liveCaptureInProgress = false;
                return;
            }
            takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override
                public void onSuccess(@NonNull ScreenshotResult result) {
                    if (liveControlPill != null) liveControlPill.setVisibility(View.VISIBLE);
                    HardwareBuffer buffer = result.getHardwareBuffer();
                    Bitmap softBitmap = null;
                    try {
                        Bitmap hwBitmap = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
                        if (hwBitmap != null) {
                            softBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false);
                            hwBitmap.recycle();
                        }
                    } finally {
                        buffer.close();
                    }

                    if (softBitmap == null || !liveTranslateActive) {
                        liveCaptureInProgress = false;
                        return;
                    }
                    processLiveScreenshot(softBitmap);
                }

                @Override
                public void onFailure(int errorCode) {
                    liveCaptureInProgress = false;
                    if (liveControlPill != null) liveControlPill.setVisibility(View.VISIBLE);
                    if (liveTranslationView != null) liveTranslationView.setVisibility(View.VISIBLE);
                }
            });
        }, 110);
    }

    private int sampleCleanBackground(Bitmap bmp, Rect r) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int x1 = Math.max(0, Math.min(w - 1, r.left - 4));
        int y1 = Math.max(0, Math.min(h - 1, r.top - 4));
        return bmp.getPixel(x1, y1);
    }

    private void processLiveScreenshot(Bitmap bitmap) {
        int statusBarSkipPx = (int) (36 * getResources().getDisplayMetrics().density);
        TextRecognizer recognizer = TextRecognition.getClient(
                new ChineseTextRecognizerOptions.Builder().build());
        InputImage image = InputImage.fromBitmap(bitmap, 0);

        recognizer.process(image)
                .addOnSuccessListener(result -> {
                    List<OverlayView.TextBlockItem> blocks = new ArrayList<>();
                    for (Text.TextBlock block : result.getTextBlocks()) {
                        Rect box = block.getBoundingBox();
                        if (box != null && box.bottom > statusBarSkipPx && !block.getText().trim().isEmpty()) {
                            blocks.add(new OverlayView.TextBlockItem(block.getText().trim(), box));
                        }
                    }

                    if (blocks.isEmpty() || !liveTranslateActive) {
                        bitmap.recycle();
                        liveCaptureInProgress = false;
                        if (liveTranslationView != null) {
                            liveTranslationView.clearBlocks();
                            liveTranslationView.setVisibility(View.VISIBLE);
                        }
                        return;
                    }

                    translateExecutor.execute(() -> {
                        TranslationHelper.translateBlocks(ScreenTriggerService.this, blocks);
                        List<LiveTranslationView.LiveBlock> liveBlocks = new ArrayList<>();
                        int w = bitmap.getWidth();
                        int h = bitmap.getHeight();
                        for (OverlayView.TextBlockItem item : blocks) {
                            int bgColor = sampleCleanBackground(bitmap, item.bitmapRect);
                            liveBlocks.add(new LiveTranslationView.LiveBlock(item.translatedText, item.bitmapRect, bgColor));
                        }
                        bitmap.recycle();

                        handler.post(() -> {
                            liveCaptureInProgress = false;
                            if (liveTranslateActive && liveTranslationView != null) {
                                liveTranslationView.setBlocks(liveBlocks, w, h);
                                liveTranslationView.setVisibility(View.VISIBLE);
                            }
                        });
                    });
                })
                .addOnFailureListener(e -> {
                    bitmap.recycle();
                    liveCaptureInProgress = false;
                    if (liveTranslationView != null) liveTranslationView.setVisibility(View.VISIBLE);
                });
    }

    private void launchAppByPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        vibrateShort();
        Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
        }
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();

        // Кнопка «Назад» / системный жест «Назад» выходит из режима живого перевода
        if (liveTranslateActive && code == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                stopLiveTranslateMode();
            }
            return true;
        }

        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) {
            return super.onKeyEvent(event);
        }

        int action = event.getAction();
        long now = SystemClock.uptimeMillis();

        if (action == KeyEvent.ACTION_DOWN) {
            if (code == KeyEvent.KEYCODE_VOLUME_UP) volUpPressed = true;
            if (code == KeyEvent.KEYCODE_VOLUME_DOWN) volDownPressed = true;

            if (Prefs.isVolBoth(this) && volUpPressed && volDownPressed) {
                volUpPressed = false;
                volDownPressed = false;
                triggerCapture();
                return true;
            }

            if (code == KeyEvent.KEYCODE_VOLUME_UP && Prefs.isVolUpDouble(this)) {
                if (now - lastVolUpTime <= DOUBLE_PRESS_WINDOW_MS) {
                    lastVolUpTime = 0;
                    triggerCapture();
                    return true;
                }
                lastVolUpTime = now;
            }

            if (code == KeyEvent.KEYCODE_VOLUME_DOWN && Prefs.isVolDownDouble(this)) {
                if (now - lastVolDownTime <= DOUBLE_PRESS_WINDOW_MS) {
                    lastVolDownTime = 0;
                    triggerCapture();
                    return true;
                }
                lastVolDownTime = now;
            }
        } else if (action == KeyEvent.ACTION_UP) {
            if (code == KeyEvent.KEYCODE_VOLUME_UP) volUpPressed = false;
            if (code == KeyEvent.KEYCODE_VOLUME_DOWN) volDownPressed = false;
        }

        return super.onKeyEvent(event);
    }

    private void triggerCapture() {
        if (liveTranslateActive) {
            stopLiveTranslateMode();
        }
        vibrateShort();
        captureAndOpenOverlay();
    }

    private void vibrateShort() {
        Vibrator vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator != null && vibrator.hasVibrator()) {
            vibrator.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE));
        }
    }

    private void captureAndOpenOverlay() {
        takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
            @Override
            public void onSuccess(@NonNull ScreenshotResult result) {
                HardwareBuffer buffer = result.getHardwareBuffer();
                try {
                    Bitmap hwBitmap = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
                    if (hwBitmap != null) {
                        Bitmap softBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false);
                        hwBitmap.recycle();
                        ScreenshotHolder.setBitmap(softBitmap);

                        Intent intent = new Intent(ScreenTriggerService.this, OverlayActivity.class);
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                        startActivity(intent);
                    }
                } finally {
                    buffer.close();
                }
            }

            @Override
            public void onFailure(int errorCode) {}
        });
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!liveTranslateActive || event == null) return;
        CharSequence pkg = event.getPackageName();
        if (pkg != null && getPackageName().equals(pkg.toString())) return;

        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (liveTranslationView != null) liveTranslationView.clearBlocks();
            scheduleLiveTranslateCapture(LIVE_DEBOUNCE_MS);
        }
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        super.onDestroy();
        stopLiveTranslateMode();
        translateExecutor.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        try {
            unregisterReceiver(serviceReceiver);
        } catch (Exception ignored) {}
        safeRemoveView(centerZoneView);
        safeRemoveView(leftZoneView);
        safeRemoveView(rightZoneView);
    }
}
