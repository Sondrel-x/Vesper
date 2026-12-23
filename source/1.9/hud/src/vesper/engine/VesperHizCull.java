package vesper.engine;

import java.util.*;
import java.util.function.IntSupplier;

/**
 * Pure hierarchical-Z logic for the vesperhiz module (no Minecraft or GL types; unit-checked by VesperHizCheck).
 *
 * The GPU reduces the previous frame's opaque terrain depth to T x T pixel tiles (max and min window depth per tile);
 * {@link Pyramid} builds the remaining levels on the CPU. A region AABB is projected with the view of the frame that
 * produced the depth (reprojection: the depth is only ever compared in the space it was rendered in) and culled only if
 * its nearest point lies behind the farthest occluder over every tile its footprint touches. Because the depth is a few
 * frames old, the camera may have moved. Rotation is exact under reprojection, but translation is not: widening the
 * old footprint cannot see a gap that opens between two overlapping occluders at different depths (both cover the old
 * view, lateral travel separates their edges), so ANY eye translation since the depth frame keeps everything visible
 * (EYE_EPS only absorbs rounding in the eye extraction). Anything near the camera, crossing the old near plane, leaving
 * the old screen, near a block that changed or a chunk that unloaded (or a section that was still fading in when the
 * depth was captured) also stays visible, and depth from before a world change or chunk unload is never used (Epoch).
 * "GUARDED" = the pyramid alone would have culled it, a guard kept it.
 *
 * Matrices are column-major double[16] (JOML order): element (row r, column c) = m[c*4+r].
 */
final class VesperHizCull {
    private VesperHizCull(){}
    /** Module metadata lives here (no Minecraft types) so Modules never loads the GL glue in VesperHiz. */
    static final String ID="vesperhiz";
    /** Same renderer conflicts as vesperterrain, whose region callback this module feeds. */
    static final Set<String> CONFLICTS=VesperTerrainPlan.CONFLICTS;

    static final int VISIBLE=0, CULLED=1, GUARDED=2;
    /** Clip w below which a corner counts as at or behind the old near plane (blocks). */
    static final double NEAR_W=0.1;
    /** Boxes closer than this to the old or the current camera are never culled (blocks). */
    static final double NEAR_GUARD=2.0;
    /**
     * Eye travel since the depth frame beyond which nothing is culled (blocks). Translated-eye rejection is disabled
     * (see the class comment, VesperHizCheck.twoWalls): this only absorbs floating-point noise of eyeOffset.
     */
    static final double EYE_EPS=1e-6;
    /** Vertical extent of the guard box of an unloaded chunk column (blocks, beyond any world height). */
    static final int COLUMN_Y=4096;
    /** Absolute depth margin and box inflation (blocks). */
    static final double SLACK=0.5;
    /** Relative depth margin (depth-buffer precision at long range). */
    static final double DEPTH_REL=0.005;
    /** Occluder thickness allowance in the parallax bound (blocks): the nearest occluder may sit up to this in front. */
    static final double THICK=1.0;
    /** Smallest allowed parallax denominator (blocks); nearer occluders with a moving camera are not trusted. */
    static final double MIN_DEN=0.5;
    /** Depth frames older than this many frames are not used. */
    static final int MAX_AGE=6;
    /** Pixel dilation of every footprint (rasterization at pixel centers, rounding). */
    static final int DILATE_PX=3;
    /** Level-0 grids stay at or below this many tiles across. */
    static final int MAX_GRID=256;
    /** Window depth at or above this is the cleared value (sky): no occluder. */
    static final float CLEAR=1.0f-1e-7f;

    /** Tile edge in pixels for a depth buffer this wide: 8 * k, the smallest k that keeps the grid <= MAX_GRID. */
    static int tileSize(int width) {
        int k=Math.max(1,(width+8*MAX_GRID-1)/(8*MAX_GRID));
        return 8*k;
    }
    static int grid(int pixels, int tile) { return (pixels+tile-1)/tile; }

