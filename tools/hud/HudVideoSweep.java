package com.chesscoach;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Offline 1 Hz replay. No frame, name, avatar or free-form OCR output leaves the runner. */
public final class HudVideoSweep {
    public static void main(String[] args) throws IOException {
        Map<Integer, String[]> labels = new HashMap<>();
        for (String line : Files.readAllLines(Path.of("tools/hud/timeline.csv"))) {
            if (line.startsWith("second,")) continue;
            String[] row = line.split(",");
            if (row.length != 5 || labels.put(Integer.valueOf(row[0]), row) != null)
                throw new IOException("Invalid timeline row");
        }
        if (labels.size() != 113) throw new IOException("Unexpected label count");
        HudReplay.Scores scores = new HudReplay.Scores();
        int width = 1280, height = 576;
        byte[] bytes = new byte[width * height * 4];
        IntBuffer source = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        int[] pixels = new int[width * height];
        int count = 0, gold = 0, level = 0, xp = 0, hp = 0, economy = 0;
        try (InputStream in = new BufferedInputStream(System.in, 65536)) {
            while (true) {
                int length = in.readNBytes(bytes, 0, bytes.length);
                if (length == 0) break;
                if (length != bytes.length) throw new EOFException("Incomplete frame " + count);
                source.rewind();
                source.get(pixels);
                MobileHudReader.Reading r = MobileHudReader.read(width, height, pixels);
                if (r.gold != null) gold++;
                if (r.level != null) level++;
                if (r.experience != null) xp++;
                if (r.ringHealth != null) hp++;
                if (r.gold != null && r.level != null && r.experience != null) economy++;
                String[] row = labels.remove(count);
                if (row != null) {
                    scores.add("second=" + count, java.util.Arrays.copyOfRange(row, 1, 5), r, true);
                }
                count++;
            }
        }
        System.out.printf("HUD_COVERAGE frames=%d gold=%d level=%d xp=%d ringHealth=%d completeEconomy=%d%n",
            count, gold, level, xp, hp, economy);
        if (count != 1933 || !labels.isEmpty()) throw new IOException("Incomplete timeline");
        if (!scores.report("timeline")) throw new AssertionError("HUD timeline regression");
    }
}
