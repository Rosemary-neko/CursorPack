package io.github.yg.cursorpack.parser;

/** Pure-Java decoded cursor/animation frames, independent of Android Bitmap. */
public final class CursorImage {
    public final int width;
    public final int height;
    public final float hotSpotX;
    public final float hotSpotY;
    /** Per-frame duration in milliseconds (Android PointerIcon uses one uniform duration). */
    public final int durationMs;
    /** Each frame is width*height ARGB pixels. */
    public final int[][] frames;

    public CursorImage(int width, int height, float hotSpotX, float hotSpotY,
                       int durationMs, int[][] frames) {
        if (frames == null || frames.length == 0) {
            throw new IllegalArgumentException("frames must not be empty");
        }
        this.width = width;
        this.height = height;
        this.hotSpotX = hotSpotX;
        this.hotSpotY = hotSpotY;
        this.durationMs = Math.max(10, durationMs);
        this.frames = frames;
    }

    public int frameCount() {
        return frames.length;
    }

    public boolean isAnimated() {
        return frames.length > 1;
    }
}
