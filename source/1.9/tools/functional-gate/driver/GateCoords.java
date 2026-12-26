package vesper.gatedriver;

import java.util.Locale;

/** Command coordinates. No game classes, so CoordsCheck can run it on its own. */
final class GateCoords {
    private GateCoords() {}

    /** Centre of a block column: block -3 spans -3 to -2, so its centre is -2.5. Never in exponent form. */
    static String centre(int block) { return String.format(Locale.ROOT,"%.1f",block+0.5); }

    static String at(int x, int y, int z) { return centre(x)+" "+y+" "+centre(z); }
}
