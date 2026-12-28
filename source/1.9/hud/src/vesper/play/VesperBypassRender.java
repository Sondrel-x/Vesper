package vesper.play;
import java.util.WeakHashMap;
/** Explicit entries for both styles keep Back from marking the custom parent. */
public final class VesperBypassRender {
 private static final WeakHashMap<Object,Boolean> flags=new WeakHashMap<>();
 static void reset(){flags.clear();}
 public static boolean active(Object s){return Boolean.TRUE.equals(flags.get(s));}
 static void mark(Object screen,boolean bypass){flags.put(screen,bypass);}
 static void transition(Object old,Object next,boolean nativePage){
    if(next==null){flags.clear();return;}
    if(old!=null)flags.putIfAbsent(old,false);
    flags.putIfAbsent(next,nativePage||active(old));
 }
}
