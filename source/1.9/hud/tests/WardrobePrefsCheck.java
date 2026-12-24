package vesper.cosmetics;

import java.util.Properties;

/**
 * Wardrobe settings migration and cape locks, against the catalog JSON on the classpath. No game or account needed.
 * Lives in hud/tests, so it is never in the shipped jar; build-hud.sh and preview-22.yml run it next to FitCheck.
 */
public final class WardrobePrefsCheck {
    private static void check(boolean ok,String label){
        if(!ok)throw new AssertionError(label);
    }
    public static void main(String[] args){
        String guest="00000000000000000000000000000000";
        Properties p=new Properties();
        p.setProperty("style","jay");
        p.setProperty("look2","luna");
        p.setProperty("favourites","phoenix_wings");
        Properties before=(Properties)p.clone();
        check(WardrobePrefs.current(p,guest).toString().equals("seraph_wings"),"active alias");
        check(WardrobePrefs.saved(p,2,guest).toString().equals("fallen_wings"),"saved alias");
        check(WardrobePrefs.saved(p,3,guest)==null&&p.equals(before),"read-only migration");
        p.setProperty("look","");
        p.setProperty("outfit.2.look","phoenix_wings~a2~h");
        check(WardrobePrefs.current(p,guest).isEmpty(),"explicit unequip");
        check(WardrobePrefs.saved(p,2,guest).toString().equals("phoenix_wings~a2~h"),"modern precedence");
        int free=0,locked=0;
        for(var item:Catalog.get().items){
            String id=item.id();
            boolean open=item.owner().isEmpty();
            check(CapeAccess.allows(id,guest)==open,id);
            check(!Look.parse(id,guest).isEmpty()==open,id);
            check(!Look.legacy(id,guest).isEmpty()==open,id);
            if(open)free++;
            else{
                check(!Look.parse(id,item.owner()).isEmpty(),id);
                locked++;
            }
        }
        check(locked==4&&free>=60,"catalog coverage");
        System.out.println("Migration OK, free="+free+", locked="+locked);
    }
}
