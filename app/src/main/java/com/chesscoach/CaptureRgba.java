package com.chesscoach;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/** One owned ARGB array. No view of the capture plane escapes Image.close(). */
final class CaptureRgba {
    final int width;
    final int height;
    final int[] argb;
    final boolean opaque;

    private CaptureRgba(int width, int height, int[] argb, boolean opaque) {
        this.width = width;
        this.height = height;
        this.argb = argb;
        this.opaque = opaque;
    }

    static CaptureRgba read(ByteBuffer plane, int width, int height, int rowStride, int pixelStride) {
        if (width < 1 || height < 1 || pixelStride < 4 || rowStride <= 0) {
            throw new IllegalArgumentException("Invalid RGBA geometry");
        }
        long usedRow = (width - 1L) * pixelStride + 4L;
        // Android need not expose the padding beyond the last visible pixel.
        if (usedRow > rowStride || (height - 1L) * rowStride + usedRow > plane.remaining()) {
            throw new IllegalArgumentException("Incomplete RGBA plane");
        }
        int outW = Math.min(width, 1280);
        float scale = (float) width / outW;
        int outH = Math.max(1, (int) Math.ceil(height / scale));
        int[] pixels = new int[outW * outH];
        boolean opaque = true;

        // The capture reader already limits the long edge. Read a packed
        // frame in one bulk operation, or just the visible part of each row.
        if (width == outW && pixelStride == 4 && rowStride % 4 == 0) {
            IntBuffer words = plane.slice().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
            if (rowStride == outW * 4) {
                words.get(pixels);
            } else {
                for (int y = 0; y < outH; y++) {
                    words.position(y * (rowStride / 4));
                    words.get(pixels, y * outW, outW);
                }
            }
            convertAbgr(pixels);
            opaque = isOpaque(pixels);
        } else {
            // Preserve the previous nearest-neighbour sampling for larger sources
            // and read only RGBA for nonstandard strides.
            int base = plane.position();
            for (int y = 0; y < outH; y++) {
                int row = base + Math.min(height - 1, (int) (y * scale)) * rowStride;
                for (int x = 0; x < outW; x++) {
                    int pos = row + Math.min(width - 1, (int) (x * scale)) * pixelStride;
                    int argb = (plane.get(pos + 3) << 24) | ((plane.get(pos) & 255) << 16)
                            | ((plane.get(pos + 1) & 255) << 8) | (plane.get(pos + 2) & 255);
                    pixels[y * outW + x] = argb;
                    if ((argb >>> 24) != 255) opaque = false;
                }
            }
        }
        return new CaptureRgba(outW, outH, pixels, opaque);
    }

    private static void convertAbgr(int[] pixels) {
        for (int i = 0; i < pixels.length; i++) {
            int abgr = pixels[i];
            pixels[i] = (abgr & 0xff00ff00) | ((abgr & 255) << 16) | ((abgr >>> 16) & 255);
        }
    }

    private static boolean isOpaque(int[] pixels) {
        for (int argb : pixels) if ((argb >>> 24) != 255) return false;
        return true;
    }
}
