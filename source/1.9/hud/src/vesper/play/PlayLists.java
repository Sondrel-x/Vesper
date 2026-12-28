package vesper.play;

import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.*;

/**
 * This profile's worlds and saved servers, read from its own saves folder and servers.dat with Minecraft's readers. Nothing is
 * pinged, looked up or written. Worlds are read on Minecraft's file threads; everything else here is for the render thread.
 */
final class PlayLists {
    /** Enough to find the last played ones without reading every world of a large collection. */
    private static final int CANDIDATES=24;
    private static final long MAX_ICON=1<<20;

    /** @param blocked null when it can be played from here, otherwise why not */
    record Entry(String id,String name,String detail,String tip,String blocked,class_642 server,class_8573 texture){
        class_2960 icon(){return texture==null?null:texture.method_52201();}
    }
    private record Found(List<class_34> worlds,Map<String,byte[]> icons){}

    private final class_310 mc;
    private CompletableFuture<Found> loading;
    private List<Entry> worlds=List.of(), servers=List.of();
    private String worldNote="Reading worlds…", serverNote="";
    PlayLists(class_310 mc){this.mc=mc;}

    List<Entry> worlds(){return worlds;}
    List<Entry> servers(){return servers;}
    String worldNote(){return worldNote;}
    String serverNote(){return serverNote;}
    boolean reading(){return loading!=null;}

    /** Reads both again. The old worlds stay visible until the new ones are there. */
    void reload(){
        var source=mc.method_1586();
        loading=CompletableFuture.supplyAsync(()->recent(source),class_156.method_27958())
            .thenCompose(source::method_43417)
            .thenApplyAsync(PlayLists::found,class_156.method_27958());
        readServers();
    }
    private static class_32.class_7410 recent(class_32 source){
        var all=source.method_235().comp_731();
        if(all.size()<=CANDIDATES)return new class_32.class_7410(all);
        var changed=new HashMap<class_32.class_7411,Long>();
        for(var level:all)changed.put(level,changed(level.method_43425()));
        return new class_32.class_7410(all.stream().sorted(Comparator.comparing(changed::get,Comparator.reverseOrder())).limit(CANDIDATES).toList());
    }
    private static long changed(Path file){
        try{return Files.getLastModifiedTime(file).toMillis();}catch(IOException e){return 0;}
    }
    private static Found found(List<class_34> all){
        var worlds=all.stream().sorted(Comparator.comparingLong(class_34::method_249).reversed()).limit(PlayLayout.MAX_ROWS).toList();
        var icons=new HashMap<String,byte[]>();
        for(var w:worlds){
            Path icon=w.method_27020();
            try{
                if(icon!=null&&Files.isRegularFile(icon,LinkOption.NOFOLLOW_LINKS)&&Files.size(icon)<=MAX_ICON)icons.put(w.method_248(),Files.readAllBytes(icon));
            }catch(IOException ignored){} // drawn with its first letter
        }
        return new Found(worlds,icons);
    }

    /** True once when new worlds have arrived. */
    boolean poll(){
        if(loading==null||!loading.isDone())return false;
        var done=loading;
        loading=null;
        closeIcons(worlds);
        var out=new ArrayList<Entry>();
        try{
            var found=done.join();
            for(var w:found.worlds)out.add(world(w,found.icons.get(w.method_248())));
            worldNote=out.isEmpty()?"No worlds here yet.":"";
        }catch(RuntimeException e){
            closeIcons(out);out.clear();
            worldNote="Worlds could not be read.";
            System.err.println("Vesper menus: worlds not read: "+e);
        }
        worlds=List.copyOf(out);
        return true;
    }
    private Entry world(class_34 w,byte[] icon){
        String id=w.method_248(),name=w.method_252();
        if(name==null||name.isBlank())name=id;
        String info=w.method_27429().getString();
        String when=w.method_249()<=0?"":DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).format(Instant.ofEpochMilli(w.method_249()).atZone(ZoneId.systemDefault()));
        // Damaged, locked or linked worlds need the original list, which explains and repairs them.
        String blocked=w.getClass()==class_34.class&&w.method_54552()?null:"Open All worlds to see what is wrong with this world.";
        String detail=when.isEmpty()?info:when+" · "+info;
        class_8573 texture=icon==null?null:texture(class_8573.method_52200(mc.method_1531(),id),icon);
        return new Entry(id,name,detail,name+"\n"+detail+(blocked==null?"":"\n"+blocked),blocked,null,texture);
    }

    private void readServers(){
        closeIcons(servers);
        var out=new ArrayList<Entry>();
        try{
            var list=saved();
            for(int i=0;i<list.method_2984()&&i<PlayLayout.MAX_ROWS;i++){
                var s=list.method_2982(i);
                String name=s.field_3752==null||s.field_3752.isBlank()?"Server "+(i+1):s.field_3752;
                String blocked=class_639.method_36224(s.field_3761)?null:"This server's address is not valid. Open All servers to edit it.";
                byte[] icon=s.method_49306();
                // Like Minecraft's list, the row does not show the address: people stream this screen.
                out.add(new Entry(s.field_3761,name,"Saved server",name+(blocked==null?"":"\n"+blocked),blocked,s,
                    icon==null?null:texture(class_8573.method_52202(mc.method_1531(),s.field_3761),icon)));
            }
            serverNote=out.isEmpty()?"No saved servers yet.":"";
        }catch(RuntimeException e){
            closeIcons(out);out.clear();
            serverNote="Servers could not be read.";
            System.err.println("Vesper menus: servers not read: "+e);
        }
        servers=List.copyOf(out);
    }
    private class_641 saved(){
        var list=new class_641(mc);
        list.method_2981();
        return list;
    }

    private static class_8573 texture(class_8573 t,byte[] png){
        try{t.method_52199(class_1011.method_49277(png));return t;}
        catch(IOException|RuntimeException e){t.close();return null;} // not a 64x64 PNG
    }
    private static void closeIcons(List<Entry> old){for(var e:old)if(e.texture!=null)e.texture.close();}

    /** The world folder may have been deleted since the list was read. */
    boolean present(Entry world){return mc.method_1586().method_230(world.id);}
    /** The server as it is saved now, or null when it was removed or changed since. */
    class_642 current(Entry server){
        var list=saved();
        for(int i=0;i<list.method_2984();i++){
            var s=list.method_2982(i);
            if(Objects.equals(s.field_3761,server.server.field_3761)&&Objects.equals(s.field_3752,server.server.field_3752))return s;
        }
        return null;
    }
    /** Minecraft's own lists use the same texture names, so these must be gone before one opens. */
    void close(){
        // Reading a world briefly takes its session lock. What opens next (a world, or the full list) must not find it taken.
        if(loading!=null)try{loading.get(2,TimeUnit.SECONDS);}
        catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(ExecutionException|TimeoutException|CancellationException ignored){}
        loading=null;
        closeIcons(worlds);closeIcons(servers);
        worlds=List.of();servers=List.of();
        worldNote="Reading worlds…";
    }
}
