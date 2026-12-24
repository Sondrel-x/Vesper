import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.*;

/** One profile with unreadable settings never stops the launcher or the other profiles, and its files stay as they are. */
class DamagedProfileTest {
    /** The record of a backend test that did not finish. */
    static final String TRIAL=BackendTrial.REC_ID+"=abcd1\n"+BackendTrial.REC_ORIGINAL+"=opengl\n";
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static Map<String,String> bytes(Path dir)throws Exception{
        var out=new TreeMap<String,String>();
        try(var walk=Files.walk(dir)){for(Path f:walk.toList())out.put(dir.relativize(f).toString(),Files.isRegularFile(f)?HexFormat.of().formatHex(Files.readAllBytes(f)):"dir");}
        return out;
    }
    static List<String> buttons(Container c){
        var out=new ArrayList<String>();
        for(var x:c.getComponents()){
            if(x instanceof AbstractButton b)out.add(b.getText());
            if(x instanceof Container inner)out.addAll(buttons(inner));
        }
        return out;
    }
    /** Why the launch step refuses this profile, or "" if it does not. A stop by the repair step does not count: that is too late. */
    static String refusal(Engine e,Engine.Profile p)throws Exception{
        try{e.prepare(p,s->{});return "";}
        catch(RepairLog.Blocked late){throw new AssertionError("the repair step was entered for "+p,late);}
        catch(java.io.IOException ex){return String.valueOf(ex.getMessage());}
    }
    public static void main(String[] a)throws Exception{
        Path home=Files.createTempDirectory("vesper-damaged").toRealPath();
        System.setProperty("user.home",home.toString());
        try{
            Path base=Files.createDirectories(home.resolve(".vesper-client"));
            var e=new Engine(base);
            var good=e.create("Good","Custom");
            // file, content (null: keep the created one), expected name in the list
            String[][] cases={
                {"vesper.properties","kind=Custom\nname=Broken\nstory=\\uZZZZ\n","Broken"},
                {"vesper.properties","",null},
                {"vesper.properties","name=No kind\n"+TRIAL,"No kind"},
                {"vesper.properties","kind=Custom\n"+TRIAL,null},
                {"personal.properties","nickname=\\uZZZZ\n","Case 4"},
                {"content.properties","mods/x.jar=\\u12\n","Case 5"},
                {"mod-choices.properties","keep.x=\\uZZZZ\n","Case 6"},
                {"personal.properties","ram=lots\n","Case 7"},
                {"personal.properties","accent=blue\n","Case 8"},
                {"vesper.properties","kind= \nname=Blank kind\n","Blank kind"},
                {"vesper.properties","kind=Custom\nname= \n",null}};
            // The field a launch has to report as missing, by case.
            var missing=Map.of(2,"kind",3,"name",9,"kind",10,"name");
            var broken=new ArrayList<Engine.Profile>();var before=new ArrayList<Map<String,String>>();
            for(int i=0;i<cases.length;i++){
                var p=e.create("Case "+i,"Custom");
                Files.writeString(p.dir().resolve(cases[i][0]),cases[i][1]);
                Files.write(p.game().resolve("mods").resolve("own.jar"),new byte[]{1});
                // A repair record that stops the repair step, so a launch that gets that far is noticed.
                Files.createDirectories(ModActions.undoDir(p));
                Files.writeString(ModActions.undoDir(p).resolve("repair-1.properties"),"repair=1\n");
                broken.add(p);before.add(bytes(p.dir()));
            }
            // A folder without Vesper settings is not a profile, damaged or not.
            Files.createDirectories(base.resolve("instances/other"));

            var library=e.library();
            check(library.profiles().equals(List.of(good))&&e.profiles().equals(List.of(good)),"the good profile still loads: "+library.profiles());
            check(library.damaged().size()==cases.length,"every damaged profile is listed: "+library.damaged());
            for(int i=0;i<cases.length;i++){
                Path dir=broken.get(i).dir();
                var d=library.damaged().stream().filter(x->x.dir().equals(dir)).findFirst().orElseThrow();
                check(d.name().equals(cases[i][2]==null?dir.getFileName().toString():cases[i][2]),"case "+i+" name: "+d);
                check(d.reason().contains(cases[i][0]),"case "+i+" names the file: "+d);
                // The profile object is from before the damage, as in a launcher that was already open.
                String refusal=refusal(e,broken.get(i));
                check(refusal.contains(cases[i][0]),"case "+i+" cannot be prepared for launch: "+refusal);
                if(missing.containsKey(i)||i==1)check(refusal.contains("profile's "+missing.getOrDefault(i,"kind")+" is missing"),"case "+i+" names the field: "+refusal);
                check(bytes(dir).equals(before.get(i)),"case "+i+" is untouched by the refused launch");
                check(buttons(Studio.damagedTile(d,null)).equals(List.of("Open folder")),"case "+i+" offers only its folder");
            }
            // The start-up recovery and everything else that walks the profiles.
            var recovery=RepairLog.recoverAll(e.profiles());
            check(recovery.restored().isEmpty()&&recovery.blocked().isEmpty(),"start-up recovery runs");
            check(e.create("Another","Custom")!=null&&e.profiles().size()==2,"profiles can still be created");
            // A damaged play history is only a missing date.
            Files.writeString(good.dir().resolve("play-history.properties"),"started=\\uZZZZ\n");
            check(new PlayHistory().latest(e.profiles())==null,"a damaged play history does not stop the Home page");

            if(!GraphicsEnvironment.isHeadless())window(e,base,cases.length,List.of(broken.get(2),broken.get(3)));
            else System.out.println("Headless: the launcher window was not opened.");
            for(int i=0;i<cases.length;i++)check(bytes(broken.get(i).dir()).equals(before.get(i)),"case "+i+" files are untouched");
        }finally{
            try(var walk=Files.walk(home)){for(Path f:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(f);}
        }
        System.out.println("DamagedProfileTest passed");
        System.exit(0);
    }
    /** The real launcher window (never shown): with a good profile next to the damaged ones, and with only damaged ones. */
    static void window(Engine e,Path base,int damaged,List<Engine.Profile> stale)throws Exception{
        Files.writeString(base.resolve("launcher.properties"),"welcomed=1\n");
        var failure=new Throwable[1];
        SwingUtilities.invokeAndWait(()->{
            Vesper app=null;
            try{
                app=new Vesper(e);
                check(app.model.size()==2&&app.damaged.size()==damaged,"window lists: "+app.model+" "+app.damaged);
                check(app.status.getText().contains("damaged"),"the status line says so: "+app.status.getText());
                for(String page:List.of("Play","Profiles")){app.studio.page=page;app.refresh();}
                check(Collections.frequency(buttons(app.studio.canvas),"Open folder")==damaged,"library shows the damaged profiles");
                check(Collections.frequency(buttons(app.studio.canvas),"Play")==2,"only the good ones can be played");
                app.commandLine(new String[]{"--launch","Broken"});
                check(!app.busy&&app.status.getText().contains("damaged"),"the command line cannot launch one: "+app.status.getText());
                // Play on a profile damaged while the window was open: its unfinished backend test is not undone either.
                for(var p:stale){
                    var was=bytes(p.dir());String said="";
                    try{app.runGame(p,true);}catch(java.io.IOException ex){said=String.valueOf(ex.getMessage());}
                    check(said.contains("is missing")&&!app.busy&&bytes(p.dir()).equals(was),"Play stops first: "+said);
                }
                app.dispose();app=null;
                for(var p:e.profiles())Files.move(p.dir(),base.resolve(p.dir().getFileName()));
                app=new Vesper(e);
                check(app.model.isEmpty()&&e.profiles().isEmpty(),"no default profiles are created beside damaged ones");
                check(Collections.frequency(buttons(app.studio.canvas),"Open folder")==damaged,"the empty library shows them too");
            }catch(Throwable ex){failure[0]=ex;}
            finally{if(app!=null)app.dispose();}
        });
        if(failure[0]!=null)throw new AssertionError(failure[0]);
        System.out.println("Launcher window opened with damaged profiles.");
    }
}
