package com.chesscoach.armspin;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;

/** Same synthetic NCHW cases as score_ort_spin_correctness_arm64.py. No image input. */
final class SpinInputs {
    private static final String[] HASHES = {
        "133ec93e464bac0a689b8578bf87648b7e065e808098e72fd807b577e1ec9371",
        "5f657a0d40738da22b7e730e59710359eefdaf8db884672dbbabe7bc6d587430",
        "fd4807e967af7e24f37bc9459c628275e1fb767e5a1ac2c864410e313b173cd9",
        "8c944440fc73a4bbaa5a84f7b9e8870068fa0b3b93cedc9be8c57b4df193deca",
        "96c3be5809fb771a75e96d713aa8787da3e3277c644a4ce480c452c810146f44"
    };
    final long[] shape;
    final float[] values;

    SpinInputs(int id) throws Exception {
        int w = new int[]{48,128,677,95,1088}[id];
        int seed = new int[]{5,11,19,23,0}[id];
        int h = id == 4 ? 480 : 48;
        int b = id == 3 ? 2 : 1;
        shape = new long[]{b,3,h,w};
        values = new float[b*3*h*w];
        float[] mean = {.485f,.456f,.406f}, std = {.229f,.224f,.225f};
        int n = 0;
        for (int row=0; row<b; row++) for (int ch=0; ch<3; ch++)
            for (int y=0; y<h; y++) for (int x=0; x<w; x++) {
                int p = (x*37+y*23+ch*97+row*61+seed*43+x*y*7) & 255;
                if (id == 4) values[n++] = (p/255f-mean[ch])/std[ch];
                else if (y<5 || y>42) values[n++] = (row+seed)%2 == 0 ? 1 : -1;
                else if ((x/9+y/7+row+ch)%3 == 0) values[n++] = x%4 == 0 ? -1 : 1;
                else values[n++] = p/127.5f-1f;
            }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        ByteBuffer chunk = ByteBuffer.allocate(16384).order(ByteOrder.LITTLE_ENDIAN);
        for (float value : values) {
            if (!chunk.hasRemaining()) {
                digest.update(chunk.array());
                chunk.clear();
            }
            chunk.putFloat(value);
        }
        digest.update(chunk.array(), 0, chunk.position());
        StringBuilder hex = new StringBuilder();
        for (byte v : digest.digest()) hex.append(Integer.toHexString(256+(v&255)).substring(1));
        if (!HASHES[id].contentEquals(hex)) throw new IllegalStateException("input mismatch");
    }
}
