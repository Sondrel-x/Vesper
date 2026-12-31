package vesper.cosmetics;

import java.io.StringReader;

public class LookFitTest {
    public static void main(String[] args)throws Exception{
        // Isolate a fixture with every option, independent of the packaged artwork.
        var catalog=new Catalog(new StringReader("""
            {"slots":[],"collections":[],"items":[{"id":"hat","slot":"head","shift":3,
             "tilt":20,"parts":["bow","bell"],"channels":["primary"]}]}
            """));
        var field=Catalog.class.getDeclaredField("instance");
        field.setAccessible(true);
        var old=field.get(null);
        try{
            field.set(null,catalog);
            String basic="hat~c12abcd.-.-.-~h",token=basic+"~f4~g0~x-2~z3~r-15~d2";
            var look=Look.parse(token,null);
            assert look.toString().equals(token);
            assert look.basic().equals(basic);
            assert look.in("head").fit().equals(new Look.Fit(4,0,-2,3,-15,2));
            assert Look.parse(basic,null).in("head").fit().equals(Look.Fit.DEFAULT);
            var hostile=Look.parse("hat~f99~g-2~x-999~z99~r100~d255",null).in("head");
            assert hostile.fit().equals(new Look.Fit(4,0,-3,3,20,3));
            assert hostile.with(new Look.Fit(-1,9,5,-9,-40,4)).fit().equals(new Look.Fit(0,3,3,-3,-20,0));
        }finally{field.set(null,old);}

        float[] hsv=new float[3];
        assert Tint.rgb(1f/3,1,1)==0x00ff00;
        for(int rgb:new int[]{0,0xffffff,0x808080,0xff0000,0x00ff00,0x0000ff,0x982a31}){
            Tint.hsv(rgb,hsv);
            assert Tint.rgb(hsv[0],hsv[1],hsv[2])==rgb;
            assert Tint.parse(Tint.hex(rgb))==rgb;
        }
        assert Tint.parse("00abCD")==0xabcd;
        for(String bad:new String[]{"#fff","ff000000","#zz1234","-12345"})assert Tint.parse(bad)==-1;
        var colors=Tint.palette(.9f);
        assert colors.length==4&&colors[0]!=colors[1];
        // Wolves: the coat picks the skin, the fur and collar colours survive saving, and every coat exists for both.
        for(String id:new String[]{"wolf","wolf_pup"}){
            var wolf=Look.parse(id+"~v0~cffffff.33aa55~d1",null).in("companion");
            String kind=id.equals("wolf")?"wolf/":"pup/";
            if(!wolf.extra().equals(kind+"wolf_ashen")||wolf.colors()[1]!=0x33aa55||wolf.fit().parts()!=1)throw new AssertionError(id);
            if(wolf.item().variants().size()!=8||!Look.parse(id,null).in("companion").extra().equals(kind+"wolf"))throw new AssertionError(id);
            if(!Look.parse(wolf.token(),null).in("companion").token().equals(wolf.token()))throw new AssertionError(id);
        }
        System.out.println("Look fit and tint checks passed.");
    }
}
