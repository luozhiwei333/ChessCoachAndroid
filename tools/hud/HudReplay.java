package com.chesscoach;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/** Desktop-only replay. Compiles the unmodified Android pixel reader with the JDK. */
public final class HudReplay {
    private static final String SHA256 = "66cc00cc52d77dafee74e46803df59f94f12956e1769b8fbfafa914744134fe9";
    private static final String[] FIELDS = {"gold", "level", "xp", "ringHealth"};
    private static final Set<String> PROTOTYPES = Set.of(
        "07m28:1", "07m28:8", "08m32:1", "08m32:32", "10m08:1", "10m08:20", "10m08:22",
        "11m07:3", "11m24:3", "11m24:4", "18m23:1", "18m23:6", "21m04:1", "27m28:1",
        "29m20:1", "29m20:31"
    );
    private final double[][] sums = new double[11][48];
    private final int[] counts = new int[11];

    private void sample(MobileHudReader reader, String value, double x, double y, double w, double h) {
        if (value.equals("-") || value.equals("?")) return;
        for (int i = 0; i < value.length(); i++) {
            int digit = value.charAt(i) == '/' ? 10 : value.charAt(i) - '0';
            double[] descriptor = reader.describe(x + (i - (value.length() - 1) * .5) * w, y, w, h);
            for (int j = 0; j < descriptor.length; j++) sums[digit][j] += descriptor[j];
            counts[digit]++;
        }
    }

    private void printModel() {
        for (int i = 0; i <= 10; i++) {
            if (counts[i] == 0) throw new IllegalStateException("Missing class " + i);
            StringBuilder weights = new StringBuilder();
            for (double n : sums[i]) weights.append(Math.round(9 * n / counts[i]));
            System.out.printf("        \"%s\", // %s%n", weights, i == 10 ? "/" : i);
        }
    }

    static final class Scores {
        int frames;
        final int[] visible = new int[4], correct = new int[4], hidden = new int[4],
            falseReads = new int[4], wrong = new int[4];
        int economy, complete;
        void add(String key, String[] labels, MobileHudReader.Reading r, boolean verbose) {
            frames++;
            Object[] values = {r.gold, r.level, r.experience == null ? null :
                r.experience + "/" + r.experienceTarget, r.ringHealth};
            boolean allVisible = true, allCorrect = true;
            for (int i = 0; i < FIELDS.length; i++) {
                String label = labels[i];
                if (i < 3 && (label.equals("-") || label.equals("?"))) allVisible = false;
                if (label.equals("?")) continue;
                if (label.equals("-")) {
                    hidden[i]++;
                    if (values[i] == null) continue;
                    falseReads[i]++;
                } else {
                    visible[i]++;
                    if (label.equals(String.valueOf(values[i]))) { correct[i]++; continue; }
                    if (values[i] != null) wrong[i]++;
                }
                if (i < 3) allCorrect = false;
                if (values[i] != null || verbose) {
                    System.err.printf("%s %s expected=%s read=%s%n", key, FIELDS[i], label, values[i]);
                }
            }
            if (allVisible) {
                economy++;
                if (allCorrect) complete++;
            }
        }
        boolean report(String name) {
            System.out.printf("%s frames=%d completeEconomy=%d/%d%n", name, frames, complete, economy);
            boolean ok = complete >= .85 * economy;
            for (int i = 0; i < FIELDS.length; i++) {
                System.out.printf("  %s correct=%d/%d missed=%d wrong=%d onHidden=%d/%d%n",
                    FIELDS[i], correct[i], visible[i], visible[i] - correct[i] - wrong[i], wrong[i],
                    falseReads[i], hidden[i]);
                ok &= wrong[i] == 0 && falseReads[i] == 0 && correct[i] >= .85 * visible[i];
            }
            return ok;
        }
    }

    private boolean run(ZipFile zip, int width, boolean buildModel, boolean verbose) throws Exception {
        int height = width * 9 / 20;
        Scores scores = new Scores(), rest = new Scores();
        Set<String> seen = new HashSet<>(), sampled = new HashSet<>();
        int[] pixels = new int[width * height];
        for (String line : Files.readAllLines(Path.of("tools/hud/labels.csv"))) {
            if (line.startsWith("window,")) continue;
            String[] row = line.split(",");
            String[] labels = Arrays.copyOfRange(row, 3, 7);
            for (int i = Integer.parseInt(row[1]); i <= Integer.parseInt(row[2]); i++) {
                String key = row[0].substring(0, 5) + ":" + i;
                if (!seen.add(key)) throw new IllegalArgumentException("Duplicate label " + key);
                boolean fit = PROTOTYPES.contains(key);
                if (fit) sampled.add(key);
                if (buildModel && !fit) continue;
                String file = String.format(Locale.ROOT, "%s/frame-%02d.jpg", row[0], i);
                BufferedImage image;
                try (InputStream in = zip.getInputStream(Objects.requireNonNull(zip.getEntry(file), file))) {
                    image = ImageIO.read(in);
                }
                if (image.getWidth() != 1600 || image.getHeight() != 720) throw new AssertionError(file);
                if (width != 1600) {
                    BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                    Graphics2D graphics = scaled.createGraphics();
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    graphics.drawImage(image, 0, 0, width, height, null);
                    graphics.dispose();
                    image = scaled;
                }
                image.getRGB(0, 0, width, height, pixels, 0, width);
                if (buildModel) {
                    MobileHudReader reader = new MobileHudReader(width, height, pixels);
                    sample(reader, labels[0], 1507.5, 637.5, 20.8, 25.6);
                    sample(reader, labels[1], 193.5, 685.5, 14.3, 17.6);
                    sample(reader, labels[2], 131, 561.6, 10.4, 12.8);
                    sample(reader, labels[3], 1479.35, labels[3].equals("63") ? 108 : 167, 15.7, 19);
                } else {
                    MobileHudReader.Reading r = MobileHudReader.read(width, height, pixels);
                    scores.add(width + " " + key, labels, r, verbose);
                    if (!fit) rest.add(key, labels, r, false);
                }
            }
        }
        if (seen.size() != 242 || !sampled.equals(PROTOTYPES)) throw new AssertionError("Incomplete labels");
        if (buildModel) return true;
        return scores.report(width + " all") & rest.report(width + " excluding prototype frames");
    }

    public static void main(String[] args) throws Exception {
        Path path = Path.of(args[0]);
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
        }
        if (!HexFormat.of().formatHex(md.digest()).equals(SHA256)) throw new IllegalArgumentException("Unexpected source ZIP");
        boolean build = Arrays.asList(args).contains("--model");
        boolean verbose = Arrays.asList(args).contains("--verbose");
        HudReplay replay = new HudReplay();
        try (ZipFile zip = new ZipFile(path.toFile())) {
            boolean ok = replay.run(zip, 1600, build, verbose) & replay.run(zip, 1280, build, verbose);
            if (build) replay.printModel();
            if (!ok) throw new AssertionError("HUD replay regression");
        }
    }
}
