import com.google.gson.JsonObject;
import java.util.*;

// Read the profile once per dialog. Checkbox changes only inspect in-memory metadata.
final class PresetCheck {
    final Map<String,JsonObject> installed=new HashMap<>();
    final Set<String> active=new HashSet<>(),external=new HashSet<>();
    static PresetCheck read(Engine e,Engine.Profile p)throws Exception{
        var check=new PresetCheck();
        var byId=new HashMap<String,String>();
        PresetMetadata.data.entrySet().forEach(x->byId.put(Net.str(x.getValue().getAsJsonObject(),"id"),x.getKey()));
        var managed=new HashSet<String>();
        for(var m:e.chosen(p,e.extras(p)))managed.add(m.file());
        var receipts=Engine.read(Content.stateFile(p));
        for(var m:e.catalog)if(PerformanceChoices.added(m))managed.add(receipts.getProperty("file/mr/"+m.id(),m.file()));
        for(var item:Content.list(e,p,false)){
            if(ProfileUpgrade.isHud(item.name()))continue;
            var path=item.file(p);
            if(!java.nio.file.Files.isRegularFile(path))path=Content.parked(p,item.name());
            if(!java.nio.file.Files.isRegularFile(path)){
                if(item.on()&&item.preset())for(var m:e.catalog)if(m.file().equals(item.name()))check.active.add(m.slug());
                continue;
            }
            try{
                for(var mod:Compatibility.read(path))if(!mod.nested()){
                    String slug=byId.getOrDefault(mod.id(),mod.id());
                    if(item.on()||!check.installed.containsKey(slug))check.installed.put(slug,mod.data());
                    if(item.on()){
                        check.active.add(slug);
                        if(!managed.contains(item.name()))check.external.add(slug);
                    }
                }
            }catch(Exception unreadable){/* Compatibility.inspect reports bad files before launch. */}
        }
        return check;
    }
    List<String> review(Set<String> selected){
        var mods=new HashMap<String,JsonObject>();
        for(String slug:selected){
            var meta=installed.getOrDefault(slug,PresetMetadata.data.getAsJsonObject(slug));
            if(meta!=null)mods.put(Net.str(meta,"id"),meta);
        }
        var notes=new LinkedHashSet<String>();
        for(var mod:mods.values())for(String kind:List.of("breaks","conflicts")){
            if(!mod.has(kind)||!mod.get(kind).isJsonObject())continue;
            for(var rule:mod.getAsJsonObject(kind).entrySet()){
                var other=mods.get(rule.getKey());if(other==null)continue;
                try{
                    if(Compatibility.matches(Net.str(other,"version"),rule.getValue()))
                        notes.add((kind.equals("breaks")?"Incompatible: ":"Declared conflict: ")+Net.str(mod,"id")+" "+Net.str(mod,"version")+" + "+rule.getKey()+" "+Net.str(other,"version")+". Disable one or change versions.");
                }catch(Exception invalid){notes.add("Check the version requirements for "+Net.str(mod,"id")+" and "+rule.getKey()+".");}
            }
        }
        notes.addAll(PerformanceWarnings.warnings(selected));
        return new ArrayList<>(notes);
    }
    List<String> preset(Set<String> selected){
        var all=new HashSet<>(external);all.addAll(selected);return review(all);
    }
    boolean confirmEnable(Collection<String> slugs){
        var before=review(active);var after=new HashSet<>(active);after.addAll(slugs);
        var warnings=review(after);warnings.removeAll(before);
        return PerformanceWarnings.confirm(null,warnings);
    }
    static boolean toggle(Engine e,Engine.Profile p,Content.Item item)throws Exception{
        if(!p.hud()||!item.group().equals("mods")||!item.available()||ProfileUpgrade.isHud(item.name()))return true;
        var path=item.file(p);
        if(!java.nio.file.Files.isRegularFile(path))path=Content.parked(p,item.name());
        var check=read(e,p);
        for(var mod:Compatibility.read(path))if(!mod.nested()){
            for(var entry:PresetMetadata.data.entrySet())
                if(Net.str(entry.getValue().getAsJsonObject(),"id").equals(mod.id()))return check.confirmEnable(List.of(entry.getKey()));
            return check.confirmEnable(List.of(mod.id()));
        }
        return true;
    }
}
