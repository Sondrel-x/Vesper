package vesper.gatedriver;

/** Run by test_collect.py. Not named Gate*, so it is not part of the driver jar. */
public final class CoordsCheck {
    private CoordsCheck() {}

    public static void main(String[] args) {
        same("-2.5 201 -0.5",GateCoords.at(-3,201,-1));
        same("0.5 201 3.5",GateCoords.at(0,201,3));
        same("-29999999.5 201 29999999.5",GateCoords.at(-30_000_000,201,29_999_999));
        for (int block=-40; block<=40; block++) {
            double centre=Double.parseDouble(GateCoords.centre(block));
            if ((int)Math.floor(centre)!=block) throw new AssertionError(block+" became "+centre);
        }
        System.out.println("PASS coordinates");
    }

    private static void same(String want, String got) {
        if (!want.equals(got)) throw new AssertionError("expected "+want+", got "+got);
    }
}
