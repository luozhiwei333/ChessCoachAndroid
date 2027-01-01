package com.paddle.ocr.engine;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;

/**
 * Optional offline desktop ORT 1.21.1 lifetime check. Does not depend on Android,
 * user images or raw OCR output. Uses the same pinned recognition model.
 */
public final class ReplayOwnedOcrOutput {
    private static final String SHA = "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634";

    private static void check(boolean pass) {
        if (!pass) throw new AssertionError("Owned output contract failed");
    }

    private static void sameBits(float[] a, float[] b) {
        check(a.length == b.length);
        for (int i = 0; i < a.length; i++)
            check(Float.floatToRawIntBits(a[i]) == Float.floatToRawIntBits(b[i]));
    }

    public static void main(String[] args) throws Exception {
        byte[] model = Files.readAllBytes(Path.of(args[0]));
        check(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(model)).equals(SHA));
        OrtEnvironment env = OrtEnvironment.getEnvironment();
        try (OrtSession.SessionOptions opts = new OrtSession.SessionOptions()) {
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            opts.setIntraOpNumThreads(2);
            try (OrtSession session = env.createSession(model, opts)) {
                long checked = 0;
                for (int width : new int[]{32, 97, 191}) {
                    float[] retained;
                    float[] old;
                    int b = width == 97 ? 2 : 1;
                    long[] shape = {b, 3, 48, width};
                    float[] input = new float[b * 3 * 48 * width];
                    for (int i = 0; i < input.length; i++) input[i] = (i % 256) / 127.5f - 1f;
                    try (OnnxTensor tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape);
                         OrtSession.Result result = session.run(Map.of(session.getInputNames().iterator().next(), tensor))) {
                        OnnxTensor output = (OnnxTensor) result.get(0);
                        FloatBuffer owned = output.getFloatBuffer();
                        check(owned.hasArray() && owned.arrayOffset() == 0 && owned.limit() == owned.array().length);
                        FloatBuffer duplicate = owned.duplicate();
                        duplicate.rewind();
                        old = new float[duplicate.remaining()];
                        duplicate.get(old);
                        retained = OwnedFloatBuffer.toArray(owned);
                        check(retained == owned.array());
                        long n = 1;
                        for (long dim : output.getInfo().getShape()) n *= dim;
                        check(n == retained.length);
                        sameBits(old, retained);
                        checked += retained.length;
                    }
                    sameBits(old, retained); // result and tensor closed
                    for (int i = 0; i < input.length; i++) input[i] = -input[i];
                    try (OnnxTensor tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape);
                         OrtSession.Result result = session.run(Map.of(session.getInputNames().iterator().next(), tensor))) {
                        // New inference must not share or invalidate the earlier owned copy.
                        FloatBuffer next = ((OnnxTensor)result.get(0)).getFloatBuffer();
                        check(next.array() != retained);
                    }
                    sameBits(old, retained);
                }
                System.out.println("ORT_OWNED_OUTPUT actual_float_values=" + checked + " avoided_second_copy_bytes=" + checked * Float.BYTES + " all_bitwise_equal=true retained_after_close_and_next_run=true");
            }
        }
    }
}

