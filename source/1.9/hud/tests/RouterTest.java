package vesper.play;
import static vesper.play.InterfaceStyle.*;
public class RouterTest {
 public static void main(String[] args)throws Exception{
    var dir=java.nio.file.Files.createTempDirectory("route");
    var c=MenuChoices.at(dir);
    c.setAll(MenuChoices.Look.VESPER);
    for(var id:VesperScreenId.values()){
        c.setOverride(id,VANILLA_MC);assert c.resolve(id)==VANILLA_MC;
        c.setOverride(id,INHERIT);assert c.resolve(id)==VESPER_SLEEK;
    }
    c.setOverride(VesperScreenId.CHAT_SETTINGS,VESPER_SLEEK);c.global(VANILLA_MC);c.save();
    c=MenuChoices.at(dir);assert c.resolve(VesperScreenId.CHAT_SETTINGS)==VESPER_SLEEK;
    assert !c.vesper(MenuChoices.Surface.MAIN);
    Object home=new Object(),nativePage=new Object(),child=new Object();
    VesperBypassRender.transition(home,nativePage,true);
    VesperBypassRender.transition(nativePage,child,false);assert VesperBypassRender.active(child);
    VesperBypassRender.transition(child,home,false);assert !VesperBypassRender.active(home);
    VesperBypassRender.transition(home,null,false);assert !VesperBypassRender.active(child);
    System.out.println("Routing checks passed");
 }
}
