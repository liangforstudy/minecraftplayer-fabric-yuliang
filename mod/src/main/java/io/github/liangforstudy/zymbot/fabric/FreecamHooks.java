package io.github.liangforstudy.zymbot.fabric;

/** The mixins' way in to the package-private {@link Freecam}. */
public final class FreecamHooks {
    private FreecamHooks() {}

    /** True when the freecam took the mouse turn (the player doesn't turn). */
    public static boolean turn(double dx, double dy) {
        return Freecam.turn(dx, dy);
    }

    public static boolean active() { return Freecam.active(); }
    public static double x(float partial) { return Freecam.x(partial); }
    public static double y(float partial) { return Freecam.y(partial); }
    public static double z(float partial) { return Freecam.z(partial); }
    public static float yaw() { return Freecam.yaw(); }
    public static float pitch() { return Freecam.pitch(); }
}
