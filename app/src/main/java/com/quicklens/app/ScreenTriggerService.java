package com.quicklens.app;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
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
import androidx.annotation.NonNull;

public class ScreenTriggerService extends AccessibilityService {

    private WindowManager windowManager;
    private View centerZoneView;
    private View leftZoneView;
    private View rightZoneView;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private static final long LONG_PRESS_MS = 450;
    private static final float MOVE_CANCEL_DP = 18f;
    private static final long DOUBLE_PRESS_WINDOW_MS = 380;

    private long lastVolUpTime = 0;
    private long lastVolDownTime = 0;
    private boolean volUpPressed = false;
    private boolean volDownPressed = false;

    private final BroadcastReceiver settingsReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateAllTriggerZones();
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        IntentFilter filter = new IntentFilter(Prefs.ACTION_RELOAD_SETTINGS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(settingsReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(settingsReceiver, filter);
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
    public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        try {
            unregisterReceiver(settingsReceiver);
        } catch (Exception ignored) {}
        safeRemoveView(centerZoneView);
        safeRemoveView(leftZoneView);
        safeRemoveView(rightZoneView);
    }
}
