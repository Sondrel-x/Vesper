package vesper.hud;

import java.util.*;
import vesper.play.MenuLook;
import vesper.play.MenuChoices.*;
import java.io.IOException;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;

public final class Setup extends class_437 {
    private static final String[] PAGES={"Look & Feel","Controls","Video","Audio","HUD","Screens","Review"};
    private static final String[] LABEL={"Mode","Style","Sensitivity","Raw input","Auto-jump","Sprint",
        "FOV","GUI scale","FPS cap","VSync","View distance","Master","Music","HUD panels"};
    private static final int[] START={0,2,6,11,13,14};
    private static final String[] STYLE={"Frosted","Glass","Classic"};
    private static boolean checked;
    private static SetupStore store(){
        var game=FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize();
        var profile=new SetupStore(game.endsWith(".minecraft")?game.getParent():game);
        return profile.managed()?profile:new SetupStore(game);
    }
    private static Properties theme;
    static Properties theme(){
        if(theme==null)theme=store().read();
        return theme;
    }
    static boolean light(){return Boolean.parseBoolean(theme().getProperty("light"));}
    static boolean classic(){return "2".equals(theme().getProperty("style"));}
    static int panel(){
        int base=Boolean.parseBoolean(theme().getProperty("light"))?0xfff6f2ff:Paint.PANEL;
        return switch(theme().getProperty("style","0")){
            case "1" -> base&0xffffff|0xc9000000;
            case "2" -> base|0xff000000;
            default -> base;
        };
    }
    public static boolean reopen(class_437 title){
        if(!store().managed()||!MenuLook.choices().saved())return false;
        Hud.game().method_1507(new Setup(title,false));
        return true;
    }
    public static void tick(){
        if(checked)return;
        var mc=Hud.game();
        if(mc.field_1687!=null||mc.field_1724!=null){checked=true;return;}
        if(mc.field_1755 instanceof class_412||mc.field_1755 instanceof class_3928){checked=true;return;}
        if(mc.field_1755==null||mc.field_1755.getClass()!=class_442.class||mc.method_18506()!=null)return;
        checked=true;
        try{
            if(SetupStore.interactive(FabricLoader.getInstance().getLaunchArguments(true),System.getProperties())
                &&MenuLook.choices().saved()&&store().fresh())mc.method_1507(new Setup(mc.field_1755,true));
        }catch(Exception|LinkageError e){System.err.println("Vesper setup unavailable: "+e);}
    }

    private final Map<Surface,Look> screens=MenuLook.choices().snapshot();
    private final class_437 parent;
    private final boolean first;
    private final Properties previous;
    private final class_7172<?>[] options;
    private final Object[] initial,draft;
    private final List<Menu.Button> buttons=new ArrayList<>();
    private class_8765 skin;
    private int page,focus,x,y,w,ink,idle,hoverX,hoverY;
    private boolean editor,error,reused;
    private final boolean rawAvailable=class_3675.method_21735();

