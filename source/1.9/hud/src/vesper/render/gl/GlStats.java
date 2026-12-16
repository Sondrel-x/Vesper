package vesper.render.gl;

/**
 * Vesper Render diagnostics: counts OpenGL state changes and draws per frame that go through the game's
 * GlStateManager, including how many framebuffer, program and vertex-array binds repeat the binding that is
 * already current (redundant). Measurement only; it changes nothing. Logs averages every 5 seconds.
 * Switch: -Dvesper.render.glstats=on (independent of vesper.render). Calls made by mods directly through
 * LWJGL bypass GlStateManager and are not counted, so "redundant" is a lower bound of what a cache could skip
 * only if every caller used GlStateManager; that is why this is measured before any cache is attempted.
 */
public final class GlStats{
    private GlStats(){}
    public static final boolean ON="on".equals(System.getProperty("vesper.render.glstats"));
    static final int BIND=0,BIND_SAME=1,FENCE=2,DELETE_SYNC=3,CLEAR=4,PROGRAM=5,PROGRAM_SAME=6,VAO=7,VAO_SAME=8,DRAW=9,N=10;
    private static final String[] NAMES={"fbBind","fbBindRedundant","fence","deleteSync","clear","useProgram","useProgramRedundant","bindVao","bindVaoRedundant","draw"};
    private static final long[] count=new long[N];
    private static int drawFb=-1,readFb=-1,program=-1,vao=-1;private static long frames,since;

    public static void bindFramebuffer(int target,int fb){
        count[BIND]++;
        boolean draw=target==0x8D40||target==0x8CA9,read=target==0x8D40||target==0x8CA8;
        if((!draw||drawFb==fb)&&(!read||readFb==fb))count[BIND_SAME]++;
        if(draw)drawFb=fb;if(read)readFb=fb;
    }
    public static void useProgram(int p){count[PROGRAM]++;if(p==program)count[PROGRAM_SAME]++;program=p;}
    public static void bindVao(int v){count[VAO]++;if(v==vao)count[VAO_SAME]++;vao=v;}
    public static void add(int what){count[what]++;}
    /** End of a frame (MinecraftClient.render). */
    public static void frame(){
        frames++;long now=System.nanoTime();
        if(since==0){since=now;java.util.Arrays.fill(count,0);frames=0;return;}
        if(now-since<5_000_000_000L)return;
        var b=new StringBuilder("Vesper Render GL per frame over "+frames+" frames:");
        for(int i=0;i<N;i++)b.append(' ').append(NAMES[i]).append('=').append(String.format(java.util.Locale.ROOT,"%.1f",count[i]/(double)Math.max(1,frames)));
        System.out.println(b);
        java.util.Arrays.fill(count,0);frames=0;since=now;
    }
}
