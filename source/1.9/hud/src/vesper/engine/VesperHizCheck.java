package vesper.engine;

import java.util.*;

/**
 * Unit check for vesperhiz (no game, no GL). Scenes of synthetic occluders are ray-cast at pixel centers into a depth
 * buffer exactly as the GPU rasterizes them; VesperHizCull.reduce models the compute shader's tile reduction. Checks:
 * module gating; depth/eye math; pyramid queries cover every pixel of a rect; the in-game transform verification;
 * hand-built occluder cases (culled behind a wall, visible in front / through a hole / off screen / at the camera);
 * every guard; the two-wall disocclusion regression (translated-eye rejection stays disabled); depth invalidation on
 * world replacement and chunk unload; guard retention across a stall; GL error scoping; indexed SSBO range restore; and randomized soundness: whatever is CULLED is
 * invisible at every pixel center of the frame that will be drawn - from the same camera behind arbitrary boxes, and
 * nothing at all is culled after a camera move behind a wall with holes. Candidate 3 wiring: the HiZ test as the
 * planner's region callback takes hidden regions out of every submission path (vanilla list, stage 1, MDI), and the
 * MDI command cache is reused while the visible set is unchanged. Real speed-up needs the game (desktop A/B).
 */
public final class VesperHizCheck {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("vesperhiz: "+what);
    }

    static void run(EngineMixinPlugin plugin) {
        modules(plugin);
        math();
        pyramid();
        transform();
        occluders();
        guards();
        twoWalls();
        epochs();
        retention();
        glErrors();
        bindings();
        randomStatic();
        randomMoving();
        wiring();
        System.out.println("Vesper HiZ occlusion verified.");
    }

    public static void main(String[] args) {
        run(new EngineMixinPlugin());
    }

    // ---- gating ----
    private static void modules(EngineMixinPlugin plugin) {
        String master="vesper.engine", key=master+"."+VesperHizCull.ID, terrain=master+"."+VesperTerrainPlan.ID;
        Module m=Modules.module(VesperHizCull.ID).orElseThrow();
        check(!m.defaultOn(), "off by default");
        System.clearProperty(key);
        System.clearProperty(terrain);
        check(!Modules.state(m, id -> false).on(), "off without a switch");
        System.setProperty(key, "auto");
        check(!Modules.state(m, id -> false).on(), "auto stays off (unverified rule)");
        System.setProperty(key, "on");
        check(Modules.state(m, id -> false).equals(new Modules.State(false, "requires vesperterrain")), "needs vesperterrain");
        System.setProperty(terrain, "on");
        check(Modules.state(m, id -> false).on(), "on with vesperterrain in standalone");
        for (String mod : VesperHizCull.CONFLICTS)
            check(Modules.state(m, mod::equals).equals(new Modules.State(false, "conflicts with "+mod)), "refused with "+mod);
        System.setProperty(terrain, "off");
        check(!Modules.state(m, id -> false).on(), "vesperterrain off");
        System.setProperty(terrain, "on");
        System.setProperty(master, "off");
        check(!Modules.state(m, id -> false).on(), "master off");
        System.clearProperty(master);
        System.clearProperty(key);
        System.clearProperty(terrain);
        for (String mixin : List.of("FrameMixin", "ChunkMixin", "ProjectionMixin", "DepthMixin", "UniformsMixin")) {
            String name="vesper.engine.mixin.vesperhiz."+mixin;
            check(plugin.applies(name, Map.of(VesperHizCull.ID, new Modules.State(true, "explicit on"))), mixin+" applies when on");
            check(!plugin.applies(name, Map.of(VesperHizCull.ID, new Modules.State(false, "explicit off"))), mixin+" skipped when off");
        }
    }

    // ---- synthetic view: R = identity (looking down -Z), symmetric perspective ----
    static final int W=160, H=90;
    static final double FOV_Y=Math.toRadians(70), NEAR=0.05, FAR=1024;

    static double[] perspective() {
        double f=1/Math.tan(FOV_Y/2), aspect=(double)W/H;
        double[] m=new double[16];
        m[0]=f/aspect; m[5]=f; m[10]=-(FAR+NEAR)/(FAR-NEAR); m[11]=-1; m[14]=-2*FAR*NEAR/(FAR-NEAR);
        return m;
    }
    static double[] translate(double x, double y, double z) {
        double[] m=new double[16];
        m[0]=m[5]=m[10]=m[15]=1;
        m[12]=x; m[13]=y; m[14]=z;
        return m;
    }

    private static void math() {
        double[] p=perspective();
        double[] model=VesperHizCull.depthModel(p);
        check(model!=null && Math.abs(model[0]-p[10])<1e-12 && Math.abs(model[1]-p[14])<1e-12, "perspective depth model");
        for (double t : new double[]{0.5, 1, 10, 100, 500, 1000}) {
            double d=0.5*(-p[10]+p[14]/t)+0.5;
            check(Math.abs(VesperHizCull.wOf(model, d)-t)<1e-6*t, "depth round trip at "+t);
        }
        check(VesperHizCull.wOf(model, 1.0)>=FAR*0.999, "far plane");
        check(Math.abs(VesperHizCull.impliedNear(model)-NEAR)<1e-9 && VesperHizCull.glDepthConvention(model), "GL depth convention");
        // Zero-to-one depth (NDC z = 0 at near) implies a different near plane under the GL formula: refused.
        double[] zeroToOne=p.clone();
        zeroToOne[10]=-FAR/(FAR-NEAR);
        zeroToOne[14]=-FAR*NEAR/(FAR-NEAR);
        var zm=VesperHizCull.depthModel(zeroToOne);
        check(zm!=null && !VesperHizCull.glDepthConvention(zm), "zero-to-one depth refused");
        double[] ortho=new double[16];
        ortho[0]=0.1; ortho[5]=0.1; ortho[10]=-0.01; ortho[14]=-1; ortho[15]=1;
        check(VesperHizCull.depthModel(ortho)==null, "orthographic refused");
        double[] eye=VesperHizCull.eyeOffset(p);
        check(eye!=null && Math.abs(eye[0])<1e-12 && Math.abs(eye[1])<1e-12 && Math.abs(eye[2])<1e-12, "eye at the camera");
        // View bobbing translates the eye; the depth model still holds.
        double[] bob=VesperHizCull.mul(p, translate(0.1, -0.05, 0.02));
        eye=VesperHizCull.eyeOffset(bob);
        check(eye!=null && Math.abs(eye[0]+0.1)<1e-9 && Math.abs(eye[1]-0.05)<1e-9 && Math.abs(eye[2]+0.02)<1e-9, "bobbed eye");
        check(VesperHizCull.depthModel(bob)!=null, "bobbed depth model");
        check(VesperHizCull.tileSize(1920)==8 && VesperHizCull.tileSize(2048)==8 && VesperHizCull.tileSize(2560)==16
                && VesperHizCull.tileSize(3840)==16 && VesperHizCull.tileSize(7680)==32, "tile sizes");
        for (int w : new int[]{1, 640, 1920, 2560, 3840, 7680})
            check(VesperHizCull.grid(w, VesperHizCull.tileSize(w))<=VesperHizCull.MAX_GRID, "grid bound "+w);
    }

    private static void pyramid() {
        Random random=new Random(1717);
        for (int pass=0; pass<20; pass++) {
            int w=1+random.nextInt(300), h=1+random.nextInt(200), tile=8*(1+random.nextInt(3));
            float[] depth=new float[w*h];
            for (int i=0; i<depth.length; i++) depth[i]=random.nextFloat();
            float[][] t=VesperHizCull.reduce(depth, w, h, tile);
            var pyr=new VesperHizCull.Pyramid(w, h, tile, VesperHizCull.grid(w, tile), VesperHizCull.grid(h, tile), t[0], t[1]);
            check(pyr.w[pyr.levels()-1]==1 && pyr.h[pyr.levels()-1]==1, "pyramid ends in one cell");
            float[] out=new float[2];
            for (int q=0; q<200; q++) {
                int x0=random.nextInt(w), x1=x0+random.nextInt(w-x0), y0=random.nextInt(h), y1=y0+random.nextInt(h-y0);
                float mx=0, mn=1;
                for (int y=y0; y<=y1; y++) for (int x=x0; x<=x1; x++) { mx=Math.max(mx, depth[y*w+x]); mn=Math.min(mn, depth[y*w+x]); }
                pyr.query(x0, y0, x1, y1, out);
                check(out[0]>=mx && out[1]<=mn, "query covers every pixel of the rect");
            }
            // One pixel reads its own tile at level 0.
            int x=random.nextInt(w), y=random.nextInt(h);
            pyr.query(x, y, x, y, out);
            int ti=(y/tile)*VesperHizCull.grid(w, tile)+x/tile;
            check(out[0]==t[0][ti] && out[1]==t[1][ti], "single pixel = its tile");
        }
    }

    private static double[] rotation(double yaw, double pitch) {
        double cy=Math.cos(yaw), sy=Math.sin(yaw), cp=Math.cos(pitch), sp=Math.sin(pitch);
        double[] ry={cy,0,-sy,0, 0,1,0,0, sy,0,cy,0, 0,0,0,1};
        double[] rx={1,0,0,0, 0,cp,sp,0, 0,-sp,cp,0, 0,0,0,1};
        return VesperHizCull.mul(rx, ry);
    }

    private static void transform() {
        double[] r=rotation(0.52, 0.17);
        double cx=100.3, cy=64.7, cz=-20.2;
        long kx=100, ky=64, kz=-21;
        double[] mv=VesperHizCull.mul(r, translate(kx-cx, ky-cy, kz-cz));
        check(VesperHizCull.transformMatches(r, mv, cx, cy, cz, kx, ky, kz), "R*T(K-camera) verified");
        check(!VesperHizCull.transformMatches(r, mv, cx, cy, cz, kx+1, ky, kz), "wrong camera term refused");
        check(!VesperHizCull.transformMatches(r, r, cx, cy, cz, kx, ky, kz), "fraction dropped refused");
        double[] scaled=mv.clone();
        scaled[0]*=1.01;
        check(!VesperHizCull.transformMatches(r, scaled, cx, cy, cz, kx, ky, kz), "different 3x3 refused");
        double[] projective=mv.clone();
        projective[3]=0.01;
        check(!VesperHizCull.transformMatches(r, projective, cx, cy, cz, kx, ky, kz), "projective row refused");
        // Region uniform -> camera term (vesperterrain: uniform = region origin - K).
        long[] k=VesperHizCull.cameraTerm(144, -64, -240, 128-100, -64-64, -256+21);
        check(k[0]==100 && k[1]==64 && k[2]==-21, "camera term "+Arrays.toString(k));
        k=VesperHizCull.cameraTerm(-16, 32, 0, -128+5, 0-70, 0-3);
        check(k[0]==-5 && k[1]==70 && k[2]==3, "camera term negative "+Arrays.toString(k));
    }

    // ---- synthetic scenes ----
    @FunctionalInterface
    interface Occluder { double hit(double ox, double oy, double oz, double dx, double dy, double dz); }

    /** Solid axis-aligned box (world blocks). */
    static Occluder box(double x0, double y0, double z0, double x1, double y1, double z1) {
        double[] b={x0,y0,z0,x1,y1,z1};
        return (ox, oy, oz, dx, dy, dz) -> slab(ox, oy, oz, dx, dy, dz, b);
    }

    /** Zero-thickness wall in the plane z=zp spanning [x0,x1]x[y0,y1], minus rectangular holes {x0,y0,x1,y1}. */
    static Occluder wall(double zp, double x0, double y0, double x1, double y1, List<double[]> holes) {
        return (ox, oy, oz, dx, dy, dz) -> {
            if (dz==0) return Double.POSITIVE_INFINITY;
            double t=(zp-oz)/dz;
            if (!(t>0)) return Double.POSITIVE_INFINITY;
            double x=ox+t*dx, y=oy+t*dy;
            if (x<x0 || x>x1 || y<y0 || y>y1) return Double.POSITIVE_INFINITY;
            for (double[] h : holes) if (x>h[0] && x<h[2] && y>h[1] && y<h[3]) return Double.POSITIVE_INFINITY;
            return t;
        };
    }

    static double slab(double ox, double oy, double oz, double dx, double dy, double dz, double[] b) {
        double t0=0, t1=Double.POSITIVE_INFINITY;
        double[] o={ox,oy,oz}, d={dx,dy,dz};
        for (int a=0; a<3; a++) {
            if (d[a]==0) {
                if (o[a]<b[a] || o[a]>b[a+3]) return Double.POSITIVE_INFINITY;
                continue;
            }
            double p=(b[a]-o[a])/d[a], q=(b[a+3]-o[a])/d[a];
            if (p>q) { double s=p; p=q; q=s; }
            t0=Math.max(t0, p);
            t1=Math.min(t1, q);
            if (t0>t1) return Double.POSITIVE_INFINITY;
        }
        return t0;
    }

    /** Pixel-center ray direction (R = identity): its parameter t equals clip w. */
    static double[] ray(double[] p, int i, int j) {
        double nx=(i+0.5)/W*2-1, ny=(j+0.5)/H*2-1;
        return new double[]{nx/p[0], ny/p[5], -1};
    }

    /** Window depth image (row 0 = bottom) of the occluders from the camera, stored as float like a depth buffer. */
    static float[] render(double[] p, double cx, double cy, double cz, List<Occluder> scene) {
        float[] depth=new float[W*H];
        for (int j=0; j<H; j++) for (int i=0; i<W; i++) {
            double[] d=ray(p, i, j);
            double t=Double.POSITIVE_INFINITY;
            for (Occluder o : scene) t=Math.min(t, o.hit(cx, cy, cz, d[0], d[1], d[2]));
            depth[j*W+i]=t<NEAR || t>=FAR ? 1f : (float)(0.5*(-p[10]+p[14]/t)+0.5);
        }
        return depth;
    }

    static VesperHizCull.Frame frame(double cx, double cy, double cz, List<Occluder> scene, long serial,
                                     List<double[]> fading, boolean fadingOverflow) {
        return frame(cx, cy, cz, scene, serial, 0, fading, fadingOverflow);
    }

    static VesperHizCull.Frame frame(double cx, double cy, double cz, List<Occluder> scene, long serial, long generation,
                                     List<double[]> fading, boolean fadingOverflow) {
        double[] p=perspective();
        float[] depth=render(p, cx, cy, cz, scene);
        int tile=VesperHizCull.tileSize(W);
        float[][] t=VesperHizCull.reduce(depth, W, H, tile);
        var pyr=new VesperHizCull.Pyramid(W, H, tile, VesperHizCull.grid(W, tile), VesperHizCull.grid(H, tile), t[0], t[1]);
        return new VesperHizCull.Frame(pyr, p, cx, cy, cz, serial, generation, fading, fadingOverflow);
    }

    /** Whether any pixel center of the frame drawn from (ex,ey,ez) shows the box in front of every occluder. */
    static boolean visibleFrom(double ex, double ey, double ez, List<Occluder> scene, int[] b) {
        double[] p=perspective();
        double[] bb={b[0],b[1],b[2],b[3],b[4],b[5]};
        for (int j=0; j<H; j++) for (int i=0; i<W; i++) {
            double[] d=ray(p, i, j);
            double tb=slab(ex, ey, ez, d[0], d[1], d[2], bb);
            if (!(tb>=NEAR) || tb>=FAR) continue;
            boolean hidden=false;
            for (Occluder o : scene) if (o.hit(ex, ey, ez, d[0], d[1], d[2])<tb) { hidden=true; break; }
            if (!hidden) return true;
        }
        return false;
    }

    static int test(VesperHizCull.Frame f, long frame, double ex, double ey, double ez, List<double[]> changed,
                    boolean overflow, int[] b) {
        return VesperHizCull.test(f, frame, ex, ey, ez, changed, overflow, b[0], b[1], b[2], b[3], b[4], b[5]);
    }

    static int[] rel(double cx, double cy, double cz, int x0, int y0, int z0, int x1, int y1, int z1) {
        int bx=(int)Math.floor(cx), by=(int)Math.floor(cy), bz=(int)Math.floor(cz);
        return new int[]{bx+x0, by+y0, bz+z0, bx+x1, by+y1, bz+z1};
    }

    // Camera far from the origin (large world coordinates), fractional position.
    static final double CX=1000.25, CY=70.5, CZ=-500.75;

    /** A wall 20 blocks ahead covering the whole screen. */
    static List<Occluder> bigWall(List<double[]> holes) {
        return List.of(wall(CZ-20, CX-60, CY-40, CX+60, CY+40, holes));
    }

    private static void occluders() {
        var scene=bigWall(List.of());
        var f=frame(CX, CY, CZ, scene, 10, List.of(), false);
        int[] deep=rel(CX, CY, CZ, -20, -20, -210, 20, 20, -200);
        check(test(f, 12, CX, CY, CZ, List.of(), false, deep)==VesperHizCull.CULLED, "box behind a wall is culled");
        check(!visibleFrom(CX, CY, CZ, scene, deep), "(scene sanity: it is really hidden)");
        int[] front=rel(CX, CY, CZ, -4, -4, -15, 4, 4, -10);
        check(test(f, 12, CX, CY, CZ, List.of(), false, front)==VesperHizCull.VISIBLE, "box in front of the wall");
        int[] straddle=rel(CX, CY, CZ, -4, -4, -30, 4, 4, -18);
        check(test(f, 12, CX, CY, CZ, List.of(), false, straddle)==VesperHizCull.VISIBLE, "box reaching through the wall");
        int[] offscreen=rel(CX, CY, CZ, 0, -20, -210, 400, 20, -200);
        check(test(f, 12, CX, CY, CZ, List.of(), false, offscreen)==VesperHizCull.VISIBLE, "box leaving the old screen");
        int[] around=rel(CX, CY, CZ, -8, -8, -8, 8, 8, 8);
        check(test(f, 12, CX, CY, CZ, List.of(), false, around)==VesperHizCull.VISIBLE, "box around the camera");
        int[] behindCam=rel(CX, CY, CZ, -8, -8, 20, 8, 8, 40);
        check(test(f, 12, CX, CY, CZ, List.of(), false, behindCam)==VesperHizCull.VISIBLE, "box behind the camera");
        // A hole in the wall in front of the box: sky (or the box) shows through.
        var holed=bigWall(List.of(new double[]{CX-3, CY-3, CX+3, CY+3}));
        var fh=frame(CX, CY, CZ, holed, 10, List.of(), false);
        check(visibleFrom(CX, CY, CZ, holed, deep), "(scene sanity: visible through the hole)");
        check(test(fh, 12, CX, CY, CZ, List.of(), false, deep)==VesperHizCull.VISIBLE, "box seen through a hole");
        // Nothing drawn at all: never culled.
        var empty=frame(CX, CY, CZ, List.of(), 10, List.of(), false);
        check(test(empty, 12, CX, CY, CZ, List.of(), false, deep)==VesperHizCull.VISIBLE, "sky only");
    }

    private static void guards() {
        var scene=bigWall(List.of());
        var f=frame(CX, CY, CZ, scene, 10, List.of(), false);
        int[] deep=rel(CX, CY, CZ, -20, -20, -210, 20, 20, -200);
        check(test(f, 11, CX, CY, CZ, List.of(), false, deep)==VesperHizCull.CULLED, "fresh");
        check(test(f, 10+VesperHizCull.MAX_AGE, CX, CY, CZ, List.of(), false, deep)==VesperHizCull.CULLED, "oldest usable");
        check(test(f, 11+VesperHizCull.MAX_AGE, CX, CY, CZ, List.of(), false, deep)==VesperHizCull.GUARDED, "too old");
        check(test(f, 9, CX, CY, CZ, List.of(), false, deep)==VesperHizCull.GUARDED, "from the future");
        // Translated-eye rejection is disabled: any real move keeps everything; eye-extraction rounding does not.
        check(test(f, 12, CX+1e-9, CY, CZ-1e-9, List.of(), false, deep)==VesperHizCull.CULLED, "rounding-level eye jitter culls");
        check(test(f, 12, CX+0.05, CY, CZ-0.05, List.of(), false, deep)==VesperHizCull.GUARDED, "small move guarded");
        check(test(f, 12, CX+2, CY, CZ, List.of(), false, deep)==VesperHizCull.GUARDED, "large move guarded");
        check(test(f, 12, CX, CY, CZ, List.of(), true, deep)==VesperHizCull.GUARDED, "change overflow");
        // A changed block in front of the box inside its footprint (the wall may have just lost it).
        double[] inFront={CX, CY, CZ-20, CX+1, CY+1, CZ-19};
        check(test(f, 12, CX, CY, CZ, List.of(inFront), false, deep)==VesperHizCull.GUARDED, "changed block in front");
        double[] behind={CX, CY, CZ-300, CX+1, CY+1, CZ-299};
        check(test(f, 12, CX, CY, CZ, List.of(behind), false, deep)==VesperHizCull.CULLED, "changed block behind");
        double[] aside={CX+45, CY, CZ-100, CX+46, CY+1, CZ-99};
        check(test(f, 12, CX, CY, CZ, List.of(aside), false, deep)==VesperHizCull.CULLED, "changed block elsewhere on screen");
        double[] atCamera={CX-0.5, CY-0.5, CZ-0.5, CX+0.5, CY+0.5, CZ+0.5};
        check(test(f, 12, CX, CY, CZ, List.of(atCamera), false, deep)==VesperHizCull.GUARDED, "changed block at the camera");
        // Sections still fading in when the depth was captured.
        var fading=frame(CX, CY, CZ, scene, 10, List.<double[]>of(new double[]{CX-8, CY-8, CZ-40, CX+8, CY+8, CZ-24}), false);
        check(test(fading, 12, CX, CY, CZ, List.of(), false, deep)==VesperHizCull.GUARDED, "fading section in front");
        var overflow=frame(CX, CY, CZ, scene, 10, List.of(), true);
        check(test(overflow, 12, CX, CY, CZ, List.of(), false, deep)==VesperHizCull.GUARDED, "fading overflow");
        // Near the camera: never culled even if behind something.
        var close=List.of(wall(CZ-1, CX-60, CY-40, CX+60, CY+40, List.of()));
        var fc=frame(CX, CY, CZ, close, 10, List.of(), false);
        int[] near=rel(CX, CY, CZ, -1, -1, -3, 1, 1, -2);
        check(VesperHizCull.test(fc, 12, CX, CY, CZ, List.of(), false, near[0], near[1], near[2], near[3], near[4], near[5])
                !=VesperHizCull.VISIBLE, "(near box is behind the close wall)");
        check(test(fc, 12, CX, CY, CZ, List.of(), false, near)==VesperHizCull.GUARDED, "near guard");
        // Disocclusion: a wall 5 blocks ahead hides a far box from the old camera; 1.5 blocks to the left the box shows
        // past the wall's edge. The pyramid alone culls it; the parallax guard keeps it.
        var edge=List.of(wall(CZ-5, CX-5, CY-40, CX+60, CY+40, List.of()));
        var fe=frame(CX, CY, CZ, edge, 10, List.of(), false);
        int[] far=new int[]{(int)Math.floor(CX-232), (int)Math.floor(CY-20), (int)Math.floor(CZ-310),
                (int)Math.floor(CX-150), (int)Math.floor(CY+20), (int)Math.floor(CZ-300)};
        check(!visibleFrom(CX, CY, CZ, edge, far), "(scene sanity: hidden from the old camera)");
        check(visibleFrom(CX-1.5, CY, CZ, edge, far), "(scene sanity: visible after the move)");
        check(test(fe, 12, CX, CY, CZ, List.of(), false, far)==VesperHizCull.CULLED, "static camera culls");
        check(test(fe, 12, CX-1.5, CY, CZ, List.of(), false, far)==VesperHizCull.GUARDED, "disocclusion guarded");
    }

    /**
     * Review regression: two overlapping walls at different depths cover the whole old view, a lateral move of 0.2
     * blocks opens a gap between their edges through which a far box shows at a pixel center. Widening the old
     * footprint by parallax still finds only wall depth in front of the box (the earlier algorithm culled it), so a
     * translated eye must never cull.
     */
    private static void twoWalls() {
        double[] p=perspective();
        int column=60;
        double tan=((column+0.5)/W*2-1)/p[0]; // pixel-center ray: x advances tan per block of depth
        double move=0.2, gap=0.005, ex=CX+move;
        double frontEdge=ex+tan*20-gap, backEdge=ex+tan*24+gap; // new-eye ray misses both edges by `gap`
        var scene=List.of(wall(CZ-20, CX-60, CY-40, frontEdge, CY+40, List.of()),
                wall(CZ-24, backEdge, CY-40, CX+60, CY+40, List.of()));
        double bx=ex+tan*300;
        int[] far={(int)Math.floor(bx-10), (int)Math.floor(CY-10), (int)Math.floor(CZ-310),
                (int)Math.floor(bx+10), (int)Math.floor(CY+10), (int)Math.floor(CZ-300)};
        check((frontEdge-CX)/20>(backEdge-CX)/24, "(two walls overlap in the old view)");
        check(!visibleFrom(CX, CY, CZ, scene, far), "(two walls hide the box from the old camera)");
        check(visibleFrom(ex, CY, CZ, scene, far), "(the box shows through the gap after the move)");
        var f=frame(CX, CY, CZ, scene, 10, List.of(), false);
        check(test(f, 12, CX, CY, CZ, List.of(), false, far)==VesperHizCull.CULLED, "two walls: static camera culls");
        check(test(f, 12, ex, CY, CZ, List.of(), false, far)==VesperHizCull.GUARDED, "two walls: translated eye guarded");
        // Same along the other axes and for a smaller move.
        check(test(f, 12, CX, CY+move, CZ, List.of(), false, far)==VesperHizCull.GUARDED, "two walls: vertical move guarded");
        check(test(f, 12, CX, CY, CZ-move, List.of(), false, far)==VesperHizCull.GUARDED, "two walls: forward move guarded");
        check(test(f, 12, CX+0.001, CY, CZ, List.of(), false, far)==VesperHizCull.GUARDED, "two walls: tiny move guarded");
    }

    /**
     * Depth invalidation: a world replacement or chunk unload discards the current pyramid and any readback in flight;
     * depth captured afterwards (stale meshes may still be drawn) is guarded around the unloaded chunk's column.
     */
    private static void epochs() {
        var scene=bigWall(List.of());
        int[] deep=rel(CX, CY, CZ, -20, -20, -210, 20, 20, -200);
        // World replacement.
        var world=new VesperHizCull.Epoch();
        var f=frame(CX, CY, CZ, scene, 10, world.stamp(), List.of(), false);
        long inFlight=world.stamp();
        check(world.usable(f) && world.accepts(inFlight), "fresh depth usable");
        check(!world.usable(null), "no pyramid is not usable");
        world.invalidate();
        check(!world.usable(f), "world change discards the pyramid");
        check(!world.accepts(inFlight), "world change rejects a readback in flight");
        var g=frame(CX, CY, CZ, scene, 20, world.stamp(), List.of(), false);
        check(world.usable(g), "depth from the new world usable");
        // Chunk unload: the wall 20 blocks ahead lies in the chunk column below.
        var chunks=new VesperHizCull.Epoch();
        var before=frame(CX, CY, CZ, scene, 10, chunks.stamp(), List.of(), false);
        long pending=chunks.stamp();
        chunks.invalidate();
        check(!chunks.usable(before) && !chunks.accepts(pending), "chunk unload discards older depth and readbacks");
        int fx=(int)Math.floor(CX), fz=(int)Math.floor(CZ-20);
        double[] column=VesperHizCull.chunkColumn(Math.floorDiv(fx, 16), Math.floorDiv(fz, 16));
        check(column[0]<=fx && fx<column[3] && column[2]<=fz && fz<column[5] && column[1]<0 && column[4]>320, "chunk column box");
        var after=frame(CX, CY, CZ, scene, 20, chunks.stamp(), List.of(), false); // meshes not cleared yet
        check(chunks.usable(after), "depth after the unload usable");
        check(test(after, 22, CX, CY, CZ, List.of(), false, deep)==VesperHizCull.CULLED, "(without the guard it culls)");
        check(test(after, 22, CX, CY, CZ, List.<double[]>of(column), false, deep)==VesperHizCull.GUARDED,
                "unloaded column in front guarded");
        double[] aside=VesperHizCull.chunkColumn(Math.floorDiv(fx-48, 16), Math.floorDiv(fz, 16));
        check(test(after, 22, CX, CY, CZ, List.<double[]>of(aside), false, deep)==VesperHizCull.CULLED,
                "unloaded column off the footprint does not guard");
    }

    /** Review regression: a frame stall longer than the keep time must not expire the overflow guard on its own. */
    private static void retention() {
        long keep=3_000_000_000L, start=Long.MAX_VALUE-keep/2; // nanoTime may wrap inside the window
        check(VesperHizCull.retained(start, 10, start+keep*5, 11, keep, 180), "a stall alone keeps a recorded change");
        check(VesperHizCull.retained(start, 10, start+keep-1, 1000, keep, 180), "frames alone keep a recorded change");
        check(!VesperHizCull.retained(start, 10, start+keep, 190, keep, 180), "both limits passed");
        var quiet=new VesperHizCull.Quiet(keep, 180);
        check(!quiet.active(start, 1), "nothing requested");
        quiet.request();
        long now=start+keep*5; // the stall before the next frame start consumes none of the window
        check(quiet.active(now, 10), "overflow guards the next frame however late it comes");
        now+=keep*5;
        check(quiet.active(now, 11), "a stall inside the window does not expire it");
        check(quiet.active(now, 189), "guarded for the whole frame minimum");
        check(!quiet.active(now, 190), "expires after both limits");
        quiet.request();
        check(quiet.active(now, 200) && quiet.active(now+1, 500), "many quick frames do not expire it either");
        quiet.request();
        check(quiet.active(now+keep-1, 600) && quiet.active(now+keep+1, 800), "a new request restarts the window");
        check(!quiet.active(now+2*keep, 801), "then expires");
    }

    /** Resize/readback checks: the operation's own error is reported, an earlier pending one is not, a lost context is. */
    private static void glErrors() {
        var pending=new ArrayDeque<Integer>();
        java.util.function.IntSupplier errors=() -> pending.isEmpty() ? 0 : pending.poll();
        int[] ran={0};
        pending.add(0x502);
        check(VesperHizCull.checked(errors, () -> ran[0]++)==0 && ran[0]==1, "an earlier error is not blamed on the operation");
        pending.add(0x502);
        check(VesperHizCull.checked(errors, () -> pending.add(0x505))==0x505, "the operation's own failure is reported");
        check(VesperHizCull.checked(() -> 0x507, () -> ran[0]++)==0x507 && ran[0]==2, "a lost context fails, without looping");
    }

    /** Indexed SSBO binding 0 restore: a ranged binding keeps offset and size, a whole-buffer one uses Base. */
    private static void bindings() {
        check(!VesperHizCull.rangedRestore(0, 0), "no buffer: Base(0)");
        check(!VesperHizCull.rangedRestore(7, 0), "whole buffer: Base");
        check(VesperHizCull.rangedRestore(7, 256), "range: BindBufferRange");
    }

    /** Same camera: random boxes of any layering; a CULLED region is hidden at every pixel center. */
    private static void randomStatic() {
        Random random=new Random(1777);
        int culled=0, visible=0;
        for (int scene=0; scene<30; scene++) {
            double cx=CX+random.nextDouble()*100, cy=CY+random.nextDouble()*20, cz=CZ+random.nextDouble()*100;
            List<Occluder> occ=new ArrayList<>();
            int n=1+random.nextInt(5);
            for (int i=0; i<n; i++) {
                double x=cx-25+random.nextDouble()*50, y=cy-15+random.nextDouble()*30, z=cz-10-random.nextDouble()*50;
                double sx=2+random.nextDouble()*28, sy=2+random.nextDouble()*18, sz=1+random.nextDouble()*9;
                occ.add(box(x-sx, y-sy, Math.min(z-sz, cz-3.5), x+sx, y+sy, Math.min(z+sz, cz-3)));
            }
            var f=frame(cx, cy, cz, occ, 100, List.of(), false);
            for (int k=0; k<30; k++) {
                int x0=(int)Math.floor(cx-60+random.nextDouble()*120), y0=(int)Math.floor(cy-40+random.nextDouble()*80);
                int z1=(int)Math.floor(cz-5-random.nextDouble()*150);
                int[] b={x0, y0, z1-4-random.nextInt(60), x0+4+random.nextInt(60), y0+4+random.nextInt(44), z1};
                int r=test(f, 102, cx, cy, cz, List.of(), false, b);
                if (r==VesperHizCull.CULLED) {
                    culled++;
                    check(!visibleFrom(cx, cy, cz, occ, b), "static false cull: scene "+scene+" box "+Arrays.toString(b));
                } else if (r==VesperHizCull.VISIBLE) visible++;
            }
        }
        check(culled>0 && visible>0, "random static scenes exercise both outcomes ("+culled+" culled)");
    }

    /**
     * Camera moved (up to 1.5 blocks) since the depth frame, one zero-thickness wall with holes (>= 3 blocks) 8..40
     * blocks ahead: translated-eye rejection is disabled, so nothing is culled (and anything that were would have to be
     * hidden at every pixel center of the frame drawn from the new eye).
     */
    private static void randomMoving() {
        Random random=new Random(1789);
        int culled=0, guarded=0;
        final double maxMove=1.5;
        for (int scene=0; scene<40; scene++) {
            double cx=CX+random.nextDouble()*50, cy=CY+random.nextDouble()*10, cz=CZ+random.nextDouble()*50;
            double zp=cz-8-random.nextDouble()*32;
            double hx=10+random.nextDouble()*50, hy=8+random.nextDouble()*30;
            double ox=cx-15+random.nextDouble()*30, oy=cy-10+random.nextDouble()*20;
            List<double[]> holes=new ArrayList<>();
            int nh=random.nextInt(4);
            for (int i=0; i<nh; i++) {
                double x=ox-hx+random.nextDouble()*2*hx, y=oy-hy+random.nextDouble()*2*hy;
                double w=3+random.nextDouble()*8, h=3+random.nextDouble()*8;
                holes.add(new double[]{x, y, x+w, y+h});
            }
            List<Occluder> occ=List.of(wall(zp, ox-hx, oy-hy, ox+hx, oy+hy, holes));
            var f=frame(cx, cy, cz, occ, 200, List.of(), false);
            for (int k=0; k<25; k++) {
                double dist=zp-2-random.nextDouble()*200;
                int z1=(int)Math.floor(dist);
                int x0=(int)Math.floor(ox-hx*3+random.nextDouble()*hx*6), y0=(int)Math.floor(oy-hy*3+random.nextDouble()*hy*6);
                int[] b={x0, y0, z1-2-random.nextInt(40), x0+2+random.nextInt(60), y0+2+random.nextInt(40), z1};
                double ux=random.nextGaussian(), uy=random.nextGaussian(), uz=random.nextGaussian();
                double len=Math.sqrt(ux*ux+uy*uy+uz*uz), move=0.01+random.nextDouble()*(maxMove-0.01);
                if (len==0) len=1;
                double ex=cx+ux/len*move, ey=cy+uy/len*move, ez=cz+uz/len*move;
                int r=test(f, 202, ex, ey, ez, List.of(), false, b);
                if (r==VesperHizCull.CULLED) {
                    culled++;
                    check(!visibleFrom(ex, ey, ez, occ, b), "moving false cull: scene "+scene+" box "+Arrays.toString(b)
                            +" move "+move);
                } else if (r==VesperHizCull.GUARDED) guarded++;
            }
        }
        check(culled==0 && guarded>0, "random moving scenes: translated eye never culls ("+culled+"/"+guarded+")");
    }

    // ---- candidate 3: HiZ -> region callback -> planner -> MDI ----
    /** A section candidate with camera term K = (-5,-6,-7) (uniform = section origin - K), as VesperTerrainMdiCheck. */
    private static VesperTerrainPlan.Candidate section(int index, int sx, int sy, int sz, int base, Object matrix) {
        return new VesperTerrainPlan.Candidate(index, VesperTerrainPlan.place(sx, sy, sz), sx, sy, sz, base, 40, 60,
                sx*16+5, sy*16+6, sz*16+7, 1f, matrix, 256, 256);
    }

    private static final class Draws implements VesperTerrainMdi.Gpu {
        final List<Integer> regions=new ArrayList<>();
        final List<Integer> lengths=new ArrayList<>();
        private int region=-1;
        public void clearErrors() {}
        public void uniform(int r) { region=r; }
        public boolean setup() { return true; }
        public void bindVertices() {}
        public void bindIndices() {}
        public void bindIndirect() {}
        public void multiDrawIndirect(long offset, int drawCount) { regions.add(region); lengths.add(drawCount); }
        public void unbindIndirect() {}
        public int error() { return 0; }
    }

    /**
     * The HiZ test installed as vesperterrain's region callback (after the frustum test, VesperTerrainPlan.both, exactly
     * as VesperTerrain plans): a region hidden behind the wall is taken out of vanilla's list AND left out of the
     * regions both submitters draw, so it costs no draw call on any path; the MDI command cache matches while the
     * visible set is unchanged (commands reused across frames) and rebuilds once a camera move makes HiZ keep it.
     * The planner's region uniforms also give HiZ's transform verification the camera term it expects.
     */
    private static void wiring() {
        var scene=bigWall(List.of());
        var f=frame(CX, CY, CZ, scene, 10, List.of(), false);
        double[] eye={CX, CY, CZ};
        int[] asked={0}, culled={0};
        VesperTerrainPlan.Visibility hiz=(x0, y0, z0, x1, y1, z1) -> {
            asked[0]++;
            int r=VesperHizCull.test(f, 12, eye[0], eye[1], eye[2], List.of(), false, x0, y0, z0, x1, y1, z1);
            if (r==VesperHizCull.CULLED) { culled[0]++; return false; }
            return true;
        };
        int[] frustumAsked={0};
        VesperTerrainPlan.Visibility frustum=(x0, y0, z0, x1, y1, z1) -> { frustumAsked[0]++; return true; };
        var test=VesperTerrainPlan.both(frustum, hiz);
        Object matrix=new Object();
        // Sections 62/63 share a region (x 992..1024); z section -45 (z -720..-704) is ~210 blocks behind the wall,
        // z section -33 (z -528..-512) reaches through the wall at z -520.75: visible.
        List<VesperTerrainPlan.Candidate> c=List.of(section(1, 62, 4, -45, 0, matrix), section(2, 63, 4, -45, 400, matrix),
                section(3, 62, 4, -33, 800, matrix));
        check(VesperTerrainPlan.place(62, 4, -45).region()!=VesperTerrainPlan.place(62, 4, -33).region(), "(two regions)");
        var r=VesperTerrainPlan.plan(4, c, test, new Object());
        check(frustumAsked[0]==2 && asked[0]==2, "HiZ asked once per frustum-visible region");
        check(r.culled()==1 && culled[0]==1 && r.regions().size()==1, "the hidden region is culled by HiZ");
        check(r.taken()==3 && Arrays.equals(r.keep(), new int[]{0}), "hidden sections are taken: vanilla does not draw them");
        check(r.counts().length==1 && r.bases()[0]==800, "only the visible section has a command");
        for (var run : r.runs()) check(run.region()==0, "stage 1 draws only the visible region");
        var gpu=new Draws();
        check(VesperTerrainMdi.submit(r, 0, gpu, true)==1 && gpu.regions.equals(List.of(0)) && gpu.lengths.equals(List.of(1)),
                "MDI draws only the visible region");
        // HiZ verify(): region uniform -> camera term -K of the candidates.
        var region=r.regions().get(0);
        long[] k=VesperHizCull.cameraTerm(region.minX(), region.minY(), region.minZ(), region.x(), region.y(), region.z());
        check(k[0]==-5 && k[1]==-6 && k[2]==-7, "planner uniforms carry the camera term HiZ verifies "+Arrays.toString(k));
        // Frame 2, same camera and depth: same visible set, MDI commands reused.
        var cache=new VesperTerrainMdi.Cache();
        cache.store(r.counts(), r.bases(), 0, 1);
        var again=VesperTerrainPlan.plan(4, c, test, new Object());
        check(cache.matches(again.counts(), again.bases(), 1), "unchanged visibility reuses the MDI commands");
        // Camera moved: HiZ cannot bound disocclusion, keeps the region; the commands are rebuilt.
        eye[0]+=0.5;
        var moved=VesperTerrainPlan.plan(4, c, test, new Object());
        check(moved.culled()==0 && moved.regions().size()==2 && moved.counts().length==3, "moved camera: HiZ keeps everything");
        check(!cache.matches(moved.counts(), moved.bases(), 1), "changed visibility rebuilds the MDI commands");
        gpu=new Draws();
        check(VesperTerrainMdi.submit(moved, 0, gpu, false)==2, "both regions drawn after the move");
        // No HiZ (module off or no pyramid yet): the frustum test alone, nothing culled by occlusion.
        var plain=VesperTerrainPlan.plan(4, c, VesperTerrainPlan.both(frustum, null), new Object());
        check(plain.culled()==0 && plain.regions().size()==2, "without HiZ only the frustum culls");
    }
}