    /** Max/min window-depth pyramid over tiles of a W x H depth buffer; level 0 holds one value per tile. */
    static final class Pyramid {
        final int screenW, screenH, tile;
        final int[] w, h;
        final float[][] max, min;

        /** max0/min0: row-major level 0 (row 0 = bottom tile row, GL window origin), gw x gh tiles. */
        Pyramid(int screenW, int screenH, int tile, int gw, int gh, float[] max0, float[] min0) {
            if (screenW<=0||screenH<=0||tile<=0||gw!=grid(screenW,tile)||gh!=grid(screenH,tile)
                    ||max0.length<gw*gh||min0.length<gw*gh) throw new IllegalArgumentException("pyramid shape");
            this.screenW=screenW; this.screenH=screenH; this.tile=tile;
            List<int[]> dims=new ArrayList<>();
            int cw=gw, ch=gh;
            dims.add(new int[]{cw,ch});
            while (cw>1||ch>1) { cw=(cw+1)/2; ch=(ch+1)/2; dims.add(new int[]{cw,ch}); }
            int n=dims.size();
            w=new int[n]; h=new int[n]; max=new float[n][]; min=new float[n][];
            for (int l=0; l<n; l++) { w[l]=dims.get(l)[0]; h[l]=dims.get(l)[1]; }
            max[0]=Arrays.copyOf(max0,gw*gh);
            min[0]=Arrays.copyOf(min0,gw*gh);
            for (int l=1; l<n; l++) {
                int pw=w[l-1], ph=h[l-1];
                float[] mx=new float[w[l]*h[l]], mn=new float[w[l]*h[l]];
                for (int y=0; y<h[l]; y++) for (int x=0; x<w[l]; x++) {
                    float a=-Float.MAX_VALUE, b=Float.MAX_VALUE;
                    for (int dy=0; dy<2; dy++) for (int dx=0; dx<2; dx++) {
                        int sx=2*x+dx, sy=2*y+dy;
                        if (sx>=pw||sy>=ph) continue;
                        a=Math.max(a,max[l-1][sy*pw+sx]);
                        b=Math.min(b,min[l-1][sy*pw+sx]);
                    }
                    mx[y*w[l]+x]=a; mn[y*w[l]+x]=b;
                }
                max[l]=mx; min[l]=mn;
            }
        }

        int levels() { return w.length; }

        /**
         * Max and min depth over (a superset of) the inclusive pixel rect, read from the coarsest level at which the
         * rect spans at most 4 x 4 cells. out[0]=max, out[1]=min.
         */
        void query(int x0, int y0, int x1, int y1, float[] out) {
            x0=clamp(x0,0,screenW-1); x1=clamp(x1,0,screenW-1);
            y0=clamp(y0,0,screenH-1); y1=clamp(y1,0,screenH-1);
            int tx0=x0/tile, tx1=x1/tile, ty0=y0/tile, ty1=y1/tile;
            int l=0;
            while (l+1<levels()&&((tx1>>l)-(tx0>>l)>3||(ty1>>l)-(ty0>>l)>3)) l++;
            float a=-Float.MAX_VALUE, b=Float.MAX_VALUE;
            for (int y=ty0>>l; y<=Math.min(h[l]-1,ty1>>l); y++)
                for (int x=tx0>>l; x<=Math.min(w[l]-1,tx1>>l); x++) {
                    a=Math.max(a,max[l][y*w[l]+x]);
                    b=Math.min(b,min[l][y*w[l]+x]);
                }
            out[0]=a; out[1]=b;
        }

