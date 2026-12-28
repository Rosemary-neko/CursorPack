package io.github.yg.cursorpack.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Animated cursor preview view showing exact hotspot alignment (red crosshair = click point). */
public class CursorPreviewView extends View {
    public static class Model {
        public Bitmap[] frames;
        public float hotX, hotY;
        public int durationMs;
    }

    private final List<Model> models = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint guidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private long startAt = 0;
    private boolean running = false;

    private final Runnable step = new Runnable() {
        @Override public void run() {
            if (!running) return;
            invalidate();
            int delay = 100;
            for (Model m : models) {
                if (m.frames != null && m.frames.length > 1) {
                    delay = Math.min(delay, Math.max(10, m.durationMs));
                }
            }
            // Keep ticks near the fastest frame interval so speed changes are reflected.
            handler.postDelayed(this, Math.max(16, Math.min(delay, 50)));
        }
    };

    public CursorPreviewView(Context context) { super(context); init(); }
    public CursorPreviewView(Context context, AttributeSet attrs) { super(context, attrs); init(); }

    private void init() {
        guidePaint.setStyle(Paint.Style.STROKE);
        guidePaint.setStrokeWidth(1.5f);
        guidePaint.setColor(Color.argb(110, 239, 83, 80));
    }

    public void setModels(List<Model> list) {
        models.clear();
        if (list != null) models.addAll(list);
        startAt = SystemClock.uptimeMillis();
        if (running) {
            handler.removeCallbacks(step);
            handler.post(step);
        }
        invalidate();
    }

    public void clearModels() {
        models.clear();
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        startAt = SystemClock.uptimeMillis();
        handler.post(step);
    }

    @Override protected void onDetachedFromWindow() {
        running = false;
        handler.removeCallbacks(step);
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        // Subtle checkerboard tile background so white/black cursors both visible
        int tile = Math.max(8, w / 24);
        Paint bgA = new Paint(); bgA.setColor(Color.parseColor("#FFECEFF3"));
        Paint bgB = new Paint(); bgB.setColor(Color.parseColor("#FFDDE2EA"));
        for (int y = 0; y < h; y += tile) {
            for (int x = 0; x < w; x += tile) {
                canvas.drawRect(x, y, x + tile, y + tile, ((x / tile + y / tile) % 2 == 0) ? bgA : bgB);
            }
        }
        if (models.isEmpty()) return;

        float cellW = (float) w / models.size();
        for (int i = 0; i < models.size(); i++) {
            Model m = models.get(i);
            if (m.frames == null || m.frames.length == 0) continue;
            Bitmap b = m.frames[0];
            if (m.frames.length > 1) {
                // Time-based frame selection: actual playback speed follows durationMs exactly,
                // independent of the handler tick rate.
                long dur = Math.max(10, m.durationMs);
                long elapsed = SystemClock.uptimeMillis() - startAt;
                int idx = (int) ((elapsed / dur) % m.frames.length);
                b = m.frames[idx];
            }
            float cx = i * cellW + cellW * 0.5f;
            float cy = h * 0.5f;
            // Draw bitmap so hotspot lands at (cx, cy)
            float left = cx - m.hotX;
            float top = cy - m.hotY;
            canvas.drawBitmap(b, left, top, paint);
            // Crosshair at hotspot
            canvas.drawLine(cx - 14, cy, cx + 14, cy, guidePaint);
            canvas.drawLine(cx, cy - 14, cx, cy + 14, guidePaint);
        }
    }
}