    Setup(class_437 parent,boolean first){
        super(class_2561.method_43470("Vesper setup"));
        this.parent=parent;this.first=first;
        if(first&&!MenuLook.choices().exists())screens.replaceAll((s,v)->Look.VESPER);
        previous=first?store().last():new Properties();
        var o=Hud.game().field_1690;
        options=new class_7172<?>[]{null,null,o.method_42495(),o.method_41807(),o.method_42423(),o.method_42450(),
            o.method_41808(),o.method_42474(),o.method_42524(),o.method_42433(),o.method_42503(),
            o.method_45578(class_3419.field_15250),o.method_45578(class_3419.field_15253),null};
        initial=new Object[SetupStore.KEYS.size()];
        initial[0]=Boolean.parseBoolean(theme().getProperty("light"));
        initial[1]=List.of("1","2").contains(theme().getProperty("style","0"))?Integer.valueOf(theme().getProperty("style")):0;
        for(int i=2;i<13;i++)initial[i]=options[i].method_41753();
        initial[13]=Hud.cfg.flag("background");
        initial[14]=Boolean.parseBoolean(theme().getProperty("alphabetical"));
        initial[15]=Boolean.parseBoolean(theme().getProperty("editorShortcut"));
        initial[16]=SetupStore.percent(theme(),"watermark",0);
        initial[17]=fireHeight();initial[18]=fireFade();
        initial[19]=shieldHeight();
        initial[20]=Boolean.parseBoolean(theme().getProperty("fullbright"));
        initial[21]=SetupStore.percent(theme(),"brightness",100);
        initial[22]=SetupStore.percent(theme(),"brightFade",30);
        initial[23]=Boolean.parseBoolean(theme().getProperty("brightKey"));
        draft=initial.clone();
    }
    @Override protected void method_25426(){
        w=SetupStore.width(field_22789);focus=0;if(card>=0)card-=card%columns();x=(field_22789-w)/6;y=(field_22790-216)/2;
        var mc=Hud.game();
        try{
            skin=new class_8765(Math.min(132,field_22789-x-w-8),192,mc.method_31974(),mc.method_1582().method_73544(mc.method_53462(),false));
            skin.method_46421((field_22789+x+w-skin.method_25368())/2);
            skin.method_46419(y+12);
        }catch(RuntimeException|LinkageError e){skin=null;}
    }
    private int card=-1;
    private boolean customized;
    private long previewStart;
    private static boolean inverted;
    private static float brightness;
    private static long lastFrame;
    public static int shieldHeight(){return SetupStore.percent(theme(),"shieldHeight",100);}
    public static void toggleBrightness(){
        if(Boolean.parseBoolean(theme().getProperty("brightKey")))inverted=!inverted;
    }
    public static float light(float vanilla){
        boolean enabled=Boolean.parseBoolean(theme().getProperty("fullbright"))^inverted;
        if(!enabled&&brightness==0){lastFrame=0;return vanilla;}
        long now=System.nanoTime();
        float target=enabled?SetupStore.percent(theme(),"brightness",100)/100f:0;
        brightness=SetupStore.approach(brightness,target,lastFrame==0?0:(now-lastFrame)/1000000,
            SetupStore.percent(theme(),"brightFade",30));
        lastFrame=now;
        return Math.max(vanilla,brightness);
    }
    private boolean guide;
    private int columns(){return w>=410?2:1;}
    public static int fireHeight(){return SetupStore.percent(theme(),"fireHeight",100);}
    public static int fireFade(){return SetupStore.percent(theme(),"fireFade",0);}
    private static void logo(class_332 g,int left,int top,int opacity){
        if(opacity>0)Hud.text(g,"Vesper",left,top,(255*opacity/100<<24)|0xc9afff);
    }
    public static void mark(class_332 g){
        logo(g,6,6,SetupStore.percent(theme(),"watermark",0));
    }
    private void openCard(int n){
        if(n<0)customized=false;
        card=n;focus=0;buttons.clear();dragging=null;previewStart=System.nanoTime();
    }
    private record Slider(int index,int left,int top,int width){}
    private final List<Slider> sliders=new ArrayList<>();
    private Slider dragging;
    private void slide(double x){
        int next=10*Math.clamp(Math.round(10*(x-dragging.left())/dragging.width()),0,10);
        if(dragging.index()==22&&!draft[22].equals(next))previewStart=System.nanoTime();
        draft[dragging.index()]=next;
    }
    @Override public boolean method_25403(class_11909 click,double dx,double dy){
        if(dragging==null)return false;
        slide(click.comp_4798());return true;
    }
    @Override public boolean method_25406(class_11909 click){
        dragging=null;return super.method_25406(click);
    }
    private void percent(class_332 g,int left,int top,int width,String label,int i){
        button(g,left,top,20,17,"-",false,()->change(i,-1));
        String value=i==22?((int)draft[i]*10)+" ms":draft[i]+"%";
        center(g,label+" "+value,left+width/2,top+1);
        int start=left+26,span=width-52,thumb=start+span*(int)draft[i]/100;
        sliders.add(new Slider(i,start,top,span));
        g.method_25294(start,top+13,start+span,top+15,ink);
        g.method_25294(thumb-2,top+11,thumb+2,top+17,Paint.ACCENT);
        button(g,left+width-20,top,20,17,"+",false,()->change(i,1));
    }
    private void cards(class_332 g,int l,int a){
        int cols=columns(),size=(a+6)/cols-6;
        center(g,"Customize   "+(card/cols+1)+" / "+(6/cols),x+w/2,y+13);
        for(int n=card;n<Math.min(6,card+cols);n++){
            int left=l+(n-card)*(size+6),c=left+size/2;
            Paint.round(g,left,y+34,size,137,idle);
            int b=left+6,width=size-12;
            switch(n){
                case 0 -> {
                    center(g,"Mods menu",c,y+44);
                    center(g,"Order of HUD widgets",c,y+60);
                    var items=Layout.Widget.values();
                    if((boolean)draft[14])Arrays.sort(items,Comparator.comparing(Hud::label,String.CASE_INSENSITIVE_ORDER));
                    for(int j=0;j<3;j++)center(g,Hud.label(items[j]),c,y+81+j*14);
                    button(g,b,y+137,width,21,(boolean)draft[14]?"Alphabetical":"Recommended",true,()->change(14,1));
                }
                case 1 -> {
                    center(g,"Right Shift",c,y+44);
                    center(g,"Choose the opening screen",c,y+60);
                    center(g,(boolean)draft[15]?"Drag and resize widgets":"Toggle HUD widgets",c,y+89);
                    center(g,"Esc from editor opens Mods",c,y+107);
                    button(g,b,y+137,width,21,(boolean)draft[15]?"HUD editor":"Mods",true,()->change(15,1));
                }
                case 2 -> {
                    center(g,"Vesper watermark",c,y+44);
                    center(g,"Inventory and Options",c,y+60);
                    Paint.round(g,c-46,y+78,92,28,0xff292339);
                    logo(g,c-17,y+88,(int)draft[16]);
                    percent(g,b,y+115,width,"Opacity",16);
                    button(g,b,y+139,width,19,draft[16].equals(0)?"Off":"On",!draft[16].equals(0),()->draft[16]=draft[16].equals(0)?80:0);
                }
                case 3 -> {
                    center(g,"Fire overlay",c,y+44);
                    center(g,"Lower or fade the flames",c,y+60);
                    g.method_25294(b,y+77,b+width,y+111,0xff292339);
                    int h=(int)draft[17],fade=(int)draft[18];
                    if(h>0&&fade<100)for(int j=0;j<10;j++)
                        g.method_25294(b+j*width/10,y+111-h*(j%2==0?30:21)/100,b+(j+1)*width/10,y+111,
                            (230*(100-fade)/100<<24)|0xff8822);
                    percent(g,b,y+117,width,"Height",17);
                    percent(g,b,y+141,width,"Fade",18);
                }
                case 4 -> {
                    center(g,"Shield height",c,y+44);
                    center(g,"Lower the first-person shield",c,y+60);
                    g.method_25294(b,y+76,b+width,y+128,0xff292339);
                    int top=y+119-(int)draft[19]*36/100;
                    g.method_25294(c-37,top,c-1,y+128,0xffbec6cf);
                    g.method_25294(c-34,top+3,c-4,y+128,0xff915d40);
                    percent(g,b,y+139,width,"Height",19);
                }
                case 5 -> {
                    center(g,"Fullbright",c,y+42);
                    center(g,"Brighten dark areas",c,y+55);
                    float level=(boolean)draft[20]?(int)draft[21]/100f:0;
                    float preview=SetupStore.approach(0,level,(System.nanoTime()-previewStart)/1000000,(int)draft[22]);
                    int shade=Paint.mix(0xff171224,0xffecdcb6,preview);
                    g.method_25294(b,y+70,b+width,y+85,shade);
                    percent(g,b,y+91,width,"Level",21);
                    percent(g,b,y+114,width,"Fade",22);
                    button(g,b,y+139,width/2-2,19,value(20), (boolean)draft[20],()->change(20,1));
                    button(g,c+2,y+139,width/2-2,19,"F7 "+value(23),(boolean)draft[23],()->change(23,1));
                }
            }
        }
        int unit=(a-12)/4,t=y+188;
        button(g,l,t,unit,19,first?"Skip All":"Cancel",false,this::method_25419);
        button(g,l+unit+4,t,unit,19,"Skip",false,()->{
            for(int n=card;n<Math.min(6,card+cols);n++){
                int[] starts={14,15,16,17,19,20,24};
                System.arraycopy(initial,starts[n],draft,starts[n],starts[n+1]-starts[n]);
            }
            advance();
        });
        button(g,l+2*(unit+4),t,unit,19,"Back",false,()->openCard(Math.max(-1,card-cols)));
        button(g,l+3*(unit+4),t,unit,19,"Next",true,this::advance);
    }
    private void advance(){
        if(card+columns()<6)openCard(card+columns());
        else{openCard(-1);customized=true;go(5);}
    }
    private int maxScale(){return Hud.game().method_22683().method_4476(0,Hud.game().method_1573());}
    private int max(int i){return switch(i){case 1->2;case 6->110;case 7->maxScale();case 16,17,18,19,21,22->100;case 8->260;default->32;};}
    private int min(int i){return switch(i){case 6->30;case 8->10;case 10->2;default->0;};}
    private void change(int i,int direction){
        if(i==20||i==22)previewStart=System.nanoTime();
        if(draft[i] instanceof Boolean b)draft[i]=!b;
        else if(draft[i] instanceof Double d)draft[i]=Math.clamp(Math.round(d*100+direction*5),0,100)/100d;
        else draft[i]=Math.clamp((int)draft[i]+direction*(i==8||i>=16?10:1),min(i),max(i));
    }
    private void reuse(){
        reused=true;
        for(int i=0;i<draft.length;i++){
            String s=previous.getProperty(SetupStore.KEYS.get(i));
            if(s==null||i==3&&!rawAvailable)continue;
            try{
                if(initial[i] instanceof Boolean){if(s.equals("true")||s.equals("false"))draft[i]=Boolean.valueOf(s);}
                else if(initial[i] instanceof Double){double d=Double.parseDouble(s);if(d>=0&&d<=1)draft[i]=d;}
                else{int v=Integer.parseInt(s);if(v>=min(i)&&v<=max(i)&&(i!=8&&i<16||v%10==0))draft[i]=v;}
            }catch(NumberFormatException ignored){}
        }
    }
    private String value(int i){
        Object v=draft[i];
        if(i==0)return (boolean)v?"Light":"Dark";
        if(i==1)return STYLE[(int)v];
        if(i==5)return (boolean)v?"Toggle":"Hold";
        if(i==7&&v.equals(0))return "Auto";
        if(i==8&&v.equals(260))return "Unlimited";
        if(v instanceof Double d)return Math.round(d*(i==2?200:100))+"%";
        if(v instanceof Boolean b)return b?"On":"Off";
        return v.toString();
    }
    @SuppressWarnings("unchecked")
    private static <T> void set(class_7172<T> option,Object value){option.method_41748((T)value);}
    private void finish(){
        Properties saved=new Properties();
        for(int i=0;i<draft.length;i++)saved.setProperty(SetupStore.KEYS.get(i),draft[i].toString());
        var menus=MenuLook.choices();
        var before=menus.snapshot();
        try{
            menus.restore(screens);
            menus.save();
            store().save(saved);
        }catch(IOException e){menus.restore(before);error=true;return;}
        theme=saved;inverted=false;
        boolean changed=false;
        for(int i=2;i<13;i++)if(!initial[i].equals(draft[i])){set(options[i],draft[i]);changed=true;}
        if(changed)Hud.game().field_1690.method_1640();
        if(!initial[13].equals(draft[13])){Hud.cfg.toggle("background");Hud.cfg.save();}
        if(!initial[7].equals(draft[7]))Hud.game().method_15993();
        if(editor&&Hud.game().field_1724!=null){var menu=new Menu();menu.page=Menu.Page.MOVE;Hud.game().method_1507(menu);}
        else Hud.game().method_1507(parent);
    }
    @Override public void method_25419(){
        if(first)try{store().save(null);}catch(IOException e){System.err.println("Vesper setup skip: "+e);}
        Hud.game().method_1507(parent);
    }
    private void go(int next){page=next;focus=0;buttons.clear();}
    private void skip(){
        if(page==5){screens.putAll(MenuLook.choices().snapshot());go(6);return;}
        System.arraycopy(initial,START[page],draft,START[page],START[page+1]-START[page]);
        if(page==4){
            editor=false;customized=false;
            System.arraycopy(initial,14,draft,14,draft.length-14);
        }
        go(page+1);
    }
    private void center(class_332 g,String s,int cx,int top){
        Hud.text(g,s,cx-Hud.game().field_1772.method_1727(s)/2,top,ink);
    }
    private void button(class_332 g,int left,int top,int width,int height,String label,boolean selected,Runnable action){
        var box=new Hud.Box(left,top,width,height);
        boolean hot=box.hit(hoverX,hoverY)||buttons.size()==focus;
        buttons.add(new Menu.Button(box,action));
        if(hot)Paint.round(g,left-2,top-2,width+4,height+4,ink);
        if(selected)Paint.round(g,left-1,top-1,width+2,height+2,Paint.ACCENT);
        Paint.round(g,left,top,width,height,selected?Paint.mix(idle,Paint.ACCENT,.26f):idle);
        center(g,label,left+width/2,top+(height-8)/2);
    }
    private void looks(class_332 g,int l,int a){
        int half=(a-4)/2,tile=(a-8)/3;
        for(int i=0;i<2;i++){
            boolean light=i==1;
            button(g,l+i*(half+4),y+45,half,21,light?"\u2600  Light":"\u263e  Dark",draft[0].equals(light),()->draft[0]=light);
        }
        for(int i=0;i<3;i++){
            int j=i,b=l+i*(tile+4),c=b+tile/2;
            button(g,b,y+74,tile,67,STYLE[i],draft[1].equals(i),()->draft[1]=j);
            g.method_25294(b+5,y+79,b+tile-5,y+98,0xff5d4294);
            g.method_25294(c,y+79,b+tile-5,y+98,Paint.ACCENT);
            if(i==2)g.method_25294(b+10,y+83,b+tile-10,y+94,0xff292339);
            else Paint.round(g,b+10,y+83,tile-20,11,i==0?0xcdded5ff:0x44ffffff);
            g.method_25294(b+13,y+86,c,y+88,0xffffffff);
            center(g,switch(i){case 0->"Soft tint";case 1->"Clear";default->"Pixel";},c,y+122);
        }
        if(!previous.isEmpty())button(g,l,y+149,a,18,reused?"Last setup loaded":"Use last setup",reused,this::reuse);
    }
    @Override public void method_25420(class_332 g,int mx,int my,float delta){
        if(Hud.game().field_1687==null)method_57728(g,delta);
    }
    @Override public void method_25394(class_332 g,int mx,int my,float delta){
        if(skin!=null)try{skin.method_25394(g,mx,my,delta);}catch(RuntimeException|LinkageError e){skin=null;}
        buttons.clear();sliders.clear();hoverX=mx;hoverY=my;
        boolean light=(boolean)draft[0];
        ink=light?0xff241937:0xfffaf7ff;idle=light?0xffe5def5:0xff352b48;
        int color=light?0xfff6f2ff:0xff171224;
        if(draft[1].equals(2))g.method_25294(x,y,x+w,y+216,color);
        else Paint.round(g,x,y,w,216,Paint.fade(color,draft[1].equals(1)?.82f:.96f));
        int l=x+10,a=w-20,c=x+w/2;
        if(card>=0){cards(g,l,a);return;}
        center(g,PAGES[page],c,y+12);
        for(int i=0;i<PAGES.length;i++)Paint.round(g,c-54+i*16,y+29,12,3,i==page?Paint.ACCENT:idle);
        if(guide){
            center(g,"Right Shift > Mods > Look & Feel",c,y+51);
            center(g,"Esc in HUD editor returns to Mods",c,y+67);
            button(g,l,y+89,a,19,"Look & Feel",false,()->{guide=false;go(0);});
            button(g,l,y+113,a,19,"HUD > Customize",false,()->{guide=false;go(4);openCard(0);});
            button(g,l,y+137,a,19,"Screens",false,()->{guide=false;go(5);});
            button(g,l,y+181,a,19,"Back to review",true,()->{guide=false;go(6);});
            return;
        }
        if(page==0)looks(g,l,a);
        else if(page==5){
            int row=0;
            for(var s:Surface.values()){
                boolean on=screens.get(s)==Look.VESPER;
                button(g,l,y+37+row++*16,a,14,s.label+": "+(on?"Vesper":"Vanilla"),on,
                    ()->screens.put(s,on?Look.VANILLA:Look.VESPER));
            }
            int half=(a-4)/2;
            button(g,l,y+150,half,16,"All Vesper",false,()->screens.replaceAll((s,v)->Look.VESPER));
            button(g,l+half+4,y+150,half,16,"All Vanilla",false,()->screens.replaceAll((s,v)->Look.VANILLA));
            center(g,"Loading changes next launch",c,y+172);
        }
        else if(page==6){
            for(int i=0;i<14;i++){
                int b=l+(i/7)*(a/2),t=y+44+(i%7)*17;
                String label=LABEL[i]+" "+value(i);
                if(Hud.game().field_1772.method_1727(label)>a/2-2)label=switch(i){
                    case 2->"Sens ";case 8->"FPS ";case 10->"Chunks ";default->LABEL[i]+" ";
                }+value(i);
                Hud.text(g,label,b,t,ink);
            }
            button(g,l,y+163,a,17,"Where to change later",false,()->{guide=true;go(6);});
        }else{
            for(int i=START[page];i<START[page+1];i++){
                int j=i,t=y+43+(i-START[page])*25;
                Hud.text(g,LABEL[i],l,t+6,ink);
                if(i==3&&!rawAvailable)center(g,"Unavailable",l+a-54,t+6);
                else if(draft[i] instanceof Boolean)button(g,l+a-108,t,108,19,value(i),(boolean)draft[i],()->change(j,1));
                else{
                    button(g,l+a-108,t,20,19,"-",false,()->change(j,-1));
                    center(g,value(i),l+a-54,t+6);
                    button(g,l+a-20,t,20,19,"+",false,()->change(j,1));
                }
            }
            if(page==4){
                if((boolean)draft[13])Paint.round(g,c-48,y+80,96,30,idle);
                center(g,"FPS  -  Sample",c,y+91);
                if(Hud.game().field_1724!=null)button(g,l,y+119,a,19,"Edit layout after Finish",editor,()->editor=!editor);
                button(g,l,y+143,a,19,"Customize",false,()->openCard(0));
            }
        }
        if(error)center(g,"Could not save setup",c,y+29);
        int unit=(a-12)/4,t=y+188;
        button(g,l,t,unit,19,first?"Skip All":"Cancel",false,this::method_25419);
        if(page<6)button(g,l+unit+4,t,unit,19,"Skip",false,this::skip);
        if(page>0)button(g,l+2*(unit+4),t,unit,19,"Back",false,() -> {
            if(page==5&&customized){go(4);openCard(6-columns());}
            else go(page-1);
        });
        button(g,l+3*(unit+4),t,unit,19,page==6?"Finish":"Next",true,()->{if(page==6)finish();else go(page+1);});
    }
    @Override public boolean method_25402(class_11909 click,boolean twice){
        if(click.method_74245()==0&&card>=0)for(var s:sliders){
            double x=click.comp_4798()-s.left(),y=click.comp_4799()-s.top();
            if(x>=-3&&x<=s.width()+3&&y>=9&&y<=18){
                dragging=s;slide(click.comp_4798());return true;
            }
        }
        if(click.method_74245()==0)for(var b:buttons)if(b.box().hit(click.comp_4798(),click.comp_4799())){b.action().run();return true;}
        return false;
    }
    @Override public boolean method_25404(class_11908 key){
        int k=key.comp_4795();
        if(!buttons.isEmpty()){
            if(k==257||k==32||k==335){buttons.get(focus).action().run();return true;}
            if(k==258||k>=262&&k<=265){
                focus=SetupStore.moveFocus(focus,k,key.method_74239(),buttons.size());return true;
            }
        }
        return super.method_25404(key);
    }

}
