package com.quicklens.app;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import androidx.annotation.NonNull;

public class ScreenTriggerService extends AccessibilityService {

    private WindowManager windowManager;
    private View triggerView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private float downX, downY;
    private boolean isTriggered = false;

    private static final long LONG_PRESS_MS = 450;
    private static final float MOVE_CANCEL_DP = 18f;

    private final Runnable longPressRunnable = () -> {
        isTriggered = true;
        vibrateShort();
        captureAndOpenOverlay();
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        addBottomTriggerZone();
    }

    private void addBottomTriggerZone() {
        float density = getResources().getDisplayMetrics().density;
        int widthPx = (int) (130 * density);
        int heightPx = (int) (26 * density);

        triggerView = new View(this);
        triggerView.setBackgroundColor(Color.argb(1, 255, 255, 255));

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                widthPx,
                heightPx,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;

        float cancelSlopPx = MOVE_CANCEL_DP * density;

        triggerView.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    isTriggered = false;
                    downX = event.getRawX();
                    downY = event.getRawY();
                    handler.postDelayed(longPressRunnable, LONG_PRESS_MS);
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float dx = Math.abs(event.getRawX() - downX);
                    float dy = Math.abs(event.getRawY() - downY);
                    if (dx > cancelSlopPx || dy > cancelSlopPx) {
                        handler.removeCallbacks(longPressRunnable);
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(longPressRunnable);
                    return isTriggered;
            }
            return false;
        });

        windowManager.addView(triggerView, params);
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
            public void onFailure(int errorCode) {
            }
        });
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(longPressRunnable);
        if (triggerView != null && windowManager != null) {
            windowManager.removeView(triggerView);
        }
    }
}
