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
        aim();
        System.out.println("PASS coordinates");
    }

    /** A picture is only allowed after the right view was drawn for half a second without a break. */
    private static void aim() {
        var aim=new GateAim(0.5,201,24.5,90,25);
        long t=5, half=GateAim.STILL;
        view(false,aim.steady(t,0.5,201,24.5,90,25),"first frame");
        view(false,aim.steady(t+half-1,0.5,201,24.5,90,25),"too early");
        view(true,aim.steady(t+half,0.5,201,24.5,90,25),"held");
        // The first real run: the mouse turned vanilla's first scene by 1.8 and -3.9 degrees.
        view(false,aim.steady(t+half+1,0.5,201,24.5,91.8f,21.1f),"turned");
        view(true,aim.turned(91.8f,25)&&aim.turned(90,21.1f)&&!aim.turned(90,25),"correction needed");
        view(false,aim.steady(t+half+2,0.5,201,24.5,90,25),"just corrected");
        view(true,aim.steady(t+2*half+2,0.5,201,24.5,90,25),"held again");
        view(false,aim.steady(t+2*half+3,0.5,201,25.5,90,25),"walked away");
        view(false,aim.steady(t+4*half,0.5,202,24.5,90,25),"jumped");
    }
    private static void view(boolean want, boolean got, String what) {
        if (want!=got) throw new AssertionError("view: "+what);
    }

    private static void same(String want, String got) {
        if (!want.equals(got)) throw new AssertionError("expected "+want+", got "+got);
    }
}
