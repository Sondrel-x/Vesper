/**
 * A tail or cape that trails behind: each bone eases towards the one before it. The easing uses real elapsed time, so
 * it moves the same at 30 and 240 FPS ("angle += (goal - angle) * 0.2" does not). Fixed arrays, nothing allocated per frame.
 * Run: java -ea LagChain.java
 */
public final class LagChain {
    private final float[] angle;
    private final float halfLife;
    private long last = Long.MIN_VALUE;

    /** halfLife: seconds until a bone has closed half the gap. */
    public LagChain(int bones, float halfLife) { angle = new float[bones]; this.halfLife = halfLife; }

    public float[] update(float goal, long nanos) {
        double dt = last == Long.MIN_VALUE ? 1e9 : (nanos - last) / 1e9;
        last = nanos;
        if (dt <= 0) return angle;
        if (dt > .5) { java.util.Arrays.fill(angle, goal); return angle; } // first frame, teleport or long freeze: no whip
        int steps = (int) Math.ceil(dt * 240); // small steps, because each bone chases a moving one
        float keep = (float) Math.pow(.5, dt / steps / halfLife);
        for (int s = 0; s < steps; s++) {
            float to = goal;
            for (int i = 0; i < angle.length; i++) to = angle[i] = to + (angle[i] - to) * keep;
        }
        return angle;
    }

    static float[] run(int fps) {
        var c = new LagChain(4, .08f);
        c.update(0, 0);
        for (int f = 1; f <= fps / 4; f++) c.update(30, f * 1_000_000_000L / fps);
        return c.angle;
    }
    public static void main(String[] args) {
        // Rates that divide a quarter second evenly, so every run ends at the same moment.
        float[] base = run(240);
        for (int fps : new int[]{20, 40, 60, 120, 480}) {
            float[] a = run(fps);
            for (int i = 0; i < 4; i++) assert Math.abs(a[i] - base[i]) < .5f : fps + " FPS, bone " + i + ": " + a[i] + " / " + base[i];
        }
        for (int i = 1; i < 4; i++) assert base[i] < base[i - 1] && base[i] > 0 : "the tip must trail the base";
        var c = new LagChain(4, .08f);
        c.update(0, 0);
        assert c.update(90, 2_000_000_000L)[3] == 90 : "snap after a freeze";
        System.out.println("LagChain verified.");
    }
}
