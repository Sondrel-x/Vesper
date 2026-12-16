package vesper.cosmetics;

/**
 * Per-player movement signals for cosmetic animation, smoothed in real time so poses blend instead of
 * snapping and look the same at 30 and 300 FPS. Computed locally from interpolated positions: nothing
 * about animation is sent over the network.
 */
public final class Motion {
    public static final int IDLE=0, WALK=1, SPRINT=2, SNEAK=3, AIR=4, FLY=5, GLIDE=6, SWIM=7, STATES=8;
    public static final String[] NAMES={"idle","walk","sprint","sneak","air","fly","glide","swim"};

    /** Smoothed blend weight per state, summing to ~1. */
    public final float[] weight=new float[STATES];
    /** Forward speed (blocks/s), vertical speed (blocks/s, up positive) and turn rate (degrees/s), each at three lags. */
    public final float[] forward=new float[3], vertical=new float[3], turn=new float[3];
    public float clock;           // seconds of animation time, advanced in real time
    public final float phase;     // per-player offset so a crowd doesn't move in unison
    public int forced=-1;         // wardrobe animation preview
    private double lastX,lastY,lastZ;private float lastYaw;private long lastNanos;private boolean primed;
    private float airTime;
    private final float[] target=new float[STATES];
    public long seen;             // frame counter of the last update, for eviction
    private static final float[] LAG={14f,6f,2.6f};

    public Motion(int id){
        weight[IDLE]=1;
        phase=(Math.floorMod(id*7919,1000))/1000f*10f;
    }

    public void update(double x,double y,double z,float bodyYaw,boolean ground,boolean sneaking,boolean swimming,
                       boolean gliding,boolean flying,long now,float speedScale){
        if(!primed){lastX=x;lastY=y;lastZ=z;lastYaw=bodyYaw;lastNanos=now;primed=true;return;}
        float dt=Math.min(.25f,(now-lastNanos)/1e9f);
        if(dt<=0)return;
        lastNanos=now;
        double dx=x-lastX,dy=y-lastY,dz=z-lastZ;
        lastX=x;lastY=y;lastZ=z;
        float yaw=bodyYaw-lastYaw;lastYaw=bodyYaw;
        yaw=((yaw+540f)%360f)-180f;
        if(dx*dx+dz*dz>64||Math.abs(dy)>8){dx=dy=dz=0;}       // teleport or respawn
        float horizontal=(float)Math.sqrt(dx*dx+dz*dz)/dt;
        float rad=(float)Math.toRadians(bodyYaw);
        float fwd=(float)(-dx*Math.sin(rad)+dz*Math.cos(rad))/dt;
        float up=(float)dy/dt;
        float spin=yaw/dt;
        clock+=dt*speedScale;
        airTime=ground?0:airTime+dt;
        java.util.Arrays.fill(target,0);
        int state;
        if(forced>=0)state=forced;
        else if(gliding)state=GLIDE;
        else if(swimming)state=SWIM;
        else if(flying)state=FLY;
        else if(!ground&&airTime>.12f)state=AIR;
        else if(sneaking)state=SNEAK;
        else if(horizontal>5.0f)state=SPRINT;
        else if(horizontal>.6f)state=WALK;
        else state=IDLE;
        target[state]=1;
        if(forced>=0){fwd=state==SPRINT?5.6f:state==WALK?4.3f:state==FLY?9f:state==GLIDE?20f:0;up=state==AIR?-6f:0;spin=0;}
        float k=1-(float)Math.exp(-dt*7f);
        for(int i=0;i<STATES;i++)weight[i]+=(target[i]-weight[i])*k;
        fwd=Math.clamp(fwd,-12f,30f);up=Math.clamp(up,-30f,20f);spin=Math.clamp(spin,-720f,720f);
        for(int i=0;i<3;i++){
            float a=1-(float)Math.exp(-dt*LAG[i]);
            forward[i]+=(fwd-forward[i])*a;vertical[i]+=(up-vertical[i])*a;turn[i]+=(spin-turn[i])*a;
        }
    }
}
