package com.ahmed.paperbat;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

final class PdfPageView extends View {
    private final RectF bounds = new RectF();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private Bitmap bitmap;
    private List<Path> marks;
    private Path stroke;
    private boolean marking;
    private float zoom = 1f;
    private float offsetX;
    private float offsetY;
    private float touchX;
    private float touchY;

    PdfPageView(Context context) {
        super(context);
        setBackgroundColor(0xFF111214);
    }

    void showPage(List<Path> pageMarks, float pageZoom) {
        bitmap = null;
        marks = pageMarks;
        stroke = null;
        offsetX = 0f;
        offsetY = 0f;
        zoom = pageZoom;
        refreshBounds();
    }

    void setBitmap(Bitmap pageBitmap) {
        bitmap = pageBitmap;
        refreshBounds();
    }

    void setMarking(boolean enabled) {
        marking = enabled;
        stroke = null;
    }

    void setZoom(float value) {
        float ratio = value / zoom;
        offsetX *= ratio;
        offsetY *= ratio;
        zoom = value;
        refreshBounds();
    }

    private void refreshBounds() {
        if (bitmap == null || getWidth() <= 0 || getHeight() <= 0) {
            bounds.setEmpty();
            invalidate();
            return;
        }
        float width = getWidth();
        float height = getHeight();
        float scale = Math.min(width / bitmap.getWidth(), height / bitmap.getHeight()) * zoom;
        float pageWidth = bitmap.getWidth() * scale;
        float pageHeight = bitmap.getHeight() * scale;
        float maxX = Math.max(0f, (pageWidth - width) / 2f);
        float maxY = Math.max(0f, (pageHeight - height) / 2f);
        offsetX = Math.max(-maxX, Math.min(maxX, offsetX));
        offsetY = Math.max(-maxY, Math.min(maxY, offsetY));
        float left = (width - pageWidth) / 2f + offsetX;
        float top = (height - pageHeight) / 2f + offsetY;
        bounds.set(left, top, left + pageWidth, top + pageHeight);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        refreshBounds();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap != null) {
            canvas.drawBitmap(bitmap, null, bounds, paint);
            PdfFiles.drawMarks(canvas, bounds, marks);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (bounds.isEmpty()) {
            return false;
        }
        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (marking && bounds.contains(x, y)) {
                    stroke = new Path();
                    stroke.moveTo(normalize(x, bounds.left, bounds.width()),
                            normalize(y, bounds.top, bounds.height()));
                    marks.add(stroke);
                }
                touchX = x;
                touchY = y;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (marking) {
                    if (stroke != null) {
                        extendStroke(x, y);
                    }
                } else {
                    offsetX += x - touchX;
                    offsetY += y - touchY;
                    refreshBounds();
                }
                touchX = x;
                touchY = y;
                return true;
            case MotionEvent.ACTION_UP:
                if (stroke != null) {
                    if (x == touchX && y == touchY && stroke.isEmpty()) {
                        x += 0.1f;
                    }
                    extendStroke(x, y);
                    stroke = null;
                }
                return performClick();
            case MotionEvent.ACTION_CANCEL:
                stroke = null;
                return true;
            default:
                return true;
        }
    }

    private void extendStroke(float x, float y) {
        stroke.lineTo(normalize(x, bounds.left, bounds.width()),
                normalize(y, bounds.top, bounds.height()));
        invalidate();
    }

    private static float normalize(float position, float origin, float length) {
        return Math.max(0f, Math.min(1f, (position - origin) / length));
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }
}
