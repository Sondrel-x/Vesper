package vesper.cosmetics;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Reusable keyframe animation sets (assets/vesper/cosmetics/anim/*.json). Each set holds one looping
 * clip per movement state; clips are sampled with Catmull-Rom interpolation and blended by the
 * smoothed state weights from {@link Motion}. "follow" bones add lagged secondary motion from speed
 * and turning, which reads like physics at a fraction of the cost.
 */
public final class Animation {
    private record Track(String bone,float[] times,float[] values,boolean loop){}  // values: rx ry rz per key, degrees
    private record Clip(float length,Track[] tracks){}
    private record Follow(String bone,int lag,float pitchForward,float pitchVertical,float yawTurn,float rollTurn,float limit){}

    private final Clip[] clips=new Clip[Motion.STATES];
    private final Map<String,String> mirror=new HashMap<>();
    private final List<Follow> follow=new ArrayList<>();
    private final List<Map<String,float[]>> poses=new ArrayList<>();

    private static final Map<String,Animation> cache=new HashMap<>();
    public static synchronized Animation get(String name){
        if(name==null||name.isEmpty())return null;
        return cache.computeIfAbsent(name,key->{
            try(var in=Animation.class.getResourceAsStream("/assets/vesper/cosmetics/anim/"+key+".json")){
                if(in==null)return null;
                return new Animation(new InputStreamReader(in,StandardCharsets.UTF_8));
            }catch(IOException|RuntimeException e){return null;}
        });
    }

    public Animation(Reader reader){
        var root=JsonParser.parseReader(reader).getAsJsonObject();
        var cl=root.getAsJsonObject("clips");
        for(int s=0;s<Motion.STATES;s++){
            var c=cl.has(Motion.NAMES[s])?cl.getAsJsonObject(Motion.NAMES[s]):null;
            if(c==null)continue;
            var tracks=new ArrayList<Track>();
            for(var e:c.getAsJsonObject("bones").entrySet()){
                var keys=e.getValue().getAsJsonArray();
                float[] t=new float[keys.size()],v=new float[keys.size()*3];
                for(int i=0;i<keys.size();i++){
                    var k=keys.get(i).getAsJsonArray();
                    t[i]=k.get(0).getAsFloat();
                    for(int j=0;j<3;j++)v[i*3+j]=k.get(j+1).getAsFloat();
                }
                // Duplicate endpoints share a tangent across the loop seam, so the motion doesn't stop there.
                int last=t.length-1;
                boolean loop=last>=3&&t[0]==0&&t[last]==c.get("length").getAsFloat()
                    &&Arrays.equals(v,0,3,v,last*3,last*3+3);
                tracks.add(new Track(e.getKey(),t,v,loop));
            }
            clips[s]=new Clip(c.get("length").getAsFloat(),tracks.toArray(Track[]::new));
        }
        // States without a clip fall back to related ones.
        int[][] fallback={{},{0},{1,0},{0},{0},{4,0},{5,4,0},{4,0}};
        for(int s=0;s<Motion.STATES;s++)if(clips[s]==null)for(int f:fallback[s])if(clips[f]!=null){clips[s]=clips[f];break;}
        if(root.has("mirror"))for(var e:root.getAsJsonArray("mirror")){var a=e.getAsJsonArray();mirror.put(a.get(0).getAsString(),a.get(1).getAsString());}
        if(root.has("follow"))for(var e:root.getAsJsonObject("follow").entrySet()){
            var o=e.getValue().getAsJsonObject();
            follow.add(new Follow(e.getKey(),o.has("lag")?Math.clamp(o.get("lag").getAsInt(),0,2):1,
                f(o,"pitchForward"),f(o,"pitchVertical"),f(o,"yawTurn"),f(o,"rollTurn"),o.has("limit")?f(o,"limit"):45));
        }
        if(root.has("poses"))for(var e:root.getAsJsonArray("poses")){
            var map=new HashMap<String,float[]>();
            for(var b:e.getAsJsonObject().entrySet()){var a=b.getValue().getAsJsonArray();map.put(b.getKey(),new float[]{a.get(0).getAsFloat(),a.get(1).getAsFloat(),a.get(2).getAsFloat()});}
            poses.add(map);
        }
    }
    private static float f(JsonObject o,String k){return o.has(k)?o.get(k).getAsFloat():0;}

    /**
     * Write extra rotation (radians, xyz per bone) for this frame into out (length bones*3).
     * amplitude scales the whole motion (animation style); pose picks a rest-pose offset set.
     */
    public void sample(VcmModel model,Motion m,float time,float amplitude,int pose,float[] out){
        Arrays.fill(out,0);
        for(int s=0;s<Motion.STATES;s++){
            float w=m.weight[s];
            if(w<.002f||clips[s]==null)continue;
            var clip=clips[s];
            float t=clip.length<=0?0:((time%clip.length)+clip.length)%clip.length;
            for(var track:clip.tracks){
                add(model,track.bone,track,t,clip.length,w*amplitude,out,false);
                String twin=mirror.get(track.bone);
                if(twin!=null)add(model,twin,track,t,clip.length,w*amplitude,out,true);
            }
        }
        if(pose>0&&pose<=poses.size())for(var e:poses.get(pose-1).entrySet()){
            apply(model,e.getKey(),e.getValue()[0],e.getValue()[1],e.getValue()[2],1,out,false);
            String twin=mirror.get(e.getKey());
            if(twin!=null)apply(model,twin,e.getValue()[0],e.getValue()[1],e.getValue()[2],1,out,true);
        }
        for(int j=0;j<follow.size();j++){
            var f=follow.get(j);
            float pitch=m.forward[f.lag]*f.pitchForward+m.vertical[f.lag]*f.pitchVertical;
            float yaw=m.turn[f.lag]*f.yawTurn, roll=m.turn[f.lag]*f.rollTurn;
            pitch=Math.clamp(pitch,-f.limit,f.limit);yaw=Math.clamp(yaw,-f.limit,f.limit);roll=Math.clamp(roll,-f.limit,f.limit);
            apply(model,f.bone,pitch,yaw,roll,1,out,false);
            String twin=mirror.get(f.bone);
            if(twin!=null)apply(model,twin,pitch,yaw,roll,1,out,true);
        }
    }

    private void add(VcmModel model,String bone,Track track,float t,float length,float w,float[] out,boolean mirrored){
        int i=model.bone(bone);
        if(i<0)return;
        int n=track.times.length;
        if(n==0)return;
        float rx,ry,rz;
        if(n==1){rx=track.values[0];ry=track.values[1];rz=track.values[2];}
        else{
            int k=0;while(k<n-1&&track.times[k+1]<=t)k++;
            int k2=Math.min(n-1,k+1);
            float span=track.times[k2]-track.times[k];
            float u=span<=0?0:(t-track.times[k])/span;
            int k0=k>0?k-1:track.loop?n-2:0;
            int k3=k2+1<n?k2+1:track.loop?1:n-1;
            rx=cr(track.values[k0*3],track.values[k*3],track.values[k2*3],track.values[k3*3],u);
            ry=cr(track.values[k0*3+1],track.values[k*3+1],track.values[k2*3+1],track.values[k3*3+1],u);
            rz=cr(track.values[k0*3+2],track.values[k*3+2],track.values[k2*3+2],track.values[k3*3+2],u);
        }
        rotate(i,rx,ry,rz,w,out,mirrored);
    }
    private static void apply(VcmModel model,String bone,float rx,float ry,float rz,float w,float[] out,boolean mirrored){
        int i=model.bone(bone);
        if(i>=0)rotate(i,rx,ry,rz,w,out,mirrored);
    }
    private static void rotate(int i,float rx,float ry,float rz,float w,float[] out,boolean mirrored){
        final float d=(float)(Math.PI/180);
        out[i*3]+=rx*d*w;
        out[i*3+1]+=(mirrored?-ry:ry)*d*w;
        out[i*3+2]+=(mirrored?-rz:rz)*d*w;
    }
    private static float cr(float p0,float p1,float p2,float p3,float t){
        float t2=t*t,t3=t2*t;
        return .5f*((2*p1)+(-p0+p2)*t+(2*p0-5*p1+4*p2-p3)*t2+(-p0+3*p1-3*p2+p3)*t3);
    }
}
