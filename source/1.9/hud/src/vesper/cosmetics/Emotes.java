package vesper.cosmetics;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.*;

/**
 * Emotes: short keyframed poses of the vanilla player model (assets/vesper/cosmetics/emotes.json).
 * Played from the emote wheel (hold its key, B by default). The emote id is shared through the wardrobe service, so other
 * Vesper players see it; it stops as soon as the player moves. Purely visual: the hitbox, the camera
 * and anything the server sees are unchanged.
 */
public final class Emotes {
    public record Emote(String id,String name,float length,boolean loop,Map<String,float[][]> parts){}
    private static final String[] PARTS={"head","body","rightArm","leftArm","rightLeg","leftLeg"};
    public static final List<Emote> all=load();
    private static final Map<String,Emote> byId=new HashMap<>();
    static{for(var e:all)byId.put(e.id(),e);}
    private static final long LOOP_LIMIT=30_000_000_000L;   // loops stop on their own after 30 s

    private static final class Active{Emote emote;long start;double x,z;boolean moved;long seen,posed;Object posedState;
        final float[] wrote=new float[6];}   // head and body rotation written this frame
    private static boolean logged;
    private static final Map<Integer,Active> active=new HashMap<>();
    private static volatile String local="";
    private static volatile long localStart;
    private static Map<UUID,String> peers=Map.of();
    private static final Map<UUID,Long> peerStart=new HashMap<>();

    private Emotes(){}

    private static List<Emote> load(){
        var out=new ArrayList<Emote>();
        try(var in=Emotes.class.getResourceAsStream("/assets/vesper/cosmetics/emotes.json")){
            if(in==null)return List.of();
            var root=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
            for(var el:root.getAsJsonArray("emotes")){
                var o=el.getAsJsonObject();
                var parts=new HashMap<String,float[][]>();
                for(var p:o.getAsJsonObject("parts").entrySet()){
                    if(!Arrays.asList(PARTS).contains(p.getKey()))continue;
                    var keys=p.getValue().getAsJsonArray();
                    float[][] k=new float[keys.size()][4];
                    for(int i=0;i<keys.size();i++){var a=keys.get(i).getAsJsonArray();for(int j=0;j<4;j++)k[i][j]=a.get(j).getAsFloat();}
                    parts.put(p.getKey(),k);
                }
                out.add(new Emote(o.get("id").getAsString(),o.get("name").getAsString(),o.get("length").getAsFloat(),
                    o.has("loop")&&o.get("loop").getAsBoolean(),Map.copyOf(parts)));
            }
        }catch(Exception e){System.err.println("[Vesper] emotes failed to load: "+e);}
        return List.copyOf(out);
    }

    // ------------------------------------------------------------ local player and sync

    public static void play(String id){
        if(!byId.containsKey(id)){System.out.println("[Vesper] unknown emote "+id+" ("+all.size()+" loaded)");return;}
        local=id.equals(local)?"":id;   // pressing the playing emote again stops it
        localStart=System.nanoTime();
        Wardrobe.retry();
    }
    public static void stop(){if(!local.isEmpty()){local="";Wardrobe.retry();}}
    public static String playing(){return local;}
    /** The id sent to the wardrobe service ('' when none). */
    static String wire(){
        if(local.isEmpty())return "";
        var e=byId.get(local);
        long age=System.nanoTime()-localStart;
        if(e==null||age>(e.loop()?LOOP_LIMIT:(long)(e.length()*1e9))){local="";return "";}
        return local;
    }
    /** New emote ids from the last sync. A changed id restarts that player's emote. */
    static void peers(Map<UUID,String> next){
        long now=System.nanoTime();
        for(var e:next.entrySet())if(!e.getValue().equals(peers.get(e.getKey())))peerStart.put(e.getKey(),now);
        peerStart.keySet().retainAll(next.keySet());
        peers=Map.copyOf(next);
    }

    // ------------------------------------------------------------ rendering

