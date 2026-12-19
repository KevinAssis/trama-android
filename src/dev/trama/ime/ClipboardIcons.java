package dev.trama.ime;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

final class ClipboardIcons {
    private ClipboardIcons() {}

    static void draw(Canvas canvas, Paint paint, String action, float x, float y, float size) {
        int saved = canvas.save();
        canvas.translate(x - size / 2, y - size / 2);
        canvas.scale(size / 24, size / 24);
        paint.setStrokeWidth(1.8f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        if (Corners.COPY.equals(action)) {
            canvas.drawRoundRect(8, 7, 21, 22, 2, 2, paint);
            canvas.drawLine(4, 17, 4, 3, paint);
            canvas.drawLine(4, 3, 16, 3, paint);
        } else if (Corners.PASTE.equals(action)) {
            canvas.drawRoundRect(4, 5, 20, 22, 2, 2, paint);
            canvas.drawRoundRect(8, 2, 16, 8, 2, 2, paint);
            canvas.drawLine(8, 13, 16, 13, paint);
            canvas.drawLine(8, 17, 16, 17, paint);
        } else {
            canvas.drawCircle(6, 6, 3, paint);
            canvas.drawCircle(6, 18, 3, paint);
            canvas.drawLine(8.5f, 8.5f, 21, 21, paint);
            canvas.drawLine(8.5f, 15.5f, 21, 3, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        canvas.restoreToCount(saved);
    }

    static Drawable icon(String action, int color) {
        return new Drawable() {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            {
                paint.setColor(color);
            }

            @Override public void draw(Canvas canvas) {
                var box = getBounds();
                ClipboardIcons.draw(canvas, paint, action, box.exactCenterX(), box.exactCenterY(),
                    Math.min(box.width(), box.height()));
            }
            @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }
}
