package com.quicklens.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

public class OverlayView extends View {

    public static class TextBlockItem {
        public final String originalText;
        public String translatedText;
        public final Rect bitmapRect;

        public TextBlockItem(String text, Rect rect) {
            this.originalText = text;
            this.bitmapRect = rect;
        }
    }

    public interface OnInteractionListener {
        void onTextBlockTapped(TextBlockItem item);
        void onEmptyTapped();
        void onRegionCircled(Bitmap croppedBitmap);
        default void onBackGesture() {}
    }

    private Bitmap screenshot;
    private final List<TextBlockItem> textBlocks = new ArrayList<>();
    private TextBlockItem selectedBlock = null;
    private boolean showTranslation = false;
    private OnInteractionListener listener;

    private final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selectedBoxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lassoPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lassoGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint translationTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private final Path lassoPath = new Path();
    private final RectF lassoBounds = new RectF();
    private float startX, startY;
    private boolean isDragging = false;
    private boolean isEdgeBackSwipe = false;
    private boolean backTriggered = false;

    public OverlayView(Context context) {
        super(context);

        boxPaint.setColor(Color.argb(42, 255, 255, 255));
        boxPaint.setStyle(Paint.Style.FILL);

        selectedBoxPaint.setColor(Color.argb(110, 79, 195, 247));
        selectedBoxPaint.setStyle(Paint.Style.FILL);

        lassoGlowPaint.setColor(Color.argb(125, 79, 195, 247));
        lassoGlowPaint.setStyle(Paint.Style.STROKE);
        lassoGlowPaint.setStrokeWidth(26f);
        lassoGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        lassoGlowPaint.setStrokeJoin(Paint.Join.ROUND);

        lassoPaint.setColor(Color.WHITE);
        lassoPaint.setStyle(Paint.Style.STROKE);
        lassoPaint.setStrokeWidth(9f);
        lassoPaint.setStrokeCap(Paint.Cap.ROUND);
        lassoPaint.setStrokeJoin(Paint.Join.ROUND);

        bgFillPaint.setStyle(Paint.Style.FILL);
    }

    public void setScreenshot(Bitmap bitmap) {
        this.screenshot = bitmap;
        invalidate();
    }

    public void setTextBlocks(List<TextBlockItem> blocks) {
        this.textBlocks.clear();
        this.textBlocks.addAll(blocks);
        invalidate();
    }

    public List<TextBlockItem> getTextBlocks() {
        return textBlocks;
    }

    public void clearSelection() {
        selectedBlock = null;
        invalidate();
    }

    public void setShowTranslation(boolean show) {
        this.showTranslation = show;
        invalidate();
    }

    public boolean isShowTranslation() {
        return showTranslation;
    }

    public void setOnInteractionListener(OnInteractionListener listener) {
        this.listener = listener;
    }

    private RectF mapBitmapRectToView(Rect r) {
        if (screenshot == null || getWidth() == 0 || getHeight() == 0) return new RectF();
        float sx = (float) getWidth() / screenshot.getWidth();
        float sy = (float) getHeight() / screenshot.getHeight();
        return new RectF(r.left * sx, r.top * sy, r.right * sx, r.bottom * sy);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (screenshot == null || screenshot.isRecycled()) return;

        canvas.drawBitmap(screenshot, null, new Rect(0, 0, getWidth(), getHeight()), null);

        if (showTranslation) {
            drawTranslations(canvas);
        } else {
            for (TextBlockItem item : textBlocks) {
                RectF r = mapBitmapRectToView(item.bitmapRect);
                canvas.drawRoundRect(r, 10f, 10f, item == selectedBlock ? selectedBoxPaint : boxPaint);
            }
        }

        if (isDragging) {
            canvas.drawPath(lassoPath, lassoGlowPaint);
            canvas.drawPath(lassoPath, lassoPaint);
        }
    }

