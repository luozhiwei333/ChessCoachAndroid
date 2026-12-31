package com.chesscoach;

/**
 * Local pixel candidates for the measured 20:9 phone layout. All coordinates
 * are in a 1600 x 720 reference viewport, scaled from the actual input buffer.
 * There is no history, device identifier, image retention or action permission.
 */
public final class MobileHudReader {
    public static final class Reading {
        public final boolean supported;
        public final Integer gold, level, experience, experienceTarget, ringHealth;
        // Center of the proposed HUD element, in reference coordinates.
        public final int ringY;

        private Reading(boolean supported, Integer gold, Integer level, Integer experience,
                        Integer target, Integer ringHealth, int ringY) {
            this.supported = supported;
            this.gold = gold;
            this.level = level;
            this.experience = experience;
            this.experienceTarget = target;
            this.ringHealth = ringHealth;
            this.ringY = ringY;
        }
    }

    private static final Reading UNSUPPORTED = new Reading(false, null, null, null, null, null, 0);
    private final int[] pixels;
    private final int width;
    private final double sx, sy;
    private final double[] ink = new double[48];

    MobileHudReader(int width, int height, int[] pixels) {
        this.width = width;
        this.pixels = pixels;
        sx = width / 1600.0;
        sy = height / 720.0;
    }

    public static Reading read(int width, int height, int[] argb) {
        if (height < 540 || width < 1200 || argb == null ||
            (long) width * height != argb.length || Math.abs(width * 9.0 / (height * 20.0) - 1) > 0.005) {
            return UNSUPPORTED;
        }
        return new MobileHudReader(width, height, argb).scan();
    }

    private Reading scan() {
        Integer level = null, xp = null, target = null;
        if (hasExperienceButton()) {
            int n = glyph(193.5, 685.5, 14.3, 17.6);
            int pair = number(186.35, 685.5, 14.3, 17.6, 2);
            if (pair == 10) {
                if (n < 0 || n >= SLASH) level = pair;
            } else if (n >= 1 && n <= 9) {
                level = n;
            }
            // Require the complete fraction. A partial numerator or "4" on
            // the purchase button cannot become the experience counter.
            for (int count = 3; count <= 5 && pair != 10; count++) {
                double left = 131.0 - (count - 1) * 5.2;
                int split = count == 5 ? 2 : 1;
                if (glyph(left + split * 10.4, 561.6, 10.4, 12.8) != SLASH) continue;
                if (count == 3 && (glyph(left - 10.4, 561.6, 10.4, 12.8) >= 0 ||
                    glyph(left + 31.2, 561.6, 10.4, 12.8) >= 0)) continue;
                int current = number(left, 561.6, 10.4, 12.8, split);
                int total = number(left + (split + 1) * 10.4, 561.6, 10.4, 12.8, count - split - 1);
                if (current < 0 || total <= current) continue;
                if (xp != null) { xp = null; target = null; break; }
                xp = current;
                target = total;
            }
        }

        Integer gold = null;
        for (int count = 1; count <= 3; count++) {
            double first = 1507.5 - (count - 1) * 10.4;
            if (!coinVisible(first - 24.5)) continue;
            int value = number(first, 637.5, 20.8, 25.6, count);
            if (value < 0 || value > 200) continue;
            if (gold != null) { gold = null; break; }
            gold = value;
        }

        // Only the first two regular leaderboard rows have geometry labels.
        // Rank order alone is never an identity signal. Keep this a candidate.
        Integer health = null;
        int ringY = 0;
        for (int y : new int[] {108, 167}) {
            int arc = ringArc(y);
            if (arc < 17) continue;
            int value = number(1471.5, y, 15.7, 19.0, 2);
            if (value < 0 && arc >= 53 && number(1455.8, y, 15.7, 19.0, 3) == 100) value = 100;
            if (value < 30 || Math.abs(arc - value * 0.56) > 2.5) continue;
            if (health != null) { health = null; ringY = 0; break; }
            health = value;
            ringY = y;
        }
        return new Reading(true, gold, level, xp, target, health, ringY);
    }

    private boolean hasExperienceButton() {
        // The control turns grey when XP cannot be bought.
        int blue = 0, grey = 0;
        for (int y = 600; y <= 684; y += 12) {
            for (int x = 94; x <= 166; x += 12) {
                int c = pixel(x, y);
                if (b(c) > 95 && b(c) > r(c) + 48 && g(c) > r(c) + 32) blue++;
                if (g(c) >= 27 && g(c) < 112 && Math.abs(r(c) - g(c)) < 23 &&
                    Math.abs(b(c) - g(c)) < 27) grey++;
            }
        }
        return blue >= 27 || grey >= 30;
    }

