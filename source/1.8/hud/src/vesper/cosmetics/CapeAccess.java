package vesper.cosmetics;
import java.util.*;
public final class CapeAccess {
    private static final String OWNER="b0185053dbe74535983e6ce4be3919b2";
    private static final Map<String,String> assigned=Map.of("slwi_rose","3cbc5769407a44fba76febdabd0ba19b",
        "nug_hoard","c0fc29e45e1e4e44a628d96b2453a396",
        "rtg_crossroads","3ef326cef9b147389b231b1110fbe7f0",
        "sondrel_void","b0185053dbe74535983e6ce4be3919b2");
    public static boolean allows(String cape,String account){
        String owner=assigned.get(cape);
        if(owner==null)return !cape.equals("custom");
        String id=account.replace("-","");
        return owner.equalsIgnoreCase(id)||OWNER.equalsIgnoreCase(id);
    }
    public static String outfit(String style,String account){
        if(style.isEmpty())return "";
        String filtered=String.join(",",Arrays.stream(style.split(",")).filter(id->allows(id,account)).toList());
        return filtered.isEmpty()?"badge":filtered;
    }
}
