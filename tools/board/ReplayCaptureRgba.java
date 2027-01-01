package com.chesscoach;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/** Offline JDK 17 check on the pinned recording, not an Android latency measurement. */
public final class ReplayCaptureRgba {
    private static final int W = 1280, H = 576;
    private static final String SHA = "097fbbea4f3e8b73872258caacfded5fba4c038f1507e49f51bb12e420931edc";

    private static int[] original(ByteBuffer src, int rowStride) {
        int[] argb = new int[W * H];
        int base = src.position();
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int p = base + y * rowStride + 4 * x;
            argb[y * W + x] = ((src.get(p + 3) & 255) << 24) | ((src.get(p) & 255) << 16)
                    | ((src.get(p + 1) & 255) << 8) | (src.get(p + 2) & 255);
        }
        return argb;
    }

    private static void compare(ByteBuffer src, int stride, int i, long[] old, long[] fast) {
        int[] expected;
        CaptureRgba frame;
        long start = System.nanoTime();
        if ((i & 2) == 0) {
            expected = original(src, stride);
            long mid = System.nanoTime();
            frame = CaptureRgba.read(src, W, H, stride, 4);
            fast[i] = System.nanoTime() - mid;
            old[i] = mid - start;
        } else {
            frame = CaptureRgba.read(src, W, H, stride, 4);
            long mid = System.nanoTime();
            expected = original(src, stride);
            old[i] = System.nanoTime() - mid;
            fast[i] = mid - start;
        }
        if (!frame.opaque || !Arrays.equals(expected, frame.argb)) throw new AssertionError(i);
    }

    public static void main(String[] args) throws Exception {
        Path archive = Path.of(args[0]);
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var in = new DigestInputStream(Files.newInputStream(archive), digest)) {
            in.transferTo(java.io.OutputStream.nullOutputStream());
        }
        if (!SHA.equals(HexFormat.of().formatHex(digest.digest()))) throw new IllegalArgumentException("archive");
        long[] old = new long[288], fast = new long[288];
        ByteBuffer src = ByteBuffer.allocateDirect((W * 4 + 64) * H + 4);
        byte[] row = new byte[W * 4];
        int count = 0;
        try (var zip = new ZipFile(archive.toFile())) {
            for (var entry : zip.stream().filter(e -> e.getName().endsWith(".jpg")).toList()) {
                BufferedImage image;
                try (InputStream stream = zip.getInputStream(entry)) {
                    image = ImageIO.read(stream);
                }
                if (image.getWidth() != 1600 || image.getHeight() != 720) throw new AssertionError();
                for (int stride : new int[]{4 * W, 4 * W + 64}) {
                    src.clear();
                    for (int y = 0; y < H; y++) {
                        for (int x = 0; x < W; x++) {
                            int rgb = image.getRGB(x * 5 / 4, y * 5 / 4);
                            row[4 * x] = (byte) (rgb >>> 16);
                            row[4 * x + 1] = (byte) (rgb >>> 8);
                            row[4 * x + 2] = (byte) rgb;
                            row[4 * x + 3] = (byte) 255;
                        }
                        src.position(4 + y * stride);
                        src.put(row);
                    }
                    src.flip();
                    src.position(4);
                    if (count < 2) {
                        for (int k = 0; k < 12; k++) compare(src, stride, k, new long[12], new long[12]);
                    }
                    compare(src, stride, count++, old, fast);
                }
            }
        }
        if (count != old.length) throw new AssertionError("incomplete");
        Arrays.sort(old);
        Arrays.sort(fast);
        System.out.printf("identical=%d pixels=%d scalar_p50_us=%d bulk_p50_us=%d%n",
                count, (long) count * W * H, old[count / 2] / 1000, fast[count / 2] / 1000);
    }
}
