package vesper.hud;

import java.util.*;
import java.io.IOException;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;

public final class Setup extends class_437 {
    private static final String[] PAGES={"Look & Feel","Controls","Video","Audio","HUD","Review"};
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
    public static void tick(){
        if(checked)return;
        var mc=Hud.game();
        if(mc.field_1687!=null||mc.field_1724!=null){checked=true;return;}
        if(mc.field_1755 instanceof class_412||mc.field_1755 instanceof class_3928){checked=true;return;}
        if(mc.field_1755==null||mc.field_1755.getClass()!=class_442.class||mc.method_18506()!=null)return;
        checked=true;
        try{
            if(SetupStore.interactive(FabricLoader.getInstance().getLaunchArguments(true),System.getProperties())
                &&store().fresh())mc.method_1507(new Setup(mc.field_1755,true));
        }catch(Exception|LinkageError e){System.err.println("Vesper setup unavailable: "+e);}
    }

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
        previous=first?store().last():new Properties();
        var o=Hud.game().field_1690;
        options=new class_7172<?>[]{null,null,o.method_42495(),o.method_41807(),o.method_42423(),o.method_42450(),
            o.method_41808(),o.method_42474(),o.method_42524(),o.method_42433(),o.method_42503(),
            o.method_45578(class_3419.field_15250),o.method_45578(class_3419.field_15253),null};
        initial=new Object[options.length];
        initial[0]=Boolean.parseBoolean(theme().getProperty("light"));
        initial[1]=List.of("1","2").contains(theme().getProperty("style","0"))?Integer.valueOf(theme().getProperty("style")):0;
        for(int i=2;i<13;i++)initial[i]=options[i].method_41753();
        initial[13]=Hud.cfg.flag("background");
        draft=initial.clone();
    }
    @Override protected void method_25426(){
        w=SetupStore.width(field_22789);x=(field_22789-w)/6;y=(field_22790-216)/2;
        var mc=Hud.game();
        try{
            skin=new class_8765(Math.min(132,field_22789-x-w-8),192,mc.method_31974(),mc.method_1582().method_73544(mc.method_53462(),false));
            skin.method_46421((field_22789+x+w-skin.method_25368())/2);
            skin.method_46419(y+12);
        }catch(RuntimeException|LinkageError e){skin=null;}
    }
    private int maxScale(){return Hud.game().method_22683().method_4476(0,Hud.game().method_1573());}
    private int max(int i){return switch(i){case 1->2;case 6->110;case 7->maxScale();case 8->260;default->32;};}
    private int min(int i){return switch(i){case 6->30;case 8->10;case 10->2;default->0;};}
    private void change(int i,int direction){
        if(draft[i] instanceof Boolean b)draft[i]=!b;
        else if(draft[i] instanceof Double d)draft[i]=Math.clamp(Math.round(d*100+direction*5),0,100)/100d;
        else draft[i]=Math.clamp((int)draft[i]+direction*(i==8?10:1),min(i),max(i));
    }
    private void reuse(){
        reused=true;
        for(int i=0;i<draft.length;i++){
            String s=previous.getProperty(SetupStore.KEYS.get(i));
            if(s==null||i==3&&!rawAvailable)continue;
            try{
                if(initial[i] instanceof Boolean){if(s.equals("true")||s.equals("false"))draft[i]=Boolean.valueOf(s);}
                else if(initial[i] instanceof Double){double d=Double.parseDouble(s);if(d>=0&&d<=1)draft[i]=d;}
                else{int v=Integer.parseInt(s);if(v>=min(i)&&v<=max(i)&&(i!=8||v%10==0))draft[i]=v;}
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
        try{store().save(saved);}catch(IOException e){error=true;return;}
        theme=saved;
        boolean changed=false;
        for(int i=2;i<13;i++)if(!initial[i].equals(draft[i])){set(options[i],draft[i]);changed=true;}
        if(changed)Hud.game().field_1690.method_1640();
        if(!initial[13].equals(draft[13])){Hud.cfg.toggle("background");Hud.cfg.save();}
        if(!initial[7].equals(draft[7]))Hud.game().method_15993();
        if(editor){var menu=new Menu();menu.page=Menu.Page.MOVE;Hud.game().method_1507(menu);}
        else Hud.game().method_1507(parent);
    }
    @Override public void method_25419(){
        if(first)try{store().save(null);}catch(IOException e){System.err.println("Vesper setup skip: "+e);}
        Hud.game().method_1507(parent);
    }
    private void go(int next){page=next;focus=0;buttons.clear();}
    private void skip(){
        System.arraycopy(initial,START[page],draft,START[page],START[page+1]-START[page]);
        if(page==4)editor=false;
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
        buttons.clear();hoverX=mx;hoverY=my;
        boolean light=(boolean)draft[0];
        ink=light?0xff241937:0xfffaf7ff;idle=light?0xffe5def5:0xff352b48;
        int color=light?0xfff6f2ff:0xff171224;
        if(draft[1].equals(2))g.method_25294(x,y,x+w,y+216,color);
        else Paint.round(g,x,y,w,216,Paint.fade(color,draft[1].equals(1)?.82f:.96f));
        int l=x+10,a=w-20,c=x+w/2;
        center(g,PAGES[page],c,y+12);
        for(int i=0;i<6;i++)Paint.round(g,c-46+i*16,y+29,12,3,i==page?Paint.ACCENT:idle);
        if(page==0)looks(g,l,a);
        else if(page==5){
            for(int i=0;i<14;i++){
                int b=l+(i/7)*(a/2),t=y+44+(i%7)*17;
                String label=LABEL[i]+" "+value(i);
                if(Hud.game().field_1772.method_1727(label)>a/2-2)label=switch(i){
                    case 2->"Sens ";case 8->"FPS ";case 10->"Chunks ";default->LABEL[i]+" ";
                }+value(i);
                Hud.text(g,label,b,t,ink);
            }
            if(editor)center(g,"Open editor after Finish",c,y+165);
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
                button(g,l,y+130,a,21,"Edit layout after Finish",editor,()->editor=!editor);
            }
        }
        if(error)center(g,"Could not save setup",c,y+176);
        int unit=(a-12)/4,t=y+188;
        button(g,l,t,unit,19,first?"Skip All":"Cancel",false,this::method_25419);
        if(page<5)button(g,l+unit+4,t,unit,19,"Skip",false,this::skip);
        if(page>0)button(g,l+2*(unit+4),t,unit,19,"Back",false,()->go(page-1));
        button(g,l+3*(unit+4),t,unit,19,page==5?"Finish":"Next",true,()->{if(page==5)finish();else go(page+1);});
    }
    @Override public boolean method_25402(class_11909 click,boolean twice){
        if(click.method_74245()==0)for(var b:buttons)if(b.box().hit(click.comp_4798(),click.comp_4799())){b.action().run();return true;}
        return false;
    }
    @Override public boolean method_25404(class_11908 key){
        int k=key.comp_4795();
        if(!buttons.isEmpty()){
            if(k==257||k==32||k==335){buttons.get(focus).action().run();return true;}
            if(k==258||k>=262&&k<=265){
                focus=Math.floorMod(focus+(k==263||k==265||k==258&&key.method_74239()?-1:1),buttons.size());return true;
            }
        }
        return super.method_25404(key);
    }

}
