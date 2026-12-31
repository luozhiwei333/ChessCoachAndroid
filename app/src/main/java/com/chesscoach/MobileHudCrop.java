package com.chesscoach;

/**
 * Single-line recognition windows for a previously detected 20:9 HUD.
 * Positions come from the source pixels, never the resized OCR retry.
 * Only the locations and lengths are used to crop, never a predicted character.
 */
public final class MobileHudCrop {
    public enum Field { PURCHASE, GOLD, LEVEL, XP }

    public final Field field;
    public final int left, top, right, bottom;

    private MobileHudCrop(Field field, int width, int height, int l, int t, int r, int b) {
        this.field = field;
        left = (int) Math.round(l * (width / 1600.0));
        top = (int) Math.round(t * (height / 720.0));
        right = (int) Math.round(r * (width / 1600.0));
        bottom = (int) Math.round(b * (height / 720.0));
    }

    public static MobileHudCrop forField(Field field, int width, int height, Integer value) {
        if (value == null || width < 1200 || height < 540 ||
            Math.abs(width * 9.0 / (height * 20.0) - 1) > 0.005) return null;
        switch (field) {
            case PURCHASE:
                return new MobileHudCrop(field, width, height, 82, 637, 177, 667);
            case GOLD:
                int half = value < 10 ? 14 : value < 100 ? 24 : 34;
                return new MobileHudCrop(field, width, height, 1508 - half, 620, 1508 + half, 656);
            case LEVEL:
                int margin = value < 10 ? 12 : 18;
                return new MobileHudCrop(field, width, height, 194 - margin, 673, 194 + margin, 698);
            case XP:
                return new MobileHudCrop(field, width, height, 101, 551, 161, 573);
            default:
                throw new IllegalArgumentException("Unknown counter");
        }
    }
}
