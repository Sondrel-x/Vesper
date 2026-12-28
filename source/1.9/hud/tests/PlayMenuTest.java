import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import vesper.play.MenuChoices;
import vesper.play.MenuChoices.*;
import vesper.play.PlayLayout;
import vesper.play.PlayLayout.Box;

/** The menu choices of a profile and the main menu's layout at every window size. No game needed. */
class PlayMenuTest {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    public static void main(String[] args) throws Exception{
        assert MenuChoices.directJoin(new String[]{"--quickPlayMultiplayer=localhost"});
        assert MenuChoices.directJoin(new String[]{"--server","localhost"});
        assert !MenuChoices.directJoin(new String[]{"--quickPlayPath","log.json"});

        Path root=Files.createTempDirectory("vesper-menus-test");
        try{choices(root);}
        finally{try(var all=Files.walk(root)){for(Path p:all.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}}
        automated();
        System.out.println("PlayMenuTest passed: profiles, damaged files, undo, "+layout()+" window sizes, "+extras()+" with other mods' buttons.");
    }

    static void choices(Path root) throws IOException{
        Path a=root.resolve("a/config"),b=root.resolve("b/config");
        var fresh=MenuChoices.at(a);
        check(!fresh.exists()&&!fresh.any()&&!fresh.tourSeen(),"a new profile is vanilla");
        for(var s:Surface.values())check(fresh.look(s)==Look.VANILLA,"vanilla "+s);
        check(Files.notExists(a),"reading writes nothing");

        check(MenuChoices.firstRun(a,Map.of(Surface.MAIN,Look.VESPER,Surface.PAUSE,Look.VESPER)),"first run saves");
        var first=MenuChoices.at(a);
        check(first.exists()&&first.vesper(Surface.MAIN)&&first.vesper(Surface.PAUSE)&&!first.vesper(Surface.REALMS),"first run choices");
        check(!MenuChoices.firstRun(a,Map.of(Surface.REALMS,Look.VESPER))&&!MenuChoices.at(a).vesper(Surface.REALMS),"first run never replaces a choice");
        check(!MenuChoices.at(b).exists(),"another profile is not touched");

        var before=first.snapshot();
        first.setAll(Look.VESPER);first.tourSeen(true);first.save();
        for(var s:Surface.values())check(MenuChoices.at(a).vesper(s),"use all "+s);
        first.setAll(Look.VANILLA);
        check(!first.any(),"use none");
        first.restore(before);first.save();
        check(MenuChoices.at(a).snapshot().equals(before)&&MenuChoices.at(a).tourSeen(),"undo");

        Path file=a.resolve(MenuChoices.FILE);
        Files.writeString(file,"main=Vesper \nsettings=other\nfuture.key=kept\n");
        var odd=MenuChoices.at(a);
        check(odd.vesper(Surface.MAIN)&&!odd.vesper(Surface.SETTINGS),"unknown value is vanilla");
        odd.set(Surface.LOADING,Look.VESPER);odd.save();
        check(Files.readString(file).contains("future.key=kept"),"unknown keys are kept");
        Files.write(file,"main=vesper\nsettings=\\u12".getBytes(StandardCharsets.ISO_8859_1));
        var damaged=MenuChoices.at(a);
        check(!damaged.any()&&damaged.exists(),"damaged file: vanilla, with the way back");
        try(var left=Files.list(a)){check(left.count()==1,"no temporary files left");}

        Files.createDirectories(b.getParent());
        Files.writeString(b,"a file where the folder should be");
        try{MenuChoices.at(b).save();check(false,"save must fail");}catch(IOException expected){}

        var session=MenuChoices.session(Look.VESPER);
        session.save();
        check(session.any()&&!session.saved()&&!session.exists(),"session only");
        var keys=new HashSet<String>();
        for(var s:Surface.values())check(keys.add(s.key)&&s.key.matches("[a-z]+"),"key "+s.key);
        check(keys.equals(Set.of("main","settings","worlds","connecting","realms","pause","loading","servers")),"the keys profiles already have");
        var independent=MenuChoices.at(root.resolve("per-screen"));
        independent.set(Surface.SERVERS,Look.VESPER);independent.save();
        var restored=MenuChoices.at(root.resolve("per-screen"));
        for(var surface:Surface.values())check(restored.vesper(surface)==(surface==Surface.SERVERS),"isolated multiplayer");
    }

