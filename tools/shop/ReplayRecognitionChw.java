package com.paddle.ocr.preprocess;

import com.sun.management.ThreadMXBean;
import nu.pattern.OpenCV;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Desktop OpenCV 4.5.3 JNI replay, layout extraction ONLY. No user images. */
public final class ReplayRecognitionChw {
    private static final int H = 48;
    private static volatile int sink;
    private static final ThreadMXBean ALLOC = (ThreadMXBean) ManagementFactory.getThreadMXBean();

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static float[] oldChw(List<Mat> mats) {
        int pixels = mats.get(0).rows() * mats.get(0).cols();
        float[] out = new float[mats.size() * 3 * pixels];
        for (int b = 0; b < mats.size(); b++) {
            List<Mat> channels = new ArrayList<>();
            try {
                Core.split(mats.get(b), channels);
                check(channels.size() == 3, "split count");
                for (int c = 0; c < 3; c++) {
                    float[] buf = new float[pixels];
                    check(channels.get(c).get(0, 0, buf) == pixels * Float.BYTES, "split read length");
                    System.arraycopy(buf, 0, out, (b * 3 + c) * pixels, pixels);
                }
            } finally {
                for (Mat m : channels) m.release();
            }
        }
        return out;
    }

    private static float[] directChw(List<Mat> mats) {
        int pixels = mats.get(0).rows() * mats.get(0).cols();
        float[] out = new float[mats.size() * 3 * pixels];
        float[] scratch = new float[3 * pixels];
        for (int b = 0; b < mats.size(); b++) {
            Mat m = mats.get(b);
            check(m.type() == CvType.CV_32FC3 && m.rows() * m.cols() == pixels, "shape");
            check(m.get(0, 0, scratch) == scratch.length * Float.BYTES, "interleaved read length");
            RecognitionChwPacking.deinterleave(scratch, out, pixels, b * 3 * pixels);
        }
        return out;
    }

    private static void sameBits(float[] a, float[] b) {
        check(a.length == b.length, "length");
        for (int i = 0; i < a.length; i++) {
            if (Float.floatToRawIntBits(a[i]) != Float.floatToRawIntBits(b[i]))
                throw new AssertionError("raw bit mismatch at " + i + " old=" + Integer.toHexString(Float.floatToRawIntBits(a[i])) + " new=" + Integer.toHexString(Float.floatToRawIntBits(b[i])));
        }
    }

    private static List<Mat> specialMats(int width, int batch, boolean specials) {
        Random random = new Random(20270101L + width * 11L + batch);
        List<Mat> mats = new ArrayList<>();
        int[] special = {0,0x80000000,1,0x80000001,0x7f800000,0xff800000,0x7fc12345,0xffc12345,0x7f812345,0xff812345,0x3f800000,0xbf800000};
        for (int b = 0; b < batch; b++) {
            Mat m = new Mat(H, width, CvType.CV_32FC3);
            float[] values = new float[H * width * 3];
            for (int i = 0; i < values.length; i++) {
                values[i] = specialMatsValue(random, special, specials, i);
            }
            check(m.put(0, 0, values) == values.length * Float.BYTES, "put length");
            mats.add(m);
        }
        return mats;
    }

    private static float specialMatsValue(Random random, int[] special, boolean specials, int i) {
        if (specials) return Float.intBitsToFloat(i < special.length ? special[i] : random.nextInt());
        return random.nextFloat() * 2f - 1f;
    }

    private static void release(List<Mat> mats) {
        mats.forEach(Mat::release);
    }

    private static void normalizedPaddingParity() {
        Random random = new Random(421);
        List<Mat> padded = new ArrayList<>();
        int maxWidth = 191;
        for (int width : new int[]{32,97,191}) {
            Mat bgr = new Mat(29, width, CvType.CV_8UC3);
            byte[] values = new byte[29 * width * 3];
            random.nextBytes(values);
            check(bgr.put(0, 0, values) == values.length, "BGR put");
            Mat rgb = new Mat();
            Mat resized = new Mat();
            Mat norm = new Mat();
            Mat pad = new Mat(H, maxWidth, CvType.CV_32FC3, new Scalar(0.0));
            Mat roi = null;
            try {
                Imgproc.cvtColor(bgr, rgb, Imgproc.COLOR_BGR2RGB);
                Imgproc.resize(rgb, resized, new Size(width,H), 0,0,Imgproc.INTER_LINEAR);
                resized.convertTo(norm,CvType.CV_32F);
                Core.divide(norm,new Scalar(127.5,127.5,127.5),norm);
                Core.subtract(norm,new Scalar(1.,1.,1.),norm);
                roi = pad.submat(0,H,0,width);
                norm.copyTo(roi);
                padded.add(pad);
                pad = null;
            } finally {
                if (roi != null) roi.release();
                if (pad != null) pad.release();
                norm.release(); resized.release(); rgb.release(); bgr.release();
            }
        }
        try {
            sameBits(oldChw(padded), directChw(padded));
            System.out.println("CHW_NORMALIZED_PADDING parity=true values=" + (padded.size() * H * maxWidth * 3));
        } finally { release(padded); }
    }