        /** Query by NDC rect (must lie inside [-1,1]^2), dilated by DILATE_PX pixels. */
        void queryNdc(double nx0, double ny0, double nx1, double ny1, float[] out) {
            int x0=(int)Math.floor((nx0*0.5+0.5)*screenW)-DILATE_PX, x1=(int)Math.floor((nx1*0.5+0.5)*screenW)+DILATE_PX;
            int y0=(int)Math.floor((ny0*0.5+0.5)*screenH)-DILATE_PX, y1=(int)Math.floor((ny1*0.5+0.5)*screenH)+DILATE_PX;
            query(x0,y0,x1,y1,out);
        }
    }

    private static int clamp(int v, int lo, int hi) { return v<lo?lo:v>hi?hi:v; }

    /**
     * Window depth -> clip w for a perspective view: requires row2 = -a*row3 + (0,0,0,b) with b<0 (true for any
     * OpenGL perspective projection times a rigid view, including view bobbing). Returns {a,b}, or null otherwise.
     */
    static double[] depthModel(double[] pv) {
        double[] r2={pv[2],pv[6],pv[10],pv[14]}, r3={pv[3],pv[7],pv[11],pv[15]};
        int k=0;
        for (int i=1; i<3; i++) if (Math.abs(r3[i])>Math.abs(r3[k])) k=i;
        if (Math.abs(r3[k])<1e-6) return null; // orthographic
        double a=-r2[k]/r3[k];
        for (int i=0; i<3; i++)
            if (Math.abs(r2[i]+a*r3[i])>1e-4*(Math.abs(r2[i])+Math.abs(a*r3[i]))+1e-6) return null;
        double b=r2[3]+a*r3[3];
        if (!(b<0)||!Double.isFinite(a)||!Double.isFinite(b)) return null;
        return new double[]{a,b};
    }

    /**
     * Near plane implied by the model under the OpenGL convention (NDC z = -1 at the near plane, window = ndc/2 + 1/2).
     * Minecraft's is 0.05; a zero-to-one or reversed depth convention gives a different value and is refused.
     */
    static double impliedNear(double[] model) { return model[1]/(model[0]-1); }
    static boolean glDepthConvention(double[] model) {
        double n=impliedNear(model);
        return n>0.04&&n<0.06;
    }

    /** Clip w of window depth d under the model {a,b}; +infinity at or past the far plane. */
    static double wOf(double[] model, double d) {
        double den=(2*d-1)+model[0];
        if (!(den<0)) return Double.POSITIVE_INFINITY;
        return model[1]/den;
    }

    static double[] mul(double[] a, double[] b) {
        double[] r=new double[16];
        for (int c=0; c<4; c++) for (int row=0; row<4; row++) {
            double s=0;
            for (int k=0; k<4; k++) s+=a[k*4+row]*b[c*4+k];
            r[c*4+row]=s;
        }
        return r;
    }

    /**
     * Whether a section's shader transform equals P*R*(p - camera): the section ModelView must be R*T(t) (same 3x3, no
     * projective row) and the camera term K of the section positions must satisfy camera + t = K. K comes from the
     * region uniform vesperterrain wrote (region origin minus uniform position) in the same frame.
     */
    static boolean transformMatches(double[] r, double[] mv, double camX, double camY, double camZ,
                                    long kx, long ky, long kz) {
        for (int i : new int[]{3,7,11}) if (Math.abs(r[i])>1e-5||Math.abs(mv[i])>1e-5) return false;
        if (Math.abs(r[15]-1)>1e-5||Math.abs(mv[15]-1)>1e-5) return false;
        for (int c=0; c<3; c++) for (int row=0; row<3; row++)
            if (Math.abs(r[c*4+row]-mv[c*4+row])>1e-4) return false;
        double[] m3={r[0],r[1],r[2],r[4],r[5],r[6],r[8],r[9],r[10]}; // column-major 3x3
        double[] inv=invert3(m3);
        if (inv==null) return false;
        double dx=mv[12]-r[12], dy=mv[13]-r[13], dz=mv[14]-r[14];
        double tx=inv[0]*dx+inv[3]*dy+inv[6]*dz, ty=inv[1]*dx+inv[4]*dy+inv[7]*dz, tz=inv[2]*dx+inv[5]*dy+inv[8]*dz;
        double tol=1e-3;
        return Math.abs(camX+tx-kx)<=tol&&Math.abs(camY+ty-ky)<=tol&&Math.abs(camZ+tz-kz)<=tol;
    }

