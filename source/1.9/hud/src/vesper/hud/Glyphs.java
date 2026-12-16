package vesper.hud;
import java.util.HashMap;
import net.minecraft.class_2477;
import net.minecraft.class_2561;
import net.minecraft.class_310;
import net.minecraft.class_5481;
/**
 * HUD rows are rebuilt every frame as new Text objects, and drawing a Text converts it to OrderedText (a bidi reorder
 * with several arrays) every time. Equal text gives an equal result, so the converted text and its width are kept in a
 * small cache keyed by the Text's own equals (content and style). Cleared when the language changes or past 512 entries
 * (changing values such as coordinates make new keys) and every 2 s (font or resource pack changes). Same pixels as before; only the repeated conversion is gone.
 */
final class Glyphs{
    private Glyphs(){}
    private record Entry(class_5481 ordered,int width){}
    private static final HashMap<class_2561,Entry> CACHE=new HashMap<>();
    private static Object language;private static long cleared;
    private static Entry entry(class_2561 text){
        Object now=class_2477.method_10517();
        long ms=System.currentTimeMillis();
        // Also every 2 s, so a resource pack that changes glyph widths is picked up at once.
        if(now!=language||CACHE.size()>512||ms-cleared>2000){CACHE.clear();language=now;cleared=ms;}
        Entry e=CACHE.get(text);
        if(e==null){var o=text.method_30937();e=new Entry(o,class_310.method_1551().field_1772.method_27525(text));CACHE.put(text,e);}
        return e;
    }
    static class_5481 ordered(class_2561 text){return entry(text).ordered();}
    static int width(class_2561 text){return entry(text).width();}
}
