package dev.local.nativeback;

/** A single vote from each equally sized region. Raw content never reaches the panel. */
final class BallTone {
    static final int GRID = 3, COUNT = GRID * GRID;
    private static final float MID = .50f, BAND = .05f;
    private int seen, count, light, dark;
    private double sum;

    // Dark status icons normally sit on a bright background. During an
    // unfinished bar tint transition the half-way value is not a reliable hint.
    static Boolean fromDarkIcons(float intensity) {
        if (!Float.isFinite(intensity) || intensity < 0 || intensity > 1) return null;
        if (intensity > MID + BAND) return true;
        if (intensity < MID - BAND) return false;
        return null;
    }

    void add(int region, float luma) {
        if (region < 0 || region >= COUNT || (seen & (1 << region)) != 0 ||
                !Float.isFinite(luma) || luma < 0 || luma > 1) return;
        seen |= 1 << region;
        ++count;
        sum += luma;
        if (luma > MID + BAND) ++light;
        if (luma < MID - BAND) ++dark;
    }
    boolean full() { return count == COUNT; }

    // A strict majority cannot be overturned by the remaining callbacks. In
    // mixed scenes wait for every region, then compare non-neutral votes.
    // Break an exact tie only if the mean clears the neutral band.
    Boolean bright() {
        if (light > COUNT / 2) return true;
        if (dark > COUNT / 2) return false;
        if (!full()) return null;
        if (light != dark) return light > dark;
        double mean = sum / COUNT;
        if (mean > MID + BAND) return true;
        if (mean < MID - BAND) return false;
        return null;
    }
}
