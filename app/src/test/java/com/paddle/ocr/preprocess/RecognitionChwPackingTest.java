package com.paddle.ocr.preprocess;

import org.junit.Test;
import static org.junit.Assert.*;

public class RecognitionChwPackingTest {
    @Test public void measuredPathBounds() {
        assertTrue(RecognitionChwPacking.canUse(1, 1));
        assertTrue(RecognitionChwPacking.canUse(1, 64));
        assertFalse(RecognitionChwPacking.canUse(1, 65));
        assertTrue(RecognitionChwPacking.canUse(2, 320));
        assertTrue(RecognitionChwPacking.canUse(4, 320));
        assertFalse(RecognitionChwPacking.canUse(4, 321));
        assertFalse(RecognitionChwPacking.canUse(2, 1280));
        assertFalse(RecognitionChwPacking.canUse(5, 32));
        assertFalse(RecognitionChwPacking.canUse(0, 32));
        assertFalse(RecognitionChwPacking.canUse(2, 0));
    }

    @Test public void allThreeChannelsAndBatchOffsetPreserveRawBits() {
        float[] src = {0f, -0f, Float.intBitsToFloat(0x7fc12345),
            Float.intBitsToFloat(0x7f812345), Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY,
            Float.intBitsToFloat(0x80000001), 0.9f, 0.85f};
        float[] before = src.clone();
        float[] out = new float[18];
        java.util.Arrays.fill(out, -7f);
        RecognitionChwPacking.deinterleave(src, out, 3, 9);
        for (int i = 0; i < 9; i++) assertEquals(Float.floatToRawIntBits(-7f), Float.floatToRawIntBits(out[i]));
        for (int c = 0; c < 3; c++)
            for (int p = 0; p < 3; p++)
                assertEquals(Float.floatToRawIntBits(src[3*p+c]), Float.floatToRawIntBits(out[9+3*c+p]));
        for (int i = 0; i < src.length; i++)
            assertEquals(Float.floatToRawIntBits(before[i]), Float.floatToRawIntBits(src[i]));
    }

    @Test public void reuseScratchAcrossBatchesDoesNotRetainPriorPixels() {
        float[] scratch = {1,2,3,4,5,6};
        float[] out = new float[12];
        RecognitionChwPacking.deinterleave(scratch,out,2,0);
        java.util.Arrays.fill(scratch, -0f);
        RecognitionChwPacking.deinterleave(scratch,out,2,6);
        float[] expected = {1,4,2,5,3,6,-0f,-0f,-0f,-0f,-0f,-0f};
        for (int i=0;i<expected.length;i++)
            assertEquals(Float.floatToRawIntBits(expected[i]),Float.floatToRawIntBits(out[i]));
    }

    @Test public void refusesIncompleteRangeOrInvalidSizeBeforeWriting() {
        float[] src=new float[6], out={1,2,3,4,5,6};
        assertThrows(IllegalArgumentException.class,()->RecognitionChwPacking.deinterleave(src,out,0,0));
        assertThrows(IllegalArgumentException.class,()->RecognitionChwPacking.deinterleave(src,out,Integer.MAX_VALUE,0));
        assertThrows(IllegalArgumentException.class,()->RecognitionChwPacking.deinterleave(src,out,1,0));
        assertThrows(IllegalArgumentException.class,()->RecognitionChwPacking.deinterleave(src,out,2,-1));
        assertThrows(IllegalArgumentException.class,()->RecognitionChwPacking.deinterleave(src,out,2,1));
        assertArrayEquals(new float[]{1,2,3,4,5,6},out,0f);
    }
}
