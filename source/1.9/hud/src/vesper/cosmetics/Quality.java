package vesper.cosmetics;

/**
 * Cosmetic quality presets, user overrides and the Automatic controller. Distances are in blocks.
 * Automatic watches the time cosmetics actually spend submitting geometry each frame and scales
 * detail distances to keep that cost inside a small budget, so crowded servers stay smooth while a
 * quiet world keeps full quality.
 */
public final class Quality {
    public enum Preset{AUTO("Automatic"),PERFORMANCE("Maximum Performance"),BALANCED("Balanced"),QUALITY("Maximum Quality");
        public final String label;Preset(String l){label=l;}}

    public Preset preset=Preset.AUTO;
    public boolean enabled=true, own=true, others=true, emissive=true, auto=true;
    public int distance=64;        // user cap on cosmetic draw distance
    public int animation=2;        // 0 reduced, 1 standard, 2 smooth
    public int particles=2;        // 0 off, 1 reduced, 2 full
    /** Distant terrain (Voxy) is running: Automatic gives cosmetics a smaller share of the frame. */
    public boolean terrain;

    /** Automatic scale factor applied to the preset's distances, 0.35..1.4. */
    float autoScale=1f;
    private long lastAdjust;
    private double costEma;        // ns per frame spent in cosmetics

    /** full and simple: where the detail levels change. faces: most cosmetic faces per frame before later players drop a level. */
    record Bands(float full,float simple,float cull,int farHz,int midHz,int faces){}

    Bands bands(){
        Preset p=preset==Preset.AUTO?Preset.BALANCED:preset;
        float full,simple,cull;int farHz,midHz,faces;
        switch(p){
            case PERFORMANCE -> {full=4;simple=14;cull=40;midHz=20;farHz=10;faces=10_000;}
            case QUALITY -> {full=16;simple=40;cull=96;midHz=60;farHz=30;faces=48_000;}
            default -> {full=8;simple=24;cull=64;midHz=30;farHz=15;faces=24_000;}
        }
        float s=preset==Preset.AUTO?autoScale:1f;
        cull=Math.min(cull*s,distance);
        if(animation==0){midHz=Math.min(midHz,20);farHz=Math.min(farHz,10);}
        if(animation==2&&p!=Preset.PERFORMANCE)midHz=Math.max(midHz,60);
        return new Bands(Math.min(full*s,cull),Math.min(simple*s,cull),cull,farHz,midHz,(int)(faces*Math.min(1,s)));
    }

    /** Called once per rendered frame with the cosmetic cost of that frame and the frame time. */
    void frame(long cosmeticNanos,long frameNanos,int players,long now){
        costEma=costEma*.9+cosmeticNanos*.1;
        if(preset!=Preset.AUTO||now-lastAdjust<500_000_000L)return;
        lastAdjust=now;
        // Budget: 2.5% of the frame (2% with distant terrain), at least 0.15 ms, never more than 0.6 ms.
        double budget=Math.clamp(frameNanos*(terrain?.02:.025),150_000,terrain?450_000:600_000);
        if(costEma>budget)autoScale=Math.max(.35f,autoScale*.88f);
        else if(costEma<budget*.55)autoScale=Math.min(players>24?1f:1.4f,autoScale*1.04f);
    }

    double costMicros(){return costEma/1000;}

    float particleBudget(){return particles==0?0:particles==1?.4f:(preset==Preset.PERFORMANCE?.5f:1f);}
}
