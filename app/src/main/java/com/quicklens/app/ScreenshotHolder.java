package com.quicklens.app;

import android.graphics.Bitmap;

public class ScreenshotHolder {
    private static Bitmap currentBitmap;

    public static synchronized void setBitmap(Bitmap bitmap) {
        if (currentBitmap != null && !currentBitmap.isRecycled() && currentBitmap != bitmap) {
            currentBitmap.recycle();
        }
        currentBitmap = bitmap;
    }

    public static synchronized Bitmap getBitmap() {
        return currentBitmap;
    }
}