    static void automated(){
        check(MenuChoices.automated(List.of("java.home","vesper.bench.join")),"benchmark");
        check(MenuChoices.automated(List.of("vesper.showcase")),"art review");
        check(!MenuChoices.automated(List.of("vesper.accent","vesper.base","vesper.preset","vesper.tuning","vesper.engine.vkgame")),"a normal start from the launcher");
    }

    static List<Box> all(PlayLayout p){
        var out=new ArrayList<>(p.taken());
        if(p.figure()!=null)out.addAll(List.of(p.figure(),p.name()));
        return out;
    }
    static void apart(List<Box> boxes,String at){
        for(int i=0;i<boxes.size();i++)for(int j=0;j<i;j++)check(!boxes.get(i).hits(boxes.get(j)),at+": "+boxes.get(i)+" and "+boxes.get(j));
    }
    static int layout(){
        int sizes=0,figures=0;
        int[][] labels={{20,48,24,42},{90,120,70,110},{20,48}};
        for(int w=PlayLayout.MIN_WIDTH;w<=1000;w+=w<480?1:7)for(int h=PlayLayout.MIN_HEIGHT;h<=600;h+=h<300?1:9)for(int[] nav:labels)for(int tabs=2;tabs<=3;tabs++){
            var p=PlayLayout.of(w,h,nav,tabs);
            String at=w+"x"+h;
            var boxes=all(p);
            for(var b:boxes)check(b.w()>0&&b.h()>0&&b.inside(w,h-14),at+" outside: "+b);
            apart(boxes,at);
            var inner=new ArrayList<>(p.tabs());
            inner.addAll(p.rows());
            inner.addAll(List.of(p.play(),p.all(),p.realms()));
            for(var b:inner)check(b.x()>=p.panel().x()&&b.y()>=p.panel().y()&&b.right()<=p.panel().right()&&b.bottom()<=p.panel().bottom(),at+" outside the panel: "+b);
            apart(inner,at);
            check(!p.rows().isEmpty()&&p.tabs().size()==tabs&&p.nav().size()==nav.length,at+" parts");
            if(p.figure()!=null)figures++;
            sizes++;
        }
        check(!PlayLayout.fits(279,240)&&!PlayLayout.fits(320,169)&&PlayLayout.fits(320,240),"small windows get the vanilla menu");
        // The smallest window at any GUI scale, and full HD at scales 2 and 4.
        for(int[] s:new int[][]{{320,240},{427,240},{480,270},{960,540}})check(PlayLayout.of(s[0],s[1],labels[0],2).figure()!=null,"player at "+s[0]+"x"+s[1]);
        check(PlayLayout.of(320,240,labels[0],2).rows().size()>=3,"three rows at the smallest guaranteed size");
        check(figures>sizes/2,"figures "+figures+" of "+sizes);
        return sizes;
    }
    static int extras(){
        int placed=0;
        for(int w=PlayLayout.MIN_WIDTH;w<=960;w+=5)for(int h=PlayLayout.MIN_HEIGHT;h<=540;h+=5){
            var p=PlayLayout.of(w,h,new int[]{20,48,24,42},2);
            var sizes=List.of(new Box(0,0,200,20),new Box(0,0,20,20),new Box(0,0,20,20),new Box(0,0,98,20));
            var corner=new Box(8,40,30,20);
            var out=p.extras(sizes,List.of(corner));
            if(out==null)continue;
            var boxes=new ArrayList<>(p.taken());
            boxes.add(corner);
            boxes.addAll(out);
            apart(boxes,w+"x"+h);
            for(var b:out)check(b.inside(w,h),"extra outside "+b);
            placed++;
        }
        var p=PlayLayout.of(320,240,new int[]{20,48,24,42},2);
        check(p.extras(List.of(),List.of()).isEmpty(),"nothing to place");
        check(p.extras(List.of(new Box(0,0,200,20),new Box(0,0,20,20)),List.of())!=null,"two buttons fit at 320x240");
        check(p.extras(Collections.nCopies(12,new Box(0,0,200,20)),List.of())==null,"too many buttons: vanilla");
        return placed;
    }
}
