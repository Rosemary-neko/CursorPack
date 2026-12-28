package io.github.yg.cursorpack.parser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Pure-Java Windows .cur and .ani decoder.
 *
 * Format notes (Microsoft RIFFANI / CUR specs):
 *  - .cur: ICONDIR (reserved=0, type=2, count=1..N); ICONDIRENTRY fields wPlanes and wBitCount
 *    carry hotspot X and hotspot Y respectively; dwImageOffset points to a DIB block.
 *  - .ani: RIFF container, form type "ACON":
 *      "anih" chunk (36 bytes): cbSize, cFrames, cSteps, cx, cy, cBitCount, cPlanes, dwJiffies, dwFlags
 *          dwFlags bit 0 (AF_ICON / 0x1) set -> icon chunks are .cur data (with ICONDIR header).
 *          For non-icon .ani, chunks contain raw DIBs (rare for cursors).
 *      "rate" chunk: cSteps uint32 values in jiffies (1 jiffy = 1/60 s).
 *      "seq " chunk (optional): sequence indices into frames (step order != storage order).
 *      LIST chunk of type "fram": contains "icon" subchunks.
 *  - DIB: BITMAPINFOHEADER (biSize >= 40), biHeight is doubled (XOR + AND mask) for CUR resources.
 */
public final class AniCurParser {
    private static final int AF_ICON = 0x0001;
    private static final long DEFAULT_JIFFIES = 6; // 100ms

    private AniCurParser() {}

    public static boolean isCur(byte[] data) {
        return data != null && data.length >= 22 && u16le(data, 0) == 0 && u16le(data, 2) == 2;
    }

    public static boolean isAni(byte[] data) {
        return data != null && data.length >= 12
                && readFourCc(data, 0).equals("RIFF") && readFourCc(data, 8).equals("ACON");
    }

    public static CursorImage parse(byte[] data) throws IOException {
        if (data == null || data.length < 12) throw new IOException("文件太小，不是有效的 .cur / .ani");
        if (isAni(data)) return parseAni(data);
        if (isCur(data)) return parseCur(data);
        // Some packs name a .cur file with .ani extension and vice versa
        if (readFourCc(data, 0).equals("RIFF")) return parseAni(data);
        throw new IOException("无法识别的光标格式（既不是 .cur 也不是 RIFF .ani）");
    }