    private static void roiParity() {
        List<Mat> backing = specialMats(103, 2, true);
        List<Mat> rois = new ArrayList<>();
        try {
            for (Mat m : backing) {
                Mat roi = m.submat(0,H,2,99);
                check(!roi.isContinuous(), "must exercise non-contiguous ROI");
                rois.add(roi);
            }
            sameBits(oldChw(rois), directChw(rois));
            System.out.println("CHW_NONCONTIG parity=true values=" + (2*H*97*3));
        } finally { release(rois); release(backing); }
    }

    private static long allocated() {
        return ALLOC.isThreadAllocatedMemorySupported() ? ALLOC.getThreadAllocatedBytes(Thread.currentThread().getId()) : -1;
    }

    private static long[] measured(List<Mat> mats, boolean direct) {
        long a = allocated();
        long t = System.nanoTime();
        float[] out = direct ? directChw(mats) : oldChw(mats);
        long ns = System.nanoTime() - t;
        long alloc = allocated() - a;
        sink ^= Float.floatToRawIntBits(out[out.length / 2]);
        return new long[]{ns,alloc};
    }

    private static long median(long[] v) {
        long[] x = v.clone(); Arrays.sort(x); return x[x.length/2];
    }
    private static long p90(long[] v) {
        long[] x = v.clone(); Arrays.sort(x); return x[Math.min(x.length-1,(int)Math.ceil(.90*x.length)-1)];
    }

    private static void bench(int width, int batch, int trials) {
        List<Mat> mats = specialMats(width,batch,false);
        try {
            sameBits(oldChw(mats), directChw(mats));
            for (int i = 0; i < 8; i++) { measured(mats,false); measured(mats,true); }
            long[][] times = new long[2][trials], allocs = new long[2][trials];
            for (int i = 0; i < trials; i++) {
                for (int k = 0; k < 2; k++) {
                    int mode=(i+k)%2;
                    long[] r=measured(mats,mode==1);
                    times[mode][i]=r[0]; allocs[mode][i]=r[1];
                }
            }
            System.out.printf("CHW_BENCH width=%d batch=%d trials=%d old_median_us=%.2f direct_median_us=%.2f old_p90_us=%.2f direct_p90_us=%.2f old_alloc_bytes=%d direct_alloc_bytes=%d%n",
                width,batch,trials,median(times[0])/1e3,median(times[1])/1e3,p90(times[0])/1e3,p90(times[1])/1e3,median(allocs[0]),median(allocs[1]));
        } finally { release(mats); }
    }

    public static void main(String[] args) {
        OpenCV.loadLocally();
        check(Core.VERSION.startsWith("4.5.3"), "Pinned OpenCV 4.5.3 expected: " + Core.VERSION);
        if (ALLOC.isThreadAllocatedMemorySupported() && !ALLOC.isThreadAllocatedMemoryEnabled()) ALLOC.setThreadAllocatedMemoryEnabled(true);
        System.out.println("OPENCV " + Core.VERSION + " allocation_tracking=" + ALLOC.isThreadAllocatedMemorySupported());
        long total = 0;
        int[] widths={32,64,97,191,320,640,1280,3200};
        int[] batches={1,2,4};
        if (args.length > 0 && "--batch3".equals(args[0])) {
            widths = new int[]{32,64,97,191,320};
            batches = new int[]{3};
        }
        for (int width:widths) for (int batch:batches) {
            List<Mat> mats=specialMats(width,batch,true);
            try {
                sameBits(oldChw(mats),directChw(mats));
                total += (long)batch * 3 * H * width;
            } finally { release(mats); }
        }
        normalizedPaddingParity();
        roiParity();
        System.out.println("CHW_SPECIAL_RAW_BITS parity=true values=" + total);
        // Warm compiled Java deinterleave across hot paths, then verify special
        // values again to exercise the compiled loop (not just interpreter).
        List<Mat> warm=specialMats(191,4,false);
        try { for(int i=0;i<200;i++){measured(warm,false);measured(warm,true);} } finally { release(warm); }
        for (int width:widths) for (int batch:batches) {
            List<Mat> mats=specialMats(width,batch,true);
            try { sameBits(oldChw(mats),directChw(mats)); } finally { release(mats); }
            bench(width,batch,width>=1280?15:31);
        }
        System.out.println("CHW_COMPILED_SPECIAL_BITS parity=true values=" + total);
    }
}
