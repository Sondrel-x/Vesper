import java.nio.file.*;
import java.util.*;

/**
 * Finds the mod behind a problem by halving: switch off half of the suspects,
 * play, say whether the problem is still there, repeat. Only mods you added
 * yourself are suspects; Vesper's preset mods and the HUD stay on. The original
 * on/off state is restored at the end.
 */
final class Bisect {
    static Path file(Engine.Profile p){return p.dir().resolve("vesper-bisect.properties");}
    static boolean running(Engine.Profile p){return Files.isRegularFile(file(p));}
    static List<String> list(Properties s,String key){String v=s.getProperty(key,"");return v.isEmpty()?new ArrayList<>():new ArrayList<>(List.of(v.split("\n")));}
    static void put(Properties s,String key,List<String> v){s.setProperty(key,String.join("\n",v));}

    static String start(Engine e,Engine.Profile p)throws Exception{
        Engine.checkSettings(p);
        var suspects=new ArrayList<String>();var originallyOn=new ArrayList<String>();
        for(var item:Content.list(e,p,false)){
            if(item.preset()||ProfileUpgrade.isHud(item.name())||!item.group().equals("mods"))continue;
            if(item.on()){suspects.add(item.name());originallyOn.add(item.name());}
        }
        if(suspects.size()<2)throw new java.io.IOException("Add at least two of your own mods before searching. Vesper's preset mods are not suspects.");
        var s=new Properties();put(s,"suspects",suspects);put(s,"original",originallyOn);
        Engine.save(file(p),s);
        return apply(e,p,s);
    }
    /** The current test switches off the first half of the suspects. */
    private static String apply(Engine e,Engine.Profile p,Properties s)throws Exception{
        var suspects=list(s,"suspects");
        var off=new HashSet<>(suspects.subList(0,suspects.size()/2));
        var original=new HashSet<>(list(s,"original"));
        for(var item:Content.list(e,p,false)){
            if(!original.contains(item.name()))continue;
            boolean want=!off.contains(item.name());
            if(item.on()!=want)Content.change(p,item,want,false);
        }
        Engine.save(file(p),s);
        return "Test "+(s.getProperty("round","1"))+": "+off.size()+" of "+suspects.size()+" suspect mods are off. Play until you know whether the problem happens, then tell Vesper.";
    }
    /** stillBroken: the problem happened with the first half switched off. */
    static String answer(Engine e,Engine.Profile p,boolean stillBroken)throws Exception{
        Engine.checkSettings(p);
        var s=Engine.read(file(p));var suspects=list(s,"suspects");int half=suspects.size()/2;
        var next=stillBroken?suspects.subList(half,suspects.size()):suspects.subList(0,half);
        next=new ArrayList<>(next);
        s.setProperty("round",Integer.toString(Integer.parseInt(s.getProperty("round","1"))+1));
        if(next.size()<=1){
            String found=next.isEmpty()?null:next.getFirst();
            stop(e,p);
            return found==null?"No single mod explains it. Every mod is back as it was.":"Found it: "+found+". Every other mod is back as it was; switch this one off under Content.";
        }
        put(s,"suspects",next);
        return apply(e,p,s);
    }
    static void stop(Engine e,Engine.Profile p)throws Exception{
        Engine.checkSettings(p);
        var s=Engine.read(file(p));var original=new HashSet<>(list(s,"original"));
        for(var item:Content.list(e,p,false))if(original.contains(item.name())&&!item.on())Content.change(p,item,true,false);
        Files.deleteIfExists(file(p));
    }
}