    /** Decode one .cur resource (or the first image in a multi-image .cur). */
    private static FrameResult decodeCurResource(byte[] cur) throws IOException {
        if (!isCur(cur) || cur.length < 6) throw new IOException("无效的 .cur 文件头");
        int count = u16le(cur, 4);
        if (count < 1) throw new IOException(".cur 内没有图像");
        // Prefer crisp mid-high resolution (~64px) rather than huge 256px or tiny 16px,
        // keeping memory/CPU low while looking sharp on high-density phone displays.
        int bestIdx = 0;
        long bestScore = Long.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            int entry = 6 + i * 16;
            if (entry + 16 > cur.length) break;
            int w = cur[entry] & 0xff;
            int h = cur[entry + 1] & 0xff;
            int sz = u32le(cur, entry + 8);
            int off = u32le(cur, entry + 12);
            int dim = (w == 0 ? 256 : w);
            // Prefer >= 48px entries close to 64px; penalize < 32px heavily
            long score = Math.abs(dim - 64L) + (dim < 32 ? 1000 : 0);
            if (score < bestScore && off > 0 && sz > 0 && off + sz <= cur.length) {
                bestScore = score;
                bestIdx = i;
            }
        }
        int entry = 6 + bestIdx * 16;
        int hx = u16le(cur, entry + 4);
        int hy = u16le(cur, entry + 6);
        int size = u32le(cur, entry + 8);
        int offset = u32le(cur, entry + 12);
        if (offset + size > cur.length) throw new IOException(".cur 图像数据越界");
        byte[] dib = Arrays.copyOfRange(cur, offset, offset + size);
        DecodedDib d = decodeDib(dib);
        // Hotspots stored in original canvas coordinate space; keep clamped.
        float fhx = clampHx(hx, d.width);
        float fhy = clampHy(hy, d.height);
        return new FrameResult(d.width, d.height, fhx, fhy, d.pixels);
    }

    private static CursorImage parseCur(byte[] data) throws IOException {
        FrameResult r = decodeCurResource(data);
        return new CursorImage(r.w, r.h, r.hx, r.hy, 0, new int[][]{r.argb});
    }

    private static CursorImage parseAni(byte[] data) throws IOException {
        int totalSize = u32le(data, 4) + 8;
        if (totalSize > data.length) totalSize = data.length;

        int cFrames = 0, cSteps = 0;
        int jiffyDefault = 1000; // 6 jiffies * 1000 / 60 = 100ms; fallback below
        long jiffiesDefault = DEFAULT_JIFFIES;
        int flags = 0;
        int[] rateJiffies = null;
        int[] seqIndices = null;
        List<byte[]> iconChunks = new ArrayList<>();
        List<byte[]> dibChunks = new ArrayList<>();

        int pos = 12;
        while (pos + 8 <= totalSize) {
            String id = readFourCc(data, pos);
            int size = u32le(data, pos + 4);
            if (size < 0 || pos + 8 + size > totalSize) break;
            int body = pos + 8;
            if ("anih".equals(id) && size >= 36) {
                cFrames = u32le(data, body + 4);
                cSteps = u32le(data, body + 8);
                jiffiesDefault = u32le(data, body + 28);
                flags = u32le(data, body + 32);
            } else if ("rate".equals(id)) {
                int n = size / 4;
                rateJiffies = new int[n];
                for (int i = 0; i < n; i++) rateJiffies[i] = u32le(data, body + i * 4);
            } else if ("seq ".equals(id)) {
                int n = size / 4;
                seqIndices = new int[n];
                for (int i = 0; i < n; i++) seqIndices[i] = u32le(data, body + i * 4);
            } else if ("LIST".equals(id) && size >= 4) {
                String listType = readFourCc(data, body);
                if ("fram".equals(listType)) {
                    int sub = body + 4;
                    int listEnd = body + size;
                    while (sub + 8 <= listEnd) {
                        String sid = readFourCc(data, sub);
                        int ssize = u32le(data, sub + 4);
                        if (ssize < 0 || sub + 8 + ssize > listEnd) break;
                        byte[] chunkData = Arrays.copyOfRange(data, sub + 8, sub + 8 + ssize);
                        if ("icon".equals(sid)) iconChunks.add(chunkData);
                        sub += 8 + ssize + (ssize & 1);
                    }
                }
            }
            pos = body + size + (size & 1);
        }

        List<byte[]> rawFrames = !iconChunks.isEmpty() ? iconChunks : dibChunks;
        if (rawFrames.isEmpty()) throw new IOException(".ani 中没有找到 fram/icon 帧数据");

        // Decode every stored frame first; normalize all frames onto a common canvas size.
        List<FrameResult> decoded = new ArrayList<>();
        int maxW = 1, maxH = 1;
        float hx0 = -1, hy0 = -1;
        for (byte[] chunk : rawFrames) {
            FrameResult fr;
            if (isCur(chunk)) {
                fr = decodeCurResource(chunk);
            } else {
                DecodedDib d = decodeDib(chunk);
                fr = new FrameResult(d.width, d.height, d.width / 2f, d.height / 2f, d.pixels);
            }
            decoded.add(fr);
            maxW = Math.max(maxW, fr.w);
            maxH = Math.max(maxH, fr.h);
            if (hx0 < 0) { hx0 = fr.hx; hy0 = fr.hy; }
        }

        if (seqIndices != null && seqIndices.length > 0) {
            List<FrameResult> ordered = new ArrayList<>();
            for (int idx : seqIndices) {
                if (idx >= 0 && idx < decoded.size()) ordered.add(decoded.get(idx));
            }
            if (!ordered.isEmpty()) decoded = ordered;
        }

        int steps = cSteps > 0 ? cSteps : (seqIndices != null && seqIndices.length > 0 ? seqIndices.length : 1);
        // Compute average per-step duration in ms (Android PointerIcon only supports uniform duration).
        long avgJiffies;
        if (rateJiffies != null && rateJiffies.length > 0) {
            long sum = 0;
            int n = 0;
            int limit = Math.min(rateJiffies.length, steps);
            for (int i = 0; i < limit; i++) {
                if (rateJiffies[i] > 0) { sum += rateJiffies[i]; n++; }
            }
            avgJiffies = n > 0 ? sum / n : jiffiesDefault;
        } else {
            avgJiffies = jiffiesDefault;
        }
        if (avgJiffies <= 0) avgJiffies = DEFAULT_JIFFIES;
        int durationMs = Math.max(10, (int) Math.round(avgJiffies * 1000.0 / 60.0));

        // If cSteps < cFrames (duration spread across frames differently), still play all stored frames
        // with uniform duration; this is standard for animated cursor packs.
        int[][] frames = new int[decoded.size()][];
        for (int i = 0; i < decoded.size(); i++) {
            frames[i] = normalizeFrame(decoded.get(i).argb, decoded.get(i).w, decoded.get(i).h, maxW, maxH);
        }
        float scaleX = (float) maxW / Math.max(1, decoded.get(0).w);
        float scaleY = (float) maxH / Math.max(1, decoded.get(0).h);
        float hx = clampHx(Math.round(hx0 * scaleX), maxW);
        float hy = clampHy(Math.round(hy0 * scaleY), maxH);
        return new CursorImage(maxW, maxH, hx, hy, durationMs, frames);
    }

    private static int[] normalizeFrame(int[] src, int sw, int sh, int dw, int dh) {
        if (sw == dw && sh == dh) return src;
        int[] dst = new int[dw * dh];
        int ox = (dw - sw) / 2;
        int oy = (dh - sh) / 2;
        for (int y = 0; y < sh; y++) {
            System.arraycopy(src, y * sw, dst, (y + oy) * dw + ox, sw);
        }
        return dst;
    }

    private static float clampHx(float hx, int w) {
        return Math.max(0f, Math.min(w - 1f, hx));
    }

    private static float clampHy(float hy, int h) {
        return Math.max(0f, Math.min(h - 1f, hy));
    }

    private static final class FrameResult {
        final int w, h;
        final float hx, hy;
        final int[] argb;
        FrameResult(int w, int h, float hx, float hy, int[] argb) {
            this.w = w; this.h = h; this.hx = hx; this.hy = hy; this.argb = argb;
        }
    }

    private static final class DecodedDib {
        final int width, height;
        final int[] pixels;
        DecodedDib(int w, int h, int[] p) { width = w; height = h; pixels = p; }
    }

    private static DecodedDib decodeDib(byte[] dib) throws IOException {
        if (dib.length < 40) throw new IOException("DIB 头长度不足: " + dib.length);
        int biSize = u32le(dib, 0);
        if (biSize < 40 || biSize > dib.length) throw new IOException("不支持的 DIB 头大小: " + biSize);
        int width = (int) i32le(dib, 4);
        int biHeight = (int) i32le(dib, 8);
        int planes = u16le(dib, 12);
        int bpp = u16le(dib, 14);
        int compression = u32le(dib, 16);
        int clrUsed = biSize >= 36 ? u32le(dib, 32) : 0;

        if (width <= 0 || biHeight == 0) throw new IOException("非法 DIB 尺寸");
        boolean bottomUp = biHeight > 0;
        int absH = Math.abs(biHeight);
        // Cursor/icon DIBs normally store XOR bitmap + AND mask -> biHeight is 2x icon height.
        // But some 32bpp cursors omit the AND mask (biHeight == icon height). Decide by
        // checking whether the data can actually hold a full absH-tall XOR bitmap.
        int rowStrideTmp = ((width * bpp + 31) / 32) * 4;
        int maskStrideTmp = ((width + 31) / 32) * 4;
        int paletteTmp = (bpp <= 8) ? ((clrUsed > 0 ? clrUsed : (1 << bpp)) * 4) : 0;
        int pixOffTmp = biSize + paletteTmp + ((compression == 3 && biSize == 40) ? 12 : 0);
        boolean doubled = false;
        if (absH >= 2 && (absH % 2 == 0)) {
            int fullXorEnd = pixOffTmp + rowStrideTmp * absH;
            int candH = absH / 2;
            int halfWithMaskEnd = pixOffTmp + rowStrideTmp * candH + maskStrideTmp * candH;
            if (dib.length < fullXorEnd && dib.length >= halfWithMaskEnd) doubled = true;
        }
        int height = doubled ? (absH / 2) : absH;
        if (height <= 0 || height > 1024 || width > 1024) throw new IOException("异常光标尺寸 " + width + "x" + height);

        int pixelOffset = biSize;
        int paletteColors = 0;
        if (bpp <= 8) {
            paletteColors = clrUsed > 0 ? clrUsed : (1 << bpp);
            pixelOffset += paletteColors * 4;
        } else if (compression == 3 && biSize == 40) {
            // BITMAPINFOHEADER + BI_BITFIELDS (3 DWORD masks)
            pixelOffset += 12;
        }
        if (pixelOffset >= dib.length) throw new IOException("DIB 像素偏移越界");

        int rowBits = width * bpp;
        int rowStride = ((rowBits + 31) / 32) * 4;
        int xorSize = rowStride * height;
        int maskStride = ((width + 31) / 32) * 4;
        int andOffset = pixelOffset + xorSize;
        boolean hasAndMask = andOffset + maskStride * height <= dib.length;

        int[] out = new int[width * height];
        boolean anyAlpha = false;

        for (int y = 0; y < height; y++) {
            int srcY = bottomUp ? (height - 1 - y) : y;
            int rowOff = pixelOffset + srcY * rowStride;
            for (int x = 0; x < width; x++) {
                int argb = 0;
                if (bpp == 32 && rowOff + x * 4 + 4 <= dib.length) {
                    int p = rowOff + x * 4;
                    int b = dib[p] & 0xff;
                    int g = dib[p + 1] & 0xff;
                    int r = dib[p + 2] & 0xff;
                    int a = dib[p + 3] & 0xff;
                    argb = (a << 24) | (r << 16) | (g << 8) | b;
                    if (a != 0) anyAlpha = true;
                } else if (bpp == 24 && rowOff + x * 3 + 3 <= dib.length) {
                    int p = rowOff + x * 3;
                    int b = dib[p] & 0xff;
                    int g = dib[p + 1] & 0xff;
                    int r = dib[p + 2] & 0xff;
                    argb = 0xFF000000 | (r << 16) | (g << 8) | b;
                } else if (bpp == 8 || bpp == 4 || bpp == 1) {
                    int idx;
                    if (bpp == 8) {
                        idx = dib[rowOff + x] & 0xff;
                    } else if (bpp == 4) {
                        int b = dib[rowOff + x / 2] & 0xff;
                        idx = (x % 2 == 0) ? (b >> 4) : (b & 0x0f);
                    } else {
                        int b = dib[rowOff + x / 8] & 0xff;
                        idx = (b >> (7 - (x % 8))) & 1;
                    }
                    if (idx < paletteColors) {
                        int po = biSize + idx * 4;
                        if (po + 4 <= dib.length) {
                            int b = dib[po] & 0xff, g = dib[po + 1] & 0xff, r = dib[po + 2] & 0xff;
                            argb = 0xFF000000 | (r << 16) | (g << 8) | b;
                        }
                    }
                }
                // Apply AND transparency mask (0 = opaque, 1 = transparent).
                if (hasAndMask) {
                    int mByte = dib[andOffset + srcY * maskStride + x / 8] & 0xff;
                    boolean transparent = ((mByte >> (7 - (x % 8))) & 1) != 0;
                    if (transparent) {
                        // For 32bpp with valid alpha, alpha=0 already handles it; honor AND too.
                        argb = argb & 0x00FFFFFF;
                    }
                }
                out[y * width + x] = argb;
            }
        }

        // Edge case: some 32bpp CURs store alpha=0 everywhere and rely purely on AND mask.
        if (bpp == 32 && !anyAlpha && hasAndMask) {
            for (int y = 0; y < height; y++) {
                int srcY = bottomUp ? (height - 1 - y) : y;
                for (int x = 0; x < width; x++) {
                    int mByte = dib[andOffset + srcY * maskStride + x / 8] & 0xff;
                    boolean transparent = ((mByte >> (7 - (x % 8))) & 1) != 0;
                    int idx = y * width + x;
                    out[idx] = (transparent ? 0 : 0xFF000000) | (out[idx] & 0x00FFFFFF);
                }
            }
        }

        return new DecodedDib(width, height, out);
    }

    public static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static int u16le(byte[] b, int o) {
        if (o < 0 || o + 2 > b.length) throw new IndexOutOfBoundsException("u16@" + o);
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8);
    }

    private static int u32le(byte[] b, int o) {
        return (int) i32le(b, o) & 0xFFFFFFFF;
    }

    private static long i32le(byte[] b, int o) {
        if (o < 0 || o + 4 > b.length) throw new IndexOutOfBoundsException("u32@" + o);
        return ((long) (b[o] & 0xff)) | ((long) (b[o + 1] & 0xff) << 8)
                | ((long) (b[o + 2] & 0xff) << 16) | ((long) (b[o + 3] & 0xff) << 24);
    }

    private static String readFourCc(byte[] b, int o) {
        if (o + 4 > b.length) return "";
        return new String(new byte[]{b[o], b[o + 1], b[o + 2], b[o + 3]}, java.nio.charset.StandardCharsets.ISO_8859_1);
    }
}
