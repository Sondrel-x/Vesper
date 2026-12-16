import vesper.render.gui.ReusePolicy;
import vesper.render.gui.ReusePolicy.State;

/** Checks the paused/menu world-image reuse rules without a game. */
public class GuiReusePolicyTest{
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    public static void main(String[] a){
        long ms=1_000_000L;
        var p=new ReusePolicy(500*ms,0);
        check(!p.reuse(State.PAUSED,800,600,0),"nothing captured yet: draw");
        check(p.wantsCapture(State.PAUSED),"paused frames are captured");
        check(!p.wantsCapture(State.MENU)&&!p.wantsCapture(State.PLAY),"menus mode off: no capture outside pause");
        p.captured(State.PAUSED,800,600,0);
        check(p.reuse(State.PAUSED,800,600,10*ms),"paused, same size, fresh: reuse");
        check(!p.reuse(State.PAUSED,1024,600,20*ms),"resize: draw");
        check(!p.valid(),"resize drops the image");
        p.captured(State.PAUSED,1024,600,30*ms);
        check(!p.reuse(State.PAUSED,1024,600,530*ms),"safety refresh after 500 ms");
        check(p.valid(),"a refresh keeps the image until the new capture replaces it");
        p.captured(State.PAUSED,1024,600,530*ms);
        check(!p.reuse(State.PLAY,1024,600,540*ms),"unpaused: always draw");
        check(!p.reuse(State.PAUSED,1024,600,550*ms),"pause again after playing: image was dropped");
        p.captured(State.PAUSED,1024,600,560*ms);
        p.invalidate();
        check(!p.reuse(State.PAUSED,1024,600,570*ms),"option changed: draw");
        p.captured(State.PAUSED,1024,600,580*ms);
        check(!p.reuse(State.MENU,1024,600,590*ms),"menus mode off: draw behind non-pausing screens");
        check(!p.reuse(State.PAUSED,1024,600,600*ms),"menu frame dropped the paused image");
        p.captured(State.PAUSED,1024,600,600*ms);
        check(!p.reuse(State.PAUSED,1024,600,500*ms),"clock went backwards: draw");
        // Opt-in menus mode: the world is redrawn at most every 33 ms behind an inventory.
        var m=new ReusePolicy(500*ms,33*ms);
        check(m.wantsCapture(State.MENU),"menus mode captures");
        m.captured(State.MENU,800,600,0);
        check(m.reuse(State.MENU,800,600,20*ms),"menu, within 33 ms: reuse");
        check(!m.reuse(State.MENU,800,600,40*ms),"menu, older than 33 ms: draw");
        m.captured(State.MENU,800,600,40*ms);
        check(!m.reuse(State.PAUSED,800,600,45*ms),"a menu image is never reused once paused");
        check(m.reusedFrames()==1&&m.drawnFrames()>=2,"counts reused and drawn frames");
        System.out.println("GUI world reuse policy verified.");
    }
}
