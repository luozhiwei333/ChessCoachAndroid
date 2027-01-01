package com.paddle.ocr.engine;

import org.junit.Test;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import static org.junit.Assert.*;

public class OwnedFloatBufferTest {
    private static final float[] DATA = {0f, -0f, Float.intBitsToFloat(0x7fc12345), 0.85f, 0.9f, 1f};

    @Test public void reusesFullOwnedHeapArrayWithoutChangingPosition() {
        float[] owned = DATA.clone();
        FloatBuffer buffer = FloatBuffer.wrap(owned);
        buffer.position(3);
        assertSame(owned, OwnedFloatBuffer.toArray(buffer));
        assertEquals(3, buffer.position());
    }

    @Test public void slicedHeapFallbackPreservesOnlySlice() {
        FloatBuffer buffer = FloatBuffer.wrap(DATA);
        buffer.position(1);
        buffer.limit(5);
        FloatBuffer slice = buffer.slice();
        slice.position(2);
        float[] read = OwnedFloatBuffer.toArray(slice);
        assertNotSame(DATA, read);
        assertBits(new float[]{DATA[1], DATA[2], DATA[3], DATA[4]}, read);
        assertEquals(2, slice.position());
    }

    @Test public void reducedLimitFallbackPreservesOldRewindSemantics() {
        FloatBuffer buffer = FloatBuffer.wrap(DATA);
        buffer.position(2);
        buffer.limit(4);
        float[] read = OwnedFloatBuffer.toArray(buffer);
        assertNotSame(DATA, read);
        assertBits(new float[]{DATA[0], DATA[1], DATA[2], DATA[3]}, read);
        assertEquals(2, buffer.position());
        assertEquals(4, buffer.limit());
    }

    @Test public void readOnlyAndDirectBuffersAreCopiedBitExactly() {
        FloatBuffer readOnly = FloatBuffer.wrap(DATA).asReadOnlyBuffer();
        assertBits(DATA, OwnedFloatBuffer.toArray(readOnly));
        FloatBuffer direct = ByteBuffer.allocateDirect(DATA.length * Float.BYTES).asFloatBuffer();
        direct.put(DATA);
        assertBits(DATA, OwnedFloatBuffer.toArray(direct));
        assertEquals(DATA.length, direct.position());
    }

    private static void assertBits(float[] a, float[] b) {
        assertEquals(a.length, b.length);
        for (int i=0; i<a.length; i++) {
            assertEquals(Float.floatToRawIntBits(a[i]), Float.floatToRawIntBits(b[i]));
        }
    }
}
