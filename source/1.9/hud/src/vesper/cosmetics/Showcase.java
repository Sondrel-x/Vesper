package vesper.cosmetics;

import java.nio.file.*;
import java.util.*;
import net.minecraft.*;

/**
 * Automated art review for CI (-Dvesper.showcase=<shot list>). Creates a demo world, wears each
 * outfit from the list, saves third-person screenshots through the real renderer, runs the cosmetic
 * benchmark once (skipped with -Dvesper.showcase.bench=false), then quits. Never active in normal play.
 * A shot is name|look|view: front, back, or screen:<slot>:<section 0-2> for the wardrobe itself.
 */
public final class Showcase {
    private record Shot(String name,String look,String view){}
    private static List<Shot> shots;
    private static int phase,index,wait;
    private Showcase(){}

    public static void tick(class_310 mc){
        String list=System.getProperty("vesper.showcase");
        if(list==null||phase<0)return;
        try{
            if(shots==null){
                shots=new ArrayList<>();
                for(String line:Files.readAllLines(Path.of(list))){
                    var p=line.split("\\|");
                    if(p.length==3)shots.add(new Shot(p[0],p[1],p[2]));
                }
            }
            switch(phase){
                case 0 -> {
                    // Title screen, or any first-run screen (accessibility onboarding) after a while.
                    if(mc.field_1687==null&&(mc.field_1755 instanceof class_442&&++wait>40||++wait>400)){
                        System.out.println("[Vesper] showcase: creating the demo world from "+mc.field_1755);
                        mc.method_41735().method_41895("Showcase",net.minecraft.server.MinecraftServer.field_17704.method_28382(class_1934.method_8384(1)),
                            class_5285.field_40367,class_5317::method_41598,null);
                        phase=1;wait=0;
                    }
                }
                case 1 -> {
                    if(mc.field_1724!=null&&mc.field_1687!=null&&mc.field_1755==null&&++wait>300){
                        // Creative flight, then rise clear of trees so the back camera isn't blocked.
                        var player=mc.field_1724;
                        if(wait==301){player.method_31549().field_7479=true;player.method_7355();}
                        if(wait<340){player.method_18800(0,.8,0);return;}
                        player.method_18800(0,0,0);
                        mc.field_1690.field_1842=true;
                        System.out.println("[Vesper] showcase: in world, "+shots.size()+" shots");
                        phase=2;wait=0;index=0;
                    }
                }
                case 2 -> {
                    if(index>=shots.size()){
                        // Emotes, front view, wearing the last (full) outfit.
                        int k=index-shots.size();
                        if(k==0&&wait==0)mc.method_1507(null);
                        String[] emotes={"wave","cheer","dance","facepalm"};
                        if(k>=emotes.length){phase=3;wait=0;Emotes.stop();Wardrobe.wear(Look.parse(shots.isEmpty()?"":shots.get(0).look(),null));return;}
                        if(wait==0){mc.field_1690.method_31043(class_5498.values()[2]);Emotes.play(emotes[k]);}
                        if(++wait==14){
                            class_318.method_22690(mc.field_1697,"zz-emote-"+emotes[k]+".png",mc.method_1522(),1,t->{});
                            Emotes.stop();index++;wait=0;
                        }
                        return;
                    }
                    var shot=shots.get(index);
                    if(wait==0){
                        Wardrobe.wear(Look.parse(shot.look(),null));
                        mc.field_1690.method_31043(class_5498.values()[shot.view().equals("front")?2:1]);
                        var view=shot.view().split(":");
                        mc.method_1507(view[0].equals("screen")?new WardrobeScreen(null,view[1],Integer.parseInt(view[2]))
                            .facing(view.length>4?Float.parseFloat(view[3]):0,view.length>4?Float.parseFloat(view[4]):1):null);
                    }
                    if(++wait==40){
                        class_318.method_22690(mc.field_1697,shot.name()+".png",mc.method_1522(),1,t->{});
                        index++;wait=0;
                    }
                }
                case 3 -> {
                    if("false".equals(System.getProperty("vesper.showcase.bench"))){phase=-1;mc.method_1592();return;}
                    if(++wait==20){System.out.println("[Vesper] showcase: benchmark");mc.field_1690.method_31043(class_5498.values()[1]);Bench.start();}
                    if(wait>40&&!Bench.running()){
                        Files.writeString(mc.field_1697.toPath().resolve("screenshots/benchmark.txt"),Bench.status+"\n");
                        phase=-1;mc.method_1592();
                    }
                }
                default -> {}
            }
        }catch(Exception e){
            System.err.println("[Vesper] showcase failed: "+e);
            phase=-1;mc.method_1592();
        }
    }
}