    /** Column-major 3x3 inverse, null if singular. */
    static double[] invert3(double[] m) {
        double a=m[0], b=m[3], c=m[6], d=m[1], e=m[4], f=m[7], g=m[2], h=m[5], i=m[8];
        double A=e*i-f*h, B=-(d*i-f*g), C=d*h-e*g;
        double det=a*A+b*B+c*C;
        if (Math.abs(det)<1e-9) return null;
        double D=-(b*i-c*h), E=a*i-c*g, F=-(a*h-b*g), G=b*f-c*e, H=-(a*f-c*d), I=a*e-b*d;
        // Row-major inverse rows: (A D G), (B E H), (C F I) / det; store column-major.
        return new double[]{A/det,B/det,C/det, D/det,E/det,F/det, G/det,H/det,I/det};
    }

    /**
     * Eye position relative to the camera for world -> clip = pv * (p - cam, 1): the point where clip x, y and w are all
     * zero (view bobbing translates it away from the camera). null if the view is degenerate.
     */
    static double[] eyeOffset(double[] pv) {
        double[] inv=invert3(new double[]{pv[0],pv[1],pv[3], pv[4],pv[5],pv[7], pv[8],pv[9],pv[11]});
        if (inv==null) return null;
        double r0=-pv[12], r1=-pv[13], r2=-pv[15];
        return new double[]{inv[0]*r0+inv[3]*r1+inv[6]*r2, inv[1]*r0+inv[4]*r1+inv[7]*r2, inv[2]*r0+inv[5]*r1+inv[8]*r2};
    }

    /** One read-back depth frame: world -> clip is pv * (p - cam, 1). */
    static final class Frame {
        final Pyramid pyramid;
        final double[] pv, model;
        final double camX, camY, camZ, eyeX, eyeY, eyeZ, sx, sy, s3;
        final long serial;
        /** Epoch generation the depth was captured in (Epoch.usable). */
        final long generation;
        /** World AABBs {x0,y0,z0,x1,y1,z1} of sections still fading in when the depth was captured. */
        final List<double[]> fading;
        final boolean fadingOverflow;

        Frame(Pyramid pyramid, double[] pv, double camX, double camY, double camZ, long serial,
              List<double[]> fading, boolean fadingOverflow) {
            this(pyramid,pv,camX,camY,camZ,serial,0,fading,fadingOverflow);
        }

        Frame(Pyramid pyramid, double[] pv, double camX, double camY, double camZ, long serial, long generation,
              List<double[]> fading, boolean fadingOverflow) {
            this.pyramid=pyramid; this.pv=pv.clone(); this.camX=camX; this.camY=camY; this.camZ=camZ; this.serial=serial;
            this.generation=generation;
            this.model=depthModel(pv);
            if (model==null) throw new IllegalArgumentException("not a perspective view");
            double[] eye=eyeOffset(pv);
            if (eye==null) throw new IllegalArgumentException("degenerate view");
            eyeX=camX+eye[0]; eyeY=camY+eye[1]; eyeZ=camZ+eye[2];
            sx=Math.sqrt(pv[0]*pv[0]+pv[4]*pv[4]+pv[8]*pv[8]);
            sy=Math.sqrt(pv[1]*pv[1]+pv[5]*pv[5]+pv[9]*pv[9]);
            s3=Math.sqrt(pv[3]*pv[3]+pv[7]*pv[7]+pv[11]*pv[11]);
            this.fading=List.copyOf(fading);
            this.fadingOverflow=fadingOverflow;
        }
    }

