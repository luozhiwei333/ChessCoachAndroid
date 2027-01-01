package com.paddle.ocr.preprocess;

/** Exact layout-only copy from interleaved RGB float pixels to planar CHW. */
final class RecognitionChwPacking {
    private RecognitionChwPacking() {}

    // Conservative desktop-backed subset. Leave larger/other batches on the split path.
    static boolean canUse(int batchSize, int width) {
        return width > 0 && ((batchSize == 1 && width <= 64) ||
            (batchSize >= 2 && batchSize <= 4 && width <= 320));
    }

    static void deinterleave(float[] source, float[] destination, int channelSize, int batchOffset) {
        if (channelSize <= 0 || channelSize > Integer.MAX_VALUE / 3) {
            throw new IllegalArgumentException("Invalid channel size");
        }
        int count = channelSize * 3;
        if (source.length != count || batchOffset < 0 || batchOffset > destination.length - count) {
            throw new IllegalArgumentException("Invalid CHW buffer range");
        }
        int c1 = batchOffset + channelSize;
        int c2 = c1 + channelSize;
        for (int i = 0, j = 0; i < channelSize; i++, j += 3) {
            destination[batchOffset + i] = source[j];
            destination[c1 + i] = source[j + 1];
            destination[c2 + i] = source[j + 2];
        }
    }
}
