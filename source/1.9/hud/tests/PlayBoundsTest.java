import vesper.play.*;
import java.nio.file.*;
public class PlayBoundsTest {
 public static void main(String[] args)throws Exception {
  for(int[] pair:new int[][]{{1280,720},{1920,1080},{2560,1080},{3440,1440}}){
   for(int scale=1;scale<=4;scale++){
    int width=Math.ceilDiv(pair[0],scale),height=Math.ceilDiv(pair[1],scale);
    for(int tabs=2;tabs<=3;tabs++){
     var p=PlayLayout.of(width,height,new int[]{25,50,26,34,45},tabs);
     assert p.viewport().y()-p.tabs().getFirst().bottom()>=8;
     assert p.viewport().bottom()<p.play().y();
     assert p.quit().y()-p.looks().bottom()>=8;
     assert height-14-p.quit().bottom()>=8;
     for(boolean center:new boolean[]{true,false})for(int zoom=50;zoom<=100;zoom+=5){
      var b=p.model(center,zoom);
      assert b!=null&&b.inside(width,height):width+"x"+height;
      for(var item:p.taken())assert !b.hits(item);
     }
    }
    System.out.println(pair[0]+"x"+pair[1]+" / "+scale+" -> "+width+"x"+height+" passed");
   }
  }
  var dir=Files.createTempDirectory("menu");
  var m=MenuChoices.at(dir);
  m.setAll(MenuChoices.Look.VESPER);m.set(MenuChoices.Surface.SERVERS,MenuChoices.Look.VANILLA);
  m.update("dim",64);m.update("scale",80);m.save();
  var n=MenuChoices.at(dir);
  assert n.value("dim",0,100)==64&&n.value("scale",0,100)==80;
  assert n.vesper(MenuChoices.Surface.MAIN)&&!n.vesper(MenuChoices.Surface.SERVERS);
 }
}