    /** PlayerEntityRenderer.updateRenderState: pick the emote for this player, if any. */
    public static void extract(class_11890 entity,class_10055 state){
        UUID uuid=entity.method_5667();
        boolean mine=Wardrobe.local(uuid);
        String id=mine?wire():peers.getOrDefault(uuid,"");
        long start=mine?localStart:peerStart.getOrDefault(uuid,0L);
        var e=id.isEmpty()?null:byId.get(id);
        if(e==null){active.remove(state.field_53528);return;}
        var a=active.get(state.field_53528);
        double x=state.field_53325,z=state.field_53327;
        if(a==null||a.emote!=e||a.start!=start){
            a=new Active();a.emote=e;a.start=start;a.x=x;a.z=z;active.put(state.field_53528,a);
            System.out.println("[Vesper] emote started: "+e.id()+(mine?" (you)":""));
        }
        if(Math.abs(x-a.x)>0.08||Math.abs(z-a.z)>0.08){
            if(!a.moved)System.out.println("[Vesper] emote stopped: player moved");
            a.moved=true;
            if(mine)stop();
        }
        a.seen=System.nanoTime();
    }

    /** BipedEntityModel.setAngles tail: overlay the emote on the vanilla pose. */
    private static boolean hooked;
    public static void pose(class_572<?> model,class_10034 biped){
        if(!hooked){hooked=true;System.out.println("[Vesper] emote hook active on "+model.getClass().getName());}
        if(active.isEmpty()||!(biped instanceof class_10055 state))return;
        var a=active.get(state.field_53528);
        if(a==null||a.moved)return;
        long now=System.nanoTime();
        // The biped and the player model hooks can both run in one frame. Arms and legs are set absolutely,
        // so a second pass is harmless; head and body are additive, so skip them if still as we left them.
        boolean again=a.posedState==state&&now-a.posed<2_000_000L;
        a.posedState=state;a.posed=now;
        if(!logged){logged=true;System.out.println("[Vesper] emote pose applied: "+a.emote.id());}
        if(now-a.seen>500_000_000L){active.remove(state.field_53528);return;}
        float t=(now-a.start)/1e9f;
        var e=a.emote;
        if(!e.loop()&&t>e.length())return;
        if(e.loop()&&t*1e9>LOOP_LIMIT)return;
        float w=Math.min(1,t/.2f);
        if(!e.loop())w=Math.min(w,Math.max(0,(e.length()-t)/.25f));
        float time=e.loop()?t%e.length():t;
        for(var p:e.parts().entrySet()){
            class_630 part=switch(p.getKey()){
                case "head"->model.field_3398; case "body"->model.field_3391;
                case "rightArm"->model.field_3401; case "leftArm"->model.field_27433;
                case "rightLeg"->model.field_3392; default->model.field_3397;
            };
            float[] v=sample(p.getValue(),time);
            final float d=(float)(Math.PI/180);
            boolean additive=p.getKey().equals("head")||p.getKey().equals("body");
            if(additive){
                int o=p.getKey().equals("head")?0:3;
                if(again&&part.field_3654==a.wrote[o]&&part.field_3675==a.wrote[o+1]&&part.field_3674==a.wrote[o+2])continue;
                part.field_3654+=v[0]*d*w;part.field_3675+=v[1]*d*w;part.field_3674+=v[2]*d*w;
                a.wrote[o]=part.field_3654;a.wrote[o+1]=part.field_3675;a.wrote[o+2]=part.field_3674;
            }
            else{
                part.field_3654+=(v[0]*d-part.field_3654)*w;
                part.field_3675+=(v[1]*d-part.field_3675)*w;
                part.field_3674+=(v[2]*d-part.field_3674)*w;
            }
        }
    }

    static float[] sample(float[][] k,float t){
        int n=k.length;
        if(n==1)return new float[]{k[0][1],k[0][2],k[0][3]};
        int i=0;while(i<n-1&&k[i+1][0]<=t)i++;
        int i2=Math.min(n-1,i+1);
        float span=k[i2][0]-k[i][0];
        float u=span<=0?0:Math.clamp((t-k[i][0])/span,0,1);
        int i0=Math.max(0,i-1),i3=Math.min(n-1,i2+1);
        float[] out=new float[3];
        for(int j=0;j<3;j++){
            float p0=k[i0][j+1],p1=k[i][j+1],p2=k[i2][j+1],p3=k[i3][j+1],u2=u*u,u3=u2*u;
            out[j]=.5f*((2*p1)+(-p0+p2)*u+(2*p0-5*p1+4*p2-p3)*u2+(-p0+3*p1-3*p2+p3)*u3);
        }
        return out;
    }
}