    private boolean coinVisible(double x) {
        int yellow = 0, dark = 0;
        for (int dx = -5; dx <= 5; dx += 2) {
            for (int y = 631; y <= 635; y += 2) {
                int c = pixel(x + dx, y);
                if (r(c) > 174 && g(c) > 155 && g(c) - b(c) > 42) yellow++;
            }
            if (g(pixel(x + dx, 625)) < 140) dark++;
            if (g(pixel(x + dx, 649)) < 140) dark++;
        }
        return yellow >= 14 && dark >= 10;
    }

    private int ringArc(int y) {
        int arc = 0, contrast = 0;
        for (int i = 0; i < 64; i++) {
            double angle = i * Math.PI / 32;
            double dx = Math.cos(angle), dy = Math.sin(angle);
            if (isGoldRim(pixel(1532 + 34 * dx, y + 34 * dy))) {
                arc++;
                if (!isGoldRim(pixel(1532 + 27 * dx, y + 27 * dy)) &&
                    !isGoldRim(pixel(1532 + 41 * dx, y + 41 * dy))) contrast++;
            }
        }
        return contrast >= arc * 0.65 ? arc : 0;
    }

    private static boolean isGoldRim(int c) {
        return r(c) > 183 && g(c) > 140 && b(c) < 109 && r(c) - b(c) > 108 && g(c) - b(c) > 70;
    }

    private int number(double first, double y, double advance, double h, int count) {
        int value = 0;
        for (int i = 0; i < count; i++) {
            int digit = glyph(first + advance * i, y, advance, h);
            if (digit < 0 || digit >= SLASH || (count > 1 && i == 0 && digit == 0)) return -1;
            value = value * 10 + digit;
        }
        return value;
    }

    private static final int SLASH = 10;
    // Quantized 6 x 8 stroke densities. Regeneration uses only annotated
    // numerals and slash marks (tools/hud), never avatars or shop artwork.
    private static final String[] CENTROIDS = {
        "026630163371260074360065360065370064172261047730", // 0
        "003400038600025600005600004600004600005700005710", // 1
        "047730361472460172130361001630005400047221278883", // 2
        "166651122640002600006510003671000183251282177840", // 3
        "001640005860017560052460171560598994001560000560", // 4
        "036661063110071000077620011481000083261182167740", // 5
        "003510037100173100387761471173460063372172157740", // 6
        "267774111183000270000640001810004600007400018200", // 7
        "026740181172181071058750055572370065381174057650", // 8
        "037740171282460064380074077693002381001740016400", // 9
        "000140000340000510002500005200016100034000041000", // /
    };

    private int glyph(double x, double y, double w, double h) {
        describe(x, y, w, h);
        double best = Double.MAX_VALUE, runnerUp = Double.MAX_VALUE;
        int winner = -1;
        for (int i = 0; i < CENTROIDS.length; i++) {
            double sum = 0;
            for (int j = 0; j < ink.length; j++) {
                double delta = ink[j] - (CENTROIDS[i].charAt(j) - '0') / 9.0;
                sum += delta * delta;
            }
            if (sum < best) {
                runnerUp = best;
                best = sum;
                winner = i;
            } else if (sum < runnerUp) {
                runnerUp = sum;
            }
        }
        // This separation is a shape test, not an OCR confidence score.
        return best < (winner == SLASH ? 1.05 : 2.1) && runnerUp - best > 0.48 ? winner : -1;
    }

    double[] describe(double x, double y, double w, double h) {
        for (int row = 0; row < 8; row++) {
            for (int col = 0; col < 6; col++) {
                double sum = 0;
                for (int i = 0; i < 4; i++) {
                    double u = x + (col - 2.75 + (i % 2) * 0.5) * w / 6;
                    double v = y + (row - 3.75 + (i / 2) * 0.5) * h / 8;
                    sum += light(u, v);
                }
                ink[row * 6 + col] = sum / 4;
            }
        }
        return ink;
    }

    private int pixel(double x, double y) {
        return pixels[(int) (y * sy) * width + (int) (x * sx)];
    }

    private static int r(int c) { return (c >>> 16) & 255; }
    private static int g(int c) { return (c >>> 8) & 255; }
    private static int b(int c) { return c & 255; }

    private double white(int c) {
        int intensity = Math.min(Math.min(r(c), g(c) + 4), b(c) + 31);
        return Math.min(1, Math.max(0, (intensity - 127) / 88.0));
    }

    private double light(double x, double y) {
        double u = x * sx - 0.5, v = y * sy - 0.5;
        int offset = (int) v * width + (int) u;
        double a = u - (int) u, b = v - (int) v;
        return (1 - b) * ((1 - a) * white(pixels[offset]) + a * white(pixels[offset + 1])) +
            b * ((1 - a) * white(pixels[offset + width]) + a * white(pixels[offset + width + 1]));
    }
}
