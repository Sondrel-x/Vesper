import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.zip.*;
import javax.swing.*;

/**
 * The launcher's crash-repair offer end to end, with its real Swing dialogs: a throwaway profile in a temp
 * folder gets a real crash report, offer() shows the dialog, a robot thread presses the buttons, and the test
 * checks what changed on disk. Needs a display: run with HEADLESS=false tools/test-launcher.sh CrashRepairDialogTest.
 */
class CrashRepairDialogTest {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static final List<String> seen=new CopyOnWriteArrayList<>();

    /** Presses each label in turn on whichever option dialog shows it; records every dialog message it saw. */
    static Thread presser(String... labels){
        var t=new Thread(()->{
            for(String label:labels){
                long end=System.currentTimeMillis()+15000;boolean done=false;
                while(!done&&System.currentTimeMillis()<end){
                    try{Thread.sleep(100);}catch(InterruptedException e){return;}
                    var hit=new boolean[1];
                    try{SwingUtilities.invokeAndWait(()->{
                        for(Window w:Window.getWindows())if(w.isShowing()&&w instanceof JDialog d){
                            var pane=find(d,JOptionPane.class);var button=button(d,label);
                            if(pane!=null&&button!=null){seen.add(String.valueOf(pane.getMessage()));button.doClick();hit[0]=true;return;}
                        }
                    });}catch(Exception e){return;}
                    done=hit[0];
                }
                if(!done){
                    // Close whatever is still open so offer() returns and the test fails instead of hanging.
                    seen.add("TIMEOUT waiting for "+label);
                    try{SwingUtilities.invokeAndWait(()->{for(Window w:Window.getWindows())if(w.isShowing()&&w instanceof JDialog)w.dispose();});}catch(Exception e){}
                    return;
                }
            }
        },"dialog-presser");
        t.setDaemon(true);t.start();return t;
    }
    static <T> T find(Container c,Class<T> type){
        for(Component k:c.getComponents()){if(type.isInstance(k))return type.cast(k);if(k instanceof Container cc){T r=find(cc,type);if(r!=null)return r;}}
        return null;
    }
    static JButton button(Container c,String text){
        for(Component k:c.getComponents()){if(k instanceof JButton b&&text.equals(b.getText()))return b;if(k instanceof Container cc){var r=button(cc,text);if(r!=null)return r;}}
        return null;
    }

    static Engine.Profile profile(Path root,String name)throws Exception{
        var p=new Engine.Profile(root.resolve(name),name,"vesper",Engine.MC,"Fabric");
        Path mods=Files.createDirectories(p.game().resolve("mods"));
        try(var z=new ZipOutputStream(Files.newOutputStream(mods.resolve("xaerolib-1.0.jar")))){
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write("{\"schemaVersion\":1,\"id\":\"xaerolib\",\"version\":\"1.0\"}".getBytes());z.closeEntry();
        }
        Files.createDirectories(p.game().resolve("crash-reports"));
        Files.writeString(p.dir().resolve("vesper.properties"),"name="+name+"\nkind=vesper\n");
        return p;
    }
    static void crash(Engine.Profile p)throws Exception{
        Path to=p.game().resolve("crash-reports/crash-2026-12-16_00.19.57-server.txt");
        Files.copy(Path.of("tests/crash-fixtures/crash-xaero-registry.txt"),to,StandardCopyOption.REPLACE_EXISTING);
        Files.setLastModifiedTime(to,java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
    }
    static int restorePoints(Engine.Profile p)throws Exception{
        Path r=RestorePoints.root(p);if(!Files.isDirectory(r))return 0;try(var s=Files.list(r)){return (int)s.count();}
    }

    public static void main(String[] a)throws Exception{
        if(GraphicsEnvironment.isHeadless()){System.out.println("Crash repair dialog test skipped (headless; run with HEADLESS=false).");return;}
        Path root=Files.createTempDirectory("vesper-crash-dialog");
        long started=System.currentTimeMillis()-5000;
        String ok=UIManager.getString("OptionPane.okButtonText");

        // 1. Apply: the fix button turns the crashing mod off (state only; the jar stays), after a restore point.
        var guard=new RepairGuard();
        var p=profile(root,"Apply");crash(p);
        String button=CrashRepair.plan(CrashDoctor.diagnose(List.of(),List.of(p.game().resolve("crash-reports/crash-2026-12-16_00.19.57-server.txt"))),
                CrashRepair.installed(p),4096,12288).button();
        seen.clear();var t=presser(button,ok);
        check(CrashRepair.offer(guard,null,null,p,started,"Minecraft closed with exit code 1."),"offer handled the crash");
        t.join(20000);
        check(!seen.toString().contains("TIMEOUT"),"dialogs answered: "+seen);
        check(seen.get(0).contains("xaerolib")&&seen.get(0).contains("exit code 1"),"offer names the mod and the failure: "+seen.get(0));
        check(seen.get(1).contains("xaerolib-1.0.jar is turned off"),"confirmation says what changed: "+seen.get(1));
        check("disabled".equals(Engine.read(Content.stateFile(p)).getProperty("mods/xaerolib-1.0.jar")),"mod marked off in content.properties");
        check(Files.exists(p.game().resolve("mods/xaerolib-1.0.jar")),"jar is not deleted or moved");
        check(restorePoints(p)==1,"one restore point taken before the change");
        check(!CrashRepair.installed(p).containsKey("xaerolib"),"turned-off mod is no longer counted as installed");

        Content.change(p,new Content.Item("mods","xaerolib-1.0.jar",false,true,false),true,false);
        seen.clear();t=presser(button,ok);
        check(!CrashRepair.offer(guard,null,null,p,started,"Minecraft closed with exit code 1."),"repeat falls back to details");
        t.join(20000);
        check(seen.toString().contains("already attempted")&&restorePoints(p)==1,"repeat blocked before write");

        // 2. Close: nothing is changed and no restore point is made.
        var q=profile(root,"Close");crash(q);
        seen.clear();t=presser("Close");
        check(CrashRepair.offer(guard,null,null,q,started,"Minecraft closed with exit code 1."),"Close still counts as handled");
        t.join(20000);
        check(seen.size()==1&&!seen.toString().contains("TIMEOUT"),"exactly one dialog: "+seen);
        check(!Files.exists(Content.stateFile(q))&&restorePoints(q)==0,"Close changes nothing");

        // 3. No evidence of a cause: no dialog at all, the launcher's generic error is used instead.
        var r=profile(root,"Nothing");
        check(!CrashRepair.offer(guard,null,null,r,started,"Minecraft closed with exit code 1."),"no findings: falls back to the generic dialog");

        for(Window w:Window.getWindows())check(!w.isShowing(),"no dialog left open");
        System.out.println("Crash repair dialog verified (apply, close, no findings).");
        System.exit(0);
    }
}
