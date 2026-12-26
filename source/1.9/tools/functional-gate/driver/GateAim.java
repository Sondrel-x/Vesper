package vesper.gatedriver;

/**
 * The view every step must have when a scene is captured. The game window grabs the mouse, so a hand on the desk turns
 * the camera after the teleport. No game classes, so CoordsCheck can run it on its own.
 */
final class GateAim {
    /** Hand sway and freshly visible sections need a moment after a correction. */
    static final long STILL=500_000_000L;
    final float yaw, pitch;
    private final double x, y, z;
    private long since;
    private boolean still;

    GateAim(double x, double y, double z, float yaw, float pitch) { this.x=x; this.y=y; this.z=z; this.yaw=yaw; this.pitch=pitch; }

    boolean turned(float yaw, float pitch) { return yaw!=this.yaw||pitch!=this.pitch; }

    /** Called once per drawn frame with the view it was drawn with. True once that view was right for long enough. */
    boolean steady(long now, double x, double y, double z, float yaw, float pitch) {
        boolean right=!turned(yaw,pitch)&&Math.abs(x-this.x)<0.01&&Math.abs(y-this.y)<0.01&&Math.abs(z-this.z)<0.01;
        if (right&&!still) since=now;
        still=right;
        return right&&now-since>=STILL;
    }
}
