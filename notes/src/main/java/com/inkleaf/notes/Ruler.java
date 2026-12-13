package com.inkleaf.notes;

/** A ruler lying across the screen: where it is, how it is turned, and where the pen meets it. Plain Java. */
final class Ruler {
    float x, y;
    /** Radians, clockwise on screen. */
    float angle;
    /** Half its width, in screen pixels. */
    final float half;

    Ruler(float x, float y, float half) {
        this.x = x;
        this.y = y;
        this.half = half;
    }

    /** How far a point is from the middle line, to one side or the other. */
    float off(float px, float py) {
        return (float) (-(px - x) * Math.sin(angle) + (py - y) * Math.cos(angle));
    }

    boolean on(float px, float py) {
        return Math.abs(off(px, py)) <= half;
    }

    /** Which long edge a point is within {@code reach} of: 1, -1, or 0 for neither. */
    int edge(float px, float py, float reach) {
        float d = off(px, py);
        if (Math.abs(d - half) <= reach) return 1;
        return Math.abs(d + half) <= reach ? -1 : 0;
    }

    /** The point on that edge nearest to the given one. */
    float[] along(float px, float py, int side) {
        float past = off(px, py) - side * half;
        return new float[]{(float) (px + past * Math.sin(angle)), (float) (py - past * Math.cos(angle))};
    }

    /** Turns it to this angle, catching at every fifteenth degree. */
    void turn(float to) {
        double step = Math.toRadians(15), nearest = Math.rint(to / step) * step;
        angle = (float) (Math.abs(to - nearest) < Math.toRadians(2) ? nearest : to);
    }

    /** The angle as read on a protractor: anticlockwise from level, 0 to 179. */
    int degrees() {
        int d = (int) Math.round(Math.toDegrees(-angle)) % 180;
        return d < 0 ? d + 180 : d;
    }
}