    /**
     * Depth validity generation. Bumped when geometry can vanish without a per-block notification (world replacement,
     * renderer reload, chunk unload): every pending readback and the current pyramid stamped with an older generation
     * is discarded, never tested against. Render thread only.
     */
    static final class Epoch {
        private long generation;
        long stamp() { return generation; }
        void invalidate() { generation++; }
        /** A readback (or a frame's planning) stamped `stamp` may still be used. */
        boolean accepts(long stamp) { return stamp==generation; }
        boolean usable(Frame f) { return f!=null&&accepts(f.generation); }
    }

    /** Whether something recorded at (nanos, frame) still guards: until BOTH the time and the frame count have passed. */
    static boolean retained(long nanos, long frame, long now, long frameNow, long keepNanos, long keepFrames) {
        return now-nanos<keepNanos||frameNow-frame<keepFrames;
    }

    /**
     * Guard-everything window for changes that could not be recorded one by one. request() may come from any thread; the
     * window starts at the next frame start (active), so a stall between the request and that frame consumes none of
     * it, and it ends like a recorded change's: only after both limits (a stall alone cannot expire it).
     */
    static final class Quiet {
        private final long keepNanos, keepFrames;
        private volatile boolean requested;
        private boolean armed;
        private long nanos, frame;
        Quiet(long keepNanos, long keepFrames) { this.keepNanos=keepNanos; this.keepFrames=keepFrames; }
        void request() { requested=true; }
        /** Render thread, once per frame start. */
        boolean active(long now, long frameNow) {
            if (requested) { requested=false; armed=true; nanos=now; frame=frameNow; }
            if (armed&&!retained(nanos,frame,now,frameNow,keepNanos,keepFrames)) armed=false;
            return armed;
        }
    }

    /** Drains pending GL errors (bounded: a lost context reports errors forever). */
    static void drainErrors(IntSupplier errors) {
        for (int i=0; i<16&&errors.getAsInt()!=0; i++) {}
    }

    /** Runs one GL operation with its own error check: earlier errors are not blamed on it. Returns its error, 0 = ok. */
    static int checked(IntSupplier errors, Runnable operation) {
        drainErrors(errors);
        operation.run();
        return errors.getAsInt();
    }

    /**
     * Guard box of an unloaded chunk column (chunk coordinates): its old meshes may stay in the depth for a few frames
     * while the sections are cleared asynchronously, so it is treated like a changed block for the same keep window.
     */
    static double[] chunkColumn(int cx, int cz) {
        double x=cx*16.0, z=cz*16.0;
        return new double[]{x,-COLUMN_Y,z,x+16,COLUMN_Y,z+16};
    }

    /** Old-screen footprint of a world AABB. valid=false: some corner is at or behind the old near plane. */
    static final class Footprint {
        boolean valid;
        double nx0, ny0, nx1, ny1, wMin, wMax;
        boolean onScreen() { return valid&&nx0>=-1&&ny0>=-1&&nx1<=1&&ny1<=1; }
    }

    static void project(Frame f, double x0, double y0, double z0, double x1, double y1, double z1, Footprint out) {
        double[] m=f.pv;
        out.valid=true;
        out.nx0=out.ny0=out.wMin=Double.POSITIVE_INFINITY;
        out.nx1=out.ny1=out.wMax=Double.NEGATIVE_INFINITY;
        for (int i=0; i<8; i++) {
            double x=((i&1)==0?x0:x1)-f.camX, y=((i&2)==0?y0:y1)-f.camY, z=((i&4)==0?z0:z1)-f.camZ;
            double cw=m[3]*x+m[7]*y+m[11]*z+m[15];
            if (!(cw>NEAR_W)) { out.valid=false; return; }
            double nx=(m[0]*x+m[4]*y+m[8]*z+m[12])/cw, ny=(m[1]*x+m[5]*y+m[9]*z+m[13])/cw;
            out.nx0=Math.min(out.nx0,nx); out.nx1=Math.max(out.nx1,nx);
            out.ny0=Math.min(out.ny0,ny); out.ny1=Math.max(out.ny1,ny);
            out.wMin=Math.min(out.wMin,cw); out.wMax=Math.max(out.wMax,cw);
        }
    }

