package com.chesscoach;

import static org.junit.Assert.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;
import org.junit.Test;

public class CaptureRgbaTest {
    // Scalar oracle mirrors the original byte-by-byte RGBA to ARGB path.
    private static void compare(int w, int h, int stride, int padding, int start, boolean direct) {
        int row = stride * w + padding;
        int end = start + (h - 1) * row + (w - 1) * stride + 4;
        byte[] bytes = new byte[end + 7];
        new Random(184L + w).nextBytes(bytes);
        ByteBuffer raw = direct ? ByteBuffer.allocateDirect(bytes.length) : ByteBuffer.allocate(bytes.length);
        raw.put(bytes);
        ByteBuffer src = raw.asReadOnlyBuffer().order(ByteOrder.BIG_ENDIAN);
        src.position(start);
        src.limit(end);
        CaptureRgba result = CaptureRgba.read(src, w, h, row, stride);
        assertEquals(start, src.position());
        assertEquals(end, src.limit());
        assertEquals(ByteOrder.BIG_ENDIAN, src.order());
        int outW = Math.min(w, 1280);
        float scale = (float) w / outW;
        int outH = (int) Math.ceil(h / scale);
        assertEquals(outW, result.width);
        assertEquals(outH, result.height);
        int[] expected = new int[outW * outH];
        for (int y = 0; y < outH; y++) for (int x = 0; x < outW; x++) {
            int off = start + (int) (y * scale) * row + (int) (x * scale) * stride;
            expected[y * outW + x] = (bytes[off + 3] & 255) << 24 | (bytes[off] & 255) << 16 |
                    (bytes[off + 1] & 255) << 8 | (bytes[off + 2] & 255);
        }
        assertArrayEquals(expected, result.argb);
        assertFalse(result.opaque);
    }

    @Test public void packedAndPaddedRespectStartAndLastVisibleByte() {
        compare(1280, 576, 4, 0, 0, true);
        compare(313, 117, 4, 28, 3, true);
        compare(17, 9, 4, 16, 5, false);
    }

    @Test public void fallbackKeepsStrideAndScaling() {
        compare(25, 18, 6, 1, 3, true);
        compare(33, 19, 4, 3, 2, false);
        compare(1600, 720, 4, 8, 4, true);
    }

    @Test public void opaqueAndMixedChannelsAreIndependentOfSourceLifetime() {
        ByteBuffer src = ByteBuffer.wrap(new byte[]{1,2,3,-1, -1,0,0,-1});
        CaptureRgba first = CaptureRgba.read(src, 2, 1, 8, 4);
        src.put(7, (byte) 0);
        assertArrayEquals(new int[]{0xff010203, 0xffff0000}, first.argb);
        assertTrue(first.opaque);
        assertFalse(CaptureRgba.read(src, 2, 1, 8, 4).opaque);
    }

    @Test public void invalidInputsNeverYieldPartialFrames() {
        ByteBuffer src = ByteBuffer.allocate(16);
        assertThrows(IllegalArgumentException.class, () -> CaptureRgba.read(src, 2, 2, 9, 4));
        assertThrows(IllegalArgumentException.class, () -> CaptureRgba.read(src, 2, 2, 7, 4));
        assertThrows(IllegalArgumentException.class, () -> CaptureRgba.read(src, 2, 2, 8, 3));
        assertThrows(IllegalArgumentException.class, () -> CaptureRgba.read(src, 0, 2, 8, 4));
        assertThrows(IllegalArgumentException.class, () ->
                CaptureRgba.read(src, Integer.MAX_VALUE, 3, 8, 4));
    }
}
