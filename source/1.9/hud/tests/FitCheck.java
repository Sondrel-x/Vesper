package vesper.cosmetics;

import java.io.*;
import java.util.*;

/**
 * Cosmetic catalog checks, run in CI against the built HUD jar (needs Gson on the classpath):
 * every piece loads, stays inside the geometry budget, has an animation set that samples cleanly,
 * and outfit strings round-trip while hostile input is rejected or clamped.
 */
public class FitCheck {
    static int checks;
    static void check(boolean ok,String what){checks++;if(!ok)throw new AssertionError(what);}

    public static void main(String[] args)throws Exception{
        var cat=Catalog.get();
        check(cat.items.size()>=30,"catalog has at least 30 pieces");
        var slots=new HashSet<String>();for(var s:cat.slots)slots.add(s.id());
        var cols=new HashSet<String>();for(var c:cat.collections)cols.add(c.id());
        int outfitQuads=0;
        var heaviest=new HashMap<String,Integer>();
        for(var item:cat.items){
            check(slots.contains(item.slot()),item.id()+": slot "+item.slot());
            check(item.collection().isEmpty()||cols.contains(item.collection()),item.id()+": collection");
            check(item.id().matches("[a-z0-9_]{1,32}"),item.id()+": id format");
            check(item.minScale()<=100&&item.maxScale()>=100&&item.minScale()>=70&&item.maxScale()<=125,item.id()+": scale range");
            check(item.offset()>=0&&item.offset()<=3,item.id()+": offset range");
            if(item.kind().equals("mesh")||item.kind().equals("cape")){
                String key=item.kind().equals("cape")?"cape":item.id();
                VcmModel m;
                try(var in=FitCheck.class.getResourceAsStream("/assets/vesper/cosmetics/models/"+key+".vcm")){
                    check(in!=null,item.id()+": model file");
                    m=new VcmModel(key,in);
                }
                check(m.quads>0&&m.quads<=160,item.id()+": quad budget "+m.quads);
                heaviest.merge(item.slot(),m.quads,Math::max);
                // Every pose sample must stay finite.
                var anim=Animation.get(item.anim());
                if(!item.anim().isEmpty())check(anim!=null,item.id()+": animation set "+item.anim());
                if(anim!=null){
                    var motion=new Motion(7);
                    float[] out=new float[m.boneNames.length*3];
                    long t=0;
                    for(int state=0;state<Motion.STATES;state++){
                        motion.forced=state;
                        for(int f=0;f<40;f++){
                            t+=16_000_000L;
                            motion.update(f*.1,0,0,0,true,false,false,false,false,t,1);
                            for(int pose=0;pose<=Math.max(0,item.poses().size()-1);pose++){
                                anim.sample(m,motion,motion.clock,1.35f,pose,out);
                                for(float v:out)check(Float.isFinite(v)&&Math.abs(v)<Math.PI*2,item.id()+": animation value");
                            }
                        }
                    }
                }
                for(int c=0;c<4;c++)if(item.channels()[c])check(m.texels(item.colors(),false).length==m.texW*m.texH,item.id()+": texels");
            }
        }
        for(int q:heaviest.values())outfitQuads+=q;
        check(outfitQuads<=900,"worst-case full outfit stays under 900 quads: "+outfitQuads);

        // Outfit text: round trip, clamping and rejection.
        var wings=first(cat,"wings");var head=first(cat,"head");
        var look=Look.EMPTY.with(Look.Piece.of(wings));
        if(head!=null)look=look.with(Look.Piece.of(head));
        var custom=look.in("wings").with(0,new int[]{0x123456,-1,-1,-1},wings.maxScale(),0,1,2,false);
        look=look.replace(custom);
        var again=Look.parse(look.toString(),null);
        check(again.equals(look),"round trip: "+look+" vs "+again);
        check(Look.parse(wings.id()+"~s999",null).in("wings").scale()==wings.maxScale(),"scale clamps");
        check(Look.parse(wings.id()+"~y9",null).in("wings").offset()==wings.offset(),"offset clamps");
        check(Look.parse(wings.id()+"~v99",null).in("wings").variant()==-1,"bad variant ignored");
        check(Look.parse(wings.id()+"~cZZZZZZ",null).in("wings").custom()[0]==-1,"bad colour ignored");
        check(Look.parse("not_a_piece,"+wings.id(),null).pieces.size()==1,"unknown ids dropped");
        check(Look.parse(wings.id()+","+wings.id(),null).pieces.size()==1,"one piece per slot");
        check(Look.parse("x".repeat(5000),null).isEmpty(),"oversized text rejected");
        check(Look.parse("sondrel_void",null).isEmpty(),"owner capes need the owner");
        check(Look.parse("sondrel_void","b0185053dbe74535983e6ce4be3919b2").pieces.size()==1,"owner keeps their cape");
        check(!Look.legacy("luna,aurora,frost",null).isEmpty(),"2.1 outfits map to the new catalog");
        var big=new StringJoiner(",");for(var it:cat.items)big.add(it.id());
        check(Look.parse(big.toString().length()>Look.MAX_TEXT?big.toString().substring(0,Look.MAX_TEXT):big.toString(),null).pieces.size()<=Look.MAX_PIECES,"piece cap");
        // Wire ids must stay valid for the 2.1 wardrobe service: one per old group.
        var groups=new HashMap<String,String>();
        for(var it:cat.items)if(!it.wire().isEmpty())check(groups.put(it.wire(),it.slot())==null,"wire id reused: "+it.wire());
        // Python and Java ramps must agree (thumbnails match the game).
        int[] r=Palette.ramp(0xd6aa4a);
        check(r.length==5&&r[3]==0xd6aa4a,"ramp keeps the chosen colour at shade 3");
        System.out.println("Cosmetic checks passed: "+checks+" checks, "+cat.items.size()+" pieces, worst outfit "+outfitQuads+" quads");
    }
    static Catalog.Item first(Catalog cat,String slot){for(var i:cat.items)if(i.slot().equals(slot))return i;return null;}
}