    /** Box behind the farthest occluder (max window depth over its footprint), with margins. */
    static boolean behind(Frame f, double boxWMin, float occluderMax) {
        if (occluderMax>=CLEAR) return false;
        double wo=wOf(f.model,occluderMax);
        if (!Double.isFinite(wo)) return false;
        return boxWMin>wo*(1+DEPTH_REL)+SLACK;
    }

    private static double pointBox(double px, double py, double pz, double x0, double y0, double z0,
                                   double x1, double y1, double z1) {
        double dx=Math.max(0,Math.max(x0-px,px-x1)), dy=Math.max(0,Math.max(y0-py,py-y1)), dz=Math.max(0,Math.max(z0-pz,pz-z1));
        return Math.sqrt(dx*dx+dy*dy+dz*dz);
    }

    /**
     * Tests one region AABB (blocks) against a depth frame for the current eye at (eyeX,eyeY,eyeZ) (world, see
     * eyeOffset) on frame `frame`. changed: world AABBs of blocks changed recently (their new geometry may not be in the
     * depth yet); changeOverflow: too many changes were recorded, nothing is culled. Returns VISIBLE, CULLED or GUARDED.
     */
    static int test(Frame f, long frame, double eyeX, double eyeY, double eyeZ, List<double[]> changed,
                    boolean changeOverflow, int bx0, int by0, int bz0, int bx1, int by1, int bz1) {
        Footprint fp=new Footprint();
        float[] q=new float[2];
        // Raw pyramid test: the box as it is, in the old view.
        project(f,bx0,by0,bz0,bx1,by1,bz1,fp);
        if (!fp.onScreen()) return VISIBLE;
        f.pyramid.queryNdc(fp.nx0,fp.ny0,fp.nx1,fp.ny1,q);
        if (!behind(f,fp.wMin,q[0])) return VISIBLE;
        // Guards (the raw test would cull from here on).
        if (frame-f.serial>MAX_AGE||frame<f.serial) return GUARDED;
        if (changeOverflow||f.fadingOverflow) return GUARDED;
        double ddx=eyeX-f.eyeX, ddy=eyeY-f.eyeY, ddz=eyeZ-f.eyeZ;
        double d=Math.sqrt(ddx*ddx+ddy*ddy+ddz*ddz);
        if (!(d<=EYE_EPS)) return GUARDED; // translated eye: disocclusion cannot be bounded (two-wall case)
        double e=d+SLACK;
        double x0=bx0-e, y0=by0-e, z0=bz0-e, x1=bx1+e, y1=by1+e, z1=bz1+e;
        if (pointBox(eyeX,eyeY,eyeZ,x0,y0,z0,x1,y1,z1)<NEAR_GUARD||pointBox(f.eyeX,f.eyeY,f.eyeZ,x0,y0,z0,x1,y1,z1)<NEAR_GUARD)
            return GUARDED;
        project(f,x0,y0,z0,x1,y1,z1,fp);
        if (!fp.onScreen()) return GUARDED;
        // Parallax: a camera move of d shifts an old-NDC point at clip w by at most (s+s3)*d/(w-s3*d) per axis; the
        // region and every occluder in front of it (nearest at depth >= wMin of the rect, minus THICK) together by
        // twice that. Widen until the widened rect's nearest occluder no longer asks for more.
        double mx=0, my=0;
        // The widened rect keeps DILATE_PX pixels inside the old screen: a gap it reaches has a sampled pixel within it.
        double ex=2.0*DILATE_PX/f.pyramid.screenW, ey=2.0*DILATE_PX/f.pyramid.screenH;
        boolean stable=false;
        for (int it=0; it<6&&!stable; it++) {
            double rx0=fp.nx0-mx, ry0=fp.ny0-my, rx1=fp.nx1+mx, ry1=fp.ny1+my;
            if (rx0<-1+ex||ry0<-1+ey||rx1>1-ex||ry1>1-ey) return GUARDED;
            f.pyramid.queryNdc(rx0,ry0,rx1,ry1,q);
            if (d==0) { stable=true; break; }
            double wo=q[1]>=CLEAR?Double.POSITIVE_INFINITY:wOf(f.model,q[1]);
            double den=Math.min(wo,fp.wMin)-f.s3*d-THICK;
            if (!(den>=MIN_DEN)) return GUARDED;
            double nmx=2*(f.sx+f.s3)*d/den, nmy=2*(f.sy+f.s3)*d/den;
            if (nmx<=mx&&nmy<=my) stable=true;
            else { mx=Math.max(mx,nmx); my=Math.max(my,nmy); }
        }
        if (!stable) return GUARDED;
        if (!behind(f,fp.wMin,q[0])) return GUARDED;
        double rx0=fp.nx0-mx, ry0=fp.ny0-my, rx1=fp.nx1+mx, ry1=fp.ny1+my;
        // Changed blocks / fading sections in front of the box inside its widened footprint: the depth is not theirs.
        if (overlapsInFront(f,changed,rx0,ry0,rx1,ry1,fp.wMax)||overlapsInFront(f,f.fading,rx0,ry0,rx1,ry1,fp.wMax))
            return GUARDED;
        return CULLED;
    }

