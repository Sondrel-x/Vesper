import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import vesper.render.ThrottlePolicy;

class DirectCaptureTest {
    static void check(boolean ok,String message){
        if(!ok)throw new AssertionError(message);
    }

    // One JVM per matrix attempt. A missing hook or missing summary also fails.
    static boolean engaged(String arm,String log){
        var m=Pattern.compile("Vesper Render stats: .*?F3: direct=(on|off) directCalls=([0-9]+) replays=([0-9]+)\\b").matcher(log);
        return m.find()&&arm.equals(m.group(1))&&Long.parseLong(m.group(3))>0
            &&(Long.parseLong(m.group(2))>0)==arm.equals("on")&&!m.find();
    }

    public static void main(String[] args)throws Exception{
        if(args.length!=0){
            check(args.length==2&&engaged(args[0],Files.readString(Path.of(args[1]))),"Invalid F3 engagement");
            return;
        }
        var p=new ThrottlePolicy<Object>(250,40);
        Object id=new Object();
        for(int j=0;j<ThrottlePolicy.WARMUP;j++){
            p.beginFrame(j);
            check(p.needsRecording(id),"record warmup");
            p.timed(id,1);
        }
        p.beginFrame(250);
        check(p.needsRecording(id),"record even cheap entries on refresh");
        p.beginFrame(251);
        check(!p.needsRecording(id),"cheap entry goes direct");
        p.timed(id,300);
        p.beginFrame(252);
        check(p.needsRecording(id)&&p.live(id,false),"capture after direct spike");
        p.timed(id,300);
        p.beginFrame(253);
        check(!p.live(id,true),"replay fresh recording");
        p.invalidate();
        p.beginFrame(254);
        check(p.live(id,true)&&p.needsRecording(id),"full refresh after invalidation");

        String log="Vesper Render stats:  | F3: direct=on directCalls=4 replays=3 | GUI: ";
        check(engaged("on",log)&&engaged("off",log.replace("=on","=off").replace("=4","=0")),"valid arms");
        check(!engaged("on",log.replace("=4","=0"))&&!engaged("on",log.replace("=3","=0")),"zero counts");
        check(!engaged("off",log)&&!engaged("on","")&&!engaged("on",log+"\n"+log),"wrong or missing run");
        System.out.println("Direct capture transition and engagement checks passed.");
    }
}
