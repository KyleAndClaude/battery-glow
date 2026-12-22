package com.stickbatteryglow;

/** Colour sums. Colours are 0xRRGGBB ints. No Android code, so it is easy to test. */
final class Colours {
    /** In place of a colour: no light. */
    static final int OFF = -1;

    /**
     * colours and levels are both {low, middle, high}. Levels must rise. Low covers its level and below, high its
     * level and above, and middle everything in between. Colours fade into each other, but never into OFF.
     */
    static int forBattery(int percent, int[] colours, int[] levels) {
        if (percent <= levels[0]) return colours[0];
        if (percent >= levels[2]) return colours[2];
        int from = percent < levels[1] ? 0 : 1;
        if (colours[from] == OFF || colours[from + 1] == OFF) return colours[1];
        return mix(colours[from], colours[from + 1],
                (percent - levels[from]) / (float) (levels[from + 1] - levels[from]));
    }

    /** Keeps level number index at least gap away from its neighbours, and within 0 to 100. */
    static int allowedLevel(int index, int wanted, int[] levels, int gap) {
        int least = index == 0 ? gap : levels[index - 1] + gap;
        int most = index == 2 ? 100 : levels[index + 1] - gap;
        return Math.max(least, Math.min(most, wanted));
    }

    static int dim(int colour, int brightnessPercent) {
        return mix(0, colour, brightnessPercent / 100f);
    }

    /** Fully saturated colour for a hue in degrees. */
    static int hue(int degrees) {
        int h = ((degrees % 360) + 360) % 360;
        int up = Math.round((h % 60) / 60f * 255), down = 255 - up;
        switch (h / 60) {
            case 0: return rgb(255, up, 0);
            case 1: return rgb(down, 255, 0);
            case 2: return rgb(0, 255, up);
            case 3: return rgb(0, down, 255);
            case 4: return rgb(up, 0, 255);
            default: return rgb(255, 0, down);
        }
    }

    static int mix(int a, int b, float t) {
        return rgb(part(a, b, 16, t), part(a, b, 8, t), part(a, b, 0, t));
    }

    private static int part(int a, int b, int shift, float t) {
        int x = (a >> shift) & 255, y = (b >> shift) & 255;
        return Math.round(x + (y - x) * t);
    }

    private static int rgb(int r, int g, int b) {
        return r << 16 | g << 8 | b;
    }

    private Colours() { }
}