    private static boolean overlapsInFront(Frame f, List<double[]> boxes, double rx0, double ry0, double rx1, double ry1,
                                           double wMax) {
        if (boxes.isEmpty()) return false;
        Footprint c=new Footprint();
        for (double[] b : boxes) {
            project(f,b[0]-SLACK,b[1]-SLACK,b[2]-SLACK,b[3]+SLACK,b[4]+SLACK,b[5]+SLACK,c);
            if (!c.valid) return true; // at the old near plane: could cover anything
            if (c.wMin>=wMax) continue;
            if (c.nx1<rx0||c.nx0>rx1||c.ny1<ry0||c.ny0>ry1) continue;
            return true;
        }
        return false;
    }

    /**
     * Whether a saved indexed buffer binding must be restored with glBindBufferRange (offset, size) rather than
     * glBindBufferBase: GL reports size 0 for a whole-buffer (Base) binding or no buffer, the bound size otherwise.
     */
    static boolean rangedRestore(int buffer, long size) { return buffer!=0&&size>0; }

    /** Region camera term K (vesperterrain: uniform position = region origin - K), from a region's AABB and uniform. */
    static long[] cameraTerm(int minX, int minY, int minZ, int ux, int uy, int uz) {
        long ox=(long)Math.floorDiv(minX,VesperTerrainPlan.RX*16)*VesperTerrainPlan.RX*16;
        long oy=(long)Math.floorDiv(minY,VesperTerrainPlan.RY*16)*VesperTerrainPlan.RY*16;
        long oz=(long)Math.floorDiv(minZ,VesperTerrainPlan.RZ*16)*VesperTerrainPlan.RZ*16;
        return new long[]{ox-ux,oy-uy,oz-uz};
    }

    /** CPU model of the compute shader: per-tile max and min of a row-major W x H depth image (row 0 = bottom). */
    static float[][] reduce(float[] depth, int width, int height, int tile) {
        int gw=grid(width,tile), gh=grid(height,tile);
        float[] mx=new float[gw*gh], mn=new float[gw*gh];
        Arrays.fill(mx,0f);
        Arrays.fill(mn,1f);
        for (int y=0; y<height; y++) for (int x=0; x<width; x++) {
            int t=(y/tile)*gw+x/tile;
            float v=depth[y*width+x];
            mx[t]=Math.max(mx[t],v);
            mn[t]=Math.min(mn[t],v);
        }
        return new float[][]{mx,mn};
    }
}
