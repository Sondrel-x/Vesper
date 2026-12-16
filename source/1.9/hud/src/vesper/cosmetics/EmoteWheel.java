package vesper.cosmetics;

import net.minecraft.*;
import vesper.hud.Paint;

/**
 * Emote wheel: hold B in game, point at an emote and let go (or click it). Escape or letting go in the
 * centre cancels. Opens only when no other screen is open, so typing B in chat or menus never triggers it.
 */
public final class EmoteWheel extends class_437 {
    static final int KEY=66; // GLFW_KEY_B
    private static boolean held;
    private int hovered=-1;
    private final long opened=System.nanoTime();

    EmoteWheel(){super(class_2561.method_43470("Emotes"));}

    /** Called every client tick: open the wheel on a fresh press of B. */
    static void tick(class_310 mc){
        boolean down=mc.field_1724!=null&&class_3675.method_15987(mc.method_22683(),KEY);
        if(down&&!held&&mc.field_1755==null&&!Emotes.all.isEmpty())mc.method_1507(new EmoteWheel());
        held=down;
    }

    @Override public boolean method_25421(){return false;}

    @Override public void method_25394(class_332 g,int mouseX,int mouseY,float delta){
        float open=Math.min(1,(System.nanoTime()-opened)/120_000_000f);
        int cx=field_22789/2,cy=field_22790/2,n=Emotes.all.size();
        int radius=(int)(Math.min(84,Math.min(field_22789,field_22790)/3)*(.8f+.2f*open));
        double dx=mouseX-cx,dy=mouseY-cy;
        hovered=-1;
        if(dx*dx+dy*dy>18*18){
            double a=(Math.toDegrees(Math.atan2(dx,-dy))+360+180.0/n)%360;
            hovered=(int)(a/(360.0/n))%n;
        }
        g.method_25294(0,0,field_22789,field_22790,Paint.fade(0x880b0710,open));
        Paint.round(g,cx-16,cy-16,32,32,Paint.PANEL);
        String playing=Emotes.playing();
        for(int i=0;i<n;i++){
            var e=Emotes.all.get(i);
            double ang=Math.toRadians(i*360.0/n);
            int x=cx+(int)(Math.sin(ang)*radius),y=cy-(int)(Math.cos(ang)*radius);
            int w=Math.max(56,field_22793.method_1727(e.name())+16);
            boolean on=i==hovered,cur=e.id().equals(playing);
            Paint.round(g,x-w/2,y-11,w,22,on?Paint.HOVER:cur?Paint.ACTIVE:Paint.PANEL);
            if(cur)g.method_25294(x-w/2+4,y+8,x+w/2-4,y+9,Paint.ACCENT);
            g.method_25300(field_22793,e.name(),x,y-4,on?0xffffffff:0xffd9cfe6);
        }
        String hint=hovered>=0?(Emotes.all.get(hovered).id().equals(playing)?"Release to stop":"Release to play"):"Point at an emote";
        g.method_25300(field_22793,hint,cx,cy+radius+22,0xff8a8099);
        g.method_25300(field_22793,"B",cx,cy-4,Paint.ACCENT);
        // Releasing B picks the hovered emote.
        if(!class_3675.method_15987(class_310.method_1551().method_22683(),KEY))choose();
    }

    private void choose(){
        if(hovered>=0)Emotes.play(Emotes.all.get(hovered).id());
        method_25419();
    }
    @Override public boolean method_25402(class_11909 click,boolean twice){
        if(click.method_74245()!=0)return false;
        choose();return true;
    }
}