    private void drawTranslations(Canvas canvas) {
        for (TextBlockItem item : textBlocks) {
            if (item.translatedText == null || item.translatedText.trim().isEmpty()) continue;

            RectF viewRect = mapBitmapRectToView(item.bitmapRect);
            int bgColor = sampleBackgroundColor(item.bitmapRect);
            bgFillPaint.setColor(bgColor);

            float pad = 6f;
            RectF padded = new RectF(
                    Math.max(0, viewRect.left - pad),
                    Math.max(0, viewRect.top - pad),
                    Math.min(getWidth(), viewRect.right + pad),
                    Math.min(getHeight(), viewRect.bottom + pad)
            );
            canvas.drawRoundRect(padded, 10f, 10f, bgFillPaint);

            double luminance = (0.299 * Color.red(bgColor)
                    + 0.587 * Color.green(bgColor)
                    + 0.114 * Color.blue(bgColor)) / 255.0;
            translationTextPaint.setColor(luminance > 0.5 ? Color.BLACK : Color.WHITE);

            int boxW = Math.max(20, (int) viewRect.width());
            int boxH = Math.max(20, (int) viewRect.height());
            float textSize = Math.min(48f, Math.max(20f, boxH * 0.65f));

            StaticLayout layout;
            while (true) {
                translationTextPaint.setTextSize(textSize);
                layout = StaticLayout.Builder
                        .obtain(item.translatedText, 0, item.translatedText.length(), translationTextPaint, boxW)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setIncludePad(false)
                        .build();
                if (layout.getHeight() <= boxH + 12 || textSize <= 16f) break;
                textSize -= 2f;
            }

            canvas.save();
            canvas.translate(viewRect.left, viewRect.top);
            layout.draw(canvas);
            canvas.restore();
        }
    }

    private int sampleBackgroundColor(Rect r) {
        int x = Math.max(0, Math.min(screenshot.getWidth() - 1, r.left));
        int y = Math.max(0, Math.min(screenshot.getHeight() - 1, r.top));
        return screenshot.getPixel(x, y);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (screenshot == null) return false;
        float density = getResources().getDisplayMetrics().density;
        float edgeMarginPx = 30f * density;
        float backThresholdPx = 42f * density;

        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                startX = event.getX();
                startY = event.getY();
                isDragging = false;
                backTriggered = false;
                isEdgeBackSwipe = (startX <= edgeMarginPx) || (startX >= getWidth() - edgeMarginPx);
                lassoPath.reset();
                if (!isEdgeBackSwipe) {
                    lassoPath.moveTo(startX, startY);
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                float x = event.getX();
                float y = event.getY();
                if (isEdgeBackSwipe) {
                    if (!backTriggered) {
                        float dx = Math.abs(x - startX);
                        float dy = Math.abs(y - startY);
                        boolean inward = (startX <= edgeMarginPx && x > startX)
                                || (startX >= getWidth() - edgeMarginPx && x < startX);
                        if (inward && dx > backThresholdPx && dx > dy * 1.2f) {
                            backTriggered = true;
                            if (listener != null) listener.onBackGesture();
                        }
                    }
                    return true;
                }
                if (!isDragging && Math.hypot(x - startX, y - startY) > 28f) {
                    isDragging = true;
                    selectedBlock = null;
                }
                if (isDragging) {
                    lassoPath.lineTo(x, y);
                    invalidate();
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (isEdgeBackSwipe) {
                    isEdgeBackSwipe = false;
                    if (!backTriggered && event.getAction() == MotionEvent.ACTION_UP) {
                        handleTap(event.getX(), event.getY());
                    }
                    backTriggered = false;
                    return true;
                }
                if (isDragging) {
                    isDragging = false;
                    lassoPath.computeBounds(lassoBounds, true);
                    lassoPath.reset();
                    invalidate();
                    if (event.getAction() == MotionEvent.ACTION_UP) {
                        cropAndEmit(lassoBounds);
                    }
                } else if (event.getAction() == MotionEvent.ACTION_UP) {
                    handleTap(event.getX(), event.getY());
                }
                return true;
        }
        return super.onTouchEvent(event);
    }

    private void handleTap(float x, float y) {
        for (TextBlockItem item : textBlocks) {
            if (mapBitmapRectToView(item.bitmapRect).contains(x, y)) {
                selectedBlock = item;
                invalidate();
                if (listener != null) listener.onTextBlockTapped(item);
                return;
            }
        }
        selectedBlock = null;
        invalidate();
        if (listener != null) listener.onEmptyTapped();
    }

    private void cropAndEmit(RectF viewBounds) {
        if (viewBounds.width() < 40 || viewBounds.height() < 40 || listener == null) return;

        float sx = (float) screenshot.getWidth() / getWidth();
        float sy = (float) screenshot.getHeight() / getHeight();

        int left = Math.max(0, (int) (viewBounds.left * sx));
        int top = Math.max(0, (int) (viewBounds.top * sy));
        int width = Math.min(screenshot.getWidth() - left, (int) (viewBounds.width() * sx));
        int height = Math.min(screenshot.getHeight() - top, (int) (viewBounds.height() * sy));

        if (width > 20 && height > 20) {
            Bitmap cropped = Bitmap.createBitmap(screenshot, left, top, width, height);
            listener.onRegionCircled(cropped);
        }
    }
}
