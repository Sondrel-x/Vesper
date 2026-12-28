package vesper.play;
import java.util.*;
import static vesper.play.KeybindIndex.Filter.*;
public class KeybindIndexTest {
 public static void main(String[] args){
    var entries=new ArrayList<KeybindIndex.Entry>();
    entries.add(new KeybindIndex.Entry("Jump","Movement","Space","key.keyboard.space",""));
    entries.add(new KeybindIndex.Entry("Sneak","Movement","Left Shift","key.keyboard.left.shift",""));
    entries.add(new KeybindIndex.Entry("Toggle Culling","Entity Culling","Space","key.keyboard.space","entityculling"));
    entries.add(new KeybindIndex.Entry("Context only","Map","Space","key.keyboard.space",""));
    for(int i=0;i<1024;i++)entries.add(new KeybindIndex.Entry("Hotkey "+i,"Group "+i/8,"Not Bound","","modid"));
    var k=new KeybindIndex(entries,(i,j)->i!=3);
    assert k.filter("",ALL,null).size()==1028;
    assert k.filter("left shift",BOUND,null).equals(List.of(1));
    assert k.filter("MOVEMENT",ALL,null).size()==2;
    assert k.filter("EntityCulling",ALL,null).equals(List.of(2));
    assert k.filter("space",ALL,null).size()==3;
    assert k.filter("Not Bound",ALL,null).size()==1024;
    assert k.filter("modid",UNBOUND,null).size()==1024;
    assert k.filter("",CONFLICTS,null).equals(List.of(0,2));
    assert k.filter("",CONFLICTS,"Movement").equals(List.of(0));
    assert k.conflicts(0).equals(List.of(2));
    assert k.filter("xyz",ALL,null).isEmpty();
    var all=k.filter("",ALL,null);
    for(int h:new int[]{160,180,224,270,540,1080})for(int i=0;i<all.size();i++){
        var lines=k.lines(all,i,46,h-27);
        assert lines.getFirst().header()&&!lines.getLast().header();
        for(var row:lines)assert row.y()>=46&&row.y()+(row.header()?16:24)<=h-27;
    }
    entries.set(2,new KeybindIndex.Entry("Toggle Culling","Entity Culling","Not Bound","","entityculling"));
    k=new KeybindIndex(entries,(i,j)->i!=3);
    assert k.filter("",CONFLICTS,null).isEmpty();
    System.out.println("1028 synthetic bindings: search, chips, context, duplicate removal, category headers, clipping passed");
 }
}
