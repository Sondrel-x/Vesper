package vesper.cosmetics;

import java.util.Properties;

/** Read old keys in place until an explicit edit writes both formats. */
final class WardrobePrefs {
    private WardrobePrefs(){}
    static Look current(Properties prefs,String account){
        String value=prefs.getProperty("look");
        return value==null?Look.legacy(prefs.getProperty("style","badge"),account):Look.parse(value,account);
    }

    static Look saved(Properties prefs,int index,String account){
        String value=prefs.getProperty("outfit."+index+".look");
        if(value!=null)return Look.parse(value,account);
        String old=index<3?prefs.getProperty("look"+index):null;
        return old==null||old.isEmpty()?null:Look.legacy(old,account);
    }
}
