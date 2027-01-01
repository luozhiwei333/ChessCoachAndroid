package com.paddle.ocr.engine;

import java.nio.FloatBuffer;

/**
 * Only for buffers returned by an API that guarantees an independently owned copy.
 * In ONNX Runtime 1.21.1, OnnxTensor.getFloatBuffer() copies native output into a
 * heap FloatBuffer before returning it; closing the tensor cannot invalidate that array.
 * Preserve the previous duplicate/rewind semantics if the buffer is not a full array.
 */
final class OwnedFloatBuffer {
    private OwnedFloatBuffer() {}

    static float[] toArray(FloatBuffer buffer) {
        if (buffer.hasArray() && buffer.arrayOffset() == 0) {
            float[] data = buffer.array();
            if (buffer.limit() == data.length) {
                return data;
            }
        }
        FloatBuffer duplicate = buffer.duplicate();
        duplicate.rewind();
        float[] output = new float[duplicate.remaining()];
        duplicate.get(output);
        return output;
    }
}
