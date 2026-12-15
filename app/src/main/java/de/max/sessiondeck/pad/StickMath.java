package de.max.sessiondeck.pad;

/** Stick and d-pad geometry: touch offset to an analog vector or to up/down/left/right bits. */
public final class StickMath {
    private StickMath() {}

    public static final int UP = 1, DOWN = 2, LEFT = 4, RIGHT = 8;

    /** Offset (dx, dy in px, screen y down) to a vector in -1..1 with y up, radial dead zone, clamped to the circle. */
    public static float[] vector(float dx, float dy, float radius, float dead) {
        float len = (float) Math.hypot(dx, dy);
        if (radius <= 0 || len < radius * dead) return new float[]{0f, 0f};
        float scaled = Math.min(1f, (len - radius * dead) / (radius * (1 - dead)));
        return new float[]{dx / len * scaled, -dy / len * scaled};
    }

    /** Offset to direction bits; diagonals inside 22.5 degrees of 45 give two bits. */
    public static int dirs(float dx, float dy, float radius, float dead) {
        float len = (float) Math.hypot(dx, dy);
        if (len < radius * dead) return 0;
        double a = Math.toDegrees(Math.atan2(-dy, dx));   // 0 = right, 90 = up
        if (a < 0) a += 360;
        int sector = (int) Math.round(a / 45.0) % 8;
        switch (sector) {
            case 0: return RIGHT;
            case 1: return UP | RIGHT;
            case 2: return UP;
            case 3: return UP | LEFT;
            case 4: return LEFT;
            case 5: return DOWN | LEFT;
            case 6: return DOWN;
            default: return DOWN | RIGHT;
        }
    }

    /** Index into a dirs array (up, down, left, right) for one bit. */
    public static int index(int bit) {
        switch (bit) { case UP: return 0; case DOWN: return 1; case LEFT: return 2; default: return 3; }
    }
}
