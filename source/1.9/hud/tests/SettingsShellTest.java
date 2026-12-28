package vesper.play;
import static vesper.play.VesperScreenId.*;
public class SettingsShellTest {
 public static void main(String[] args){
    for(var id:values()){
        boolean settings=switch(id){
            case MAIN_MENU,PAUSE_MENU,OPTIONS_HUB,MULTIPLAYER_BROWSER,SINGLEPLAYER_BROWSER,MODS_HUB,SOCIAL_HUB,WARDROBE->false;
            default->true;
        };
        assert SettingsRoutes.managed(id)==settings:id;
    }
    assert SettingsRoutes.resolve(VIDEO_SETTINGS).equals(new SettingsRoutes("Video","Advanced"));
    for(int[] size:new int[][]{{1280,720},{1920,1080}})for(int scale=1;scale<=4;scale++){
        int w=(size[0]+scale-1)/scale,h=(size[1]+scale-1)/scale;
        int left=Math.clamp(w/5,104,154)+14;
        var a=SettingsCanvas.fit(left,95,w-left-10,h-104);
        assert a.virtualWidth()>=360&&a.virtualHeight()>=224;
        assert a.virtualWidth()*a.scale()<=a.width()+.001&&a.virtualHeight()*a.scale()<=a.height()+.001;
        assert !a.contains(left,94)&&!a.contains(left-1,95)&&!a.contains(w-10,h-10);
        for(int i=0;i<a.virtualWidth();i++)assert Math.abs(a.localX(left+i*(double)a.scale())-i)<.01;
        for(int j=0;j<a.virtualHeight();j++)assert Math.abs(a.localY(95+j*(double)a.scale())-j)<.01;
        System.out.println(w+"x"+h+" canvas bounds and translated input passed");
    }
    System.out.println("17 child IDs and Video Advanced route passed");
 }
}
