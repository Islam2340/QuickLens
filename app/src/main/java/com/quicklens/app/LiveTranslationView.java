package com.quicklens.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

public class LiveTranslationView extends View {

    public static class LiveBlock {
        public final String translatedText;
        public final Rect bitmapRect;
        public final int bgColor;

        public LiveBlock(String translatedText, Rect bitmapRect, int bgColor) {
            this.translatedText = translatedText;
            this.bitmapRect = bitmapRect;
            this.bgColor = bgColor;
        }
    }

    private final List<LiveBlock> blocks = new ArrayList<>();
    private int sourceWidth = 1;
    private int sourceHeight = 1;

    private final Paint bgFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    public LiveTranslationView(Context context) {
        super(context);
        bgFillPaint.setStyle(Paint.Style.FILL);
    }

    public void setBlocks(List<LiveBlock> newBlocks, int bmpWidth, int bmpHeight) {
        blocks.clear();
        if (newBlocks != null) blocks.addAll(newBlocks);
        this.sourceWidth = Math.max(1, bmpWidth);
        this.sourceHeight = Math.max(1, bmpHeight);
        invalidate();
    }

    public void clearBlocks() {
        if (!blocks.isEmpty()) {
            blocks.clear();
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (blocks.isEmpty() || getWidth() == 0 || getHeight() == 0) return;

        float sx = (float) getWidth() / sourceWidth;
        float sy = (float) getHeight() / sourceHeight;

        for (LiveBlock item : blocks) {
            if (item.translatedText == null || item.translatedText.trim().isEmpty()) continue;

            RectF viewRect = new RectF(
                    item.bitmapRect.left * sx,
                    item.bitmapRect.top * sy,
                    item.bitmapRect.right * sx,
                    item.bitmapRect.bottom * sy
            );

            bgFillPaint.setColor(item.bgColor);
            float pad = 5f;
            RectF padded = new RectF(
                    Math.max(0, viewRect.left - pad),
                    Math.max(0, viewRect.top - pad),
                    Math.min(getWidth(), viewRect.right + pad),
                    Math.min(getHeight(), viewRect.bottom + pad)
            );
            canvas.drawRoundRect(padded, 8f, 8f, bgFillPaint);

            double luminance = (0.299 * Color.red(item.bgColor)
                    + 0.587 * Color.green(item.bgColor)
                    + 0.114 * Color.blue(item.bgColor)) / 255.0;
            textPaint.setColor(luminance > 0.5 ? Color.BLACK : Color.WHITE);

            int boxW = Math.max(20, (int) viewRect.width());
            int boxH = Math.max(20, (int) viewRect.height());
            float textSize = Math.min(46f, Math.max(18f, boxH * 0.65f));

            StaticLayout layout;
            while (true) {
                textPaint.setTextSize(textSize);
                layout = StaticLayout.Builder
                        .obtain(item.translatedText, 0, item.translatedText.length(), textPaint, boxW)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setIncludePad(false)
                        .build();
                if (layout.getHeight() <= boxH + 12 || textSize <= 15f) break;
                textSize -= 2f;
            }

            canvas.save();
            canvas.translate(viewRect.left, viewRect.top);
            layout.draw(canvas);
            canvas.restore();
        }
    }
}
