package vesper.play;
import java.nio.file.*;
import java.util.*;
import vesper.play.PlayLayout.Box;
import static vesper.play.InterfaceStyle.*;
import static vesper.play.VesperScreenId.*;
public class ReturnLookTest {
 public static void main(String[] args)throws Exception{
    for(int[] size:new int[][]{{1280,720},{1920,1080}})for(int scale=1;scale<=4;scale++){
        int w=(size[0]+scale-1)/scale,h=(size[1]+scale-1)/scale;
        var corner=new Box(w-108,8,100,20);
        for(var id:List.of(MAIN_MENU,PAUSE_MENU)){
            var occupied=new ArrayList<Box>();
            occupied.add(id==MAIN_MENU?new Box(w/2-140,32,280,64):new Box(w/2-46,36,92,12));
            occupied.add(new Box(w/2-102,h/2,204,74));
            assert ReturnBounds.place(w,h,occupied).equals(corner);
            occupied.add(new Box(w-28,8,20,20));
            var alt=ReturnBounds.place(w,h,occupied);
            assert alt.x()==w-132&&alt.y()==8&&occupied.stream().noneMatch(alt::hits);
            occupied.add(new Box(0,0,w,30));
            var below=ReturnBounds.place(w,h,occupied);
            if(below!=null)assert below.inside(w,h)&&below.y()>=34&&occupied.stream().noneMatch(below::hits);
            assert ReturnBounds.place(w,h,List.of(new Box(0,0,w,h)))==null;
        }
        System.out.println(size[0]+"x"+size[1]+" / "+scale+" "+corner+" both menus passed");
    }
    var dir=Files.createTempDirectory("vesper-test");
    for(var id:List.of(MAIN_MENU,PAUSE_MENU))for(var mode:List.of(INHERIT,VANILLA_MC)){
        var c=MenuChoices.at(dir);
        c.setAll(MenuChoices.Look.VESPER);
        c.setOverride(id,mode);c.setOverride(CHAT_SETTINGS,VANILLA_MC);
        var other=id==MAIN_MENU?PAUSE_MENU:MAIN_MENU;
        c.setOverride(other,VANILLA_MC);
        c.returnToSleek(id);c.save();c=MenuChoices.at(dir);
        assert c.globalInterfaceStyle()==VESPER_SLEEK&&c.override(id)==INHERIT&&c.resolve(id)==VESPER_SLEEK;
        assert c.resolve(other)==VANILLA_MC&&c.override(CHAT_SETTINGS)==VANILLA_MC;
    }
    for(var id:List.of(MAIN_MENU,PAUSE_MENU)){
        var c=MenuChoices.at(dir);
        c.update("zoom",112);c.tourSeen(true);
        for(int i=0;i<20;i++){
            c.setAll(MenuChoices.Look.VANILLA);
            if(i%2==1)for(var screen:VesperScreenId.values())c.setOverride(screen,VANILLA_MC);
            c.save();c=MenuChoices.at(dir);
            c.returnToSleek(id);c.save();c=MenuChoices.at(dir);
            for(var s:MenuChoices.Surface.values())assert c.vesper(s):"stale "+s;
            for(var screen:VesperScreenId.values())assert c.resolve(screen)==VESPER_SLEEK&&c.override(screen)==INHERIT:screen;
            assert c.value("zoom",0,130)==112&&c.tourSeen();
        }
    }
    var cached=new Object();
    VesperBypassRender.mark(cached,true);
    VesperBypassRender.reset();
    assert !VesperBypassRender.active(cached);
    var fromSettings=MenuChoices.at(dir);
    fromSettings.setAll(MenuChoices.Look.VANILLA);
    fromSettings.global(VESPER_SLEEK);
    for(var s:MenuChoices.Surface.values())assert fromSettings.vesper(s);
    System.out.println("40 all-vanilla round trips with reload passed");
    System.out.println("Return persistence and unrelated overrides passed");
 }
}
