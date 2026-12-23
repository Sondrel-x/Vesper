import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/**
 * Vesper 2.2 mod management, part 1: reads every mod a profile can load (its mods folder, the jars parked in
 * disabled-mods, Vesper's preset and managed-dependency mods, and preset entries that the next launch will
 * install) with their Fabric metadata and SHA-512. Reading only: {@link ConflictResolver} decides, {@link ModActions}
 * changes files. No network, no Swing, so tests can run it against fixture folders.
 */
final class ModScanner {
    /** Where an entry comes from. PENDING: a preset mod the next launch will download (no file yet). */
    enum Source{USER,PRESET,DEPENDENCY,VESPER,PENDING}
    /** The loader a jar is written for, from the metadata file it carries. */
    enum Loader{FABRIC,QUILT,FORGE,NEOFORGE,UNKNOWN}

    /** fabric.mod.json essentials. Rule maps keep Fabric's raw version predicates (a string or an array of them). */
    record ModInfo(String id,String version,Set<String> provides,Map<String,JsonElement> depends,
                   Map<String,JsonElement> breaks,Map<String,JsonElement> conflicts,String environment,List<ModInfo> nested){
        boolean clientSide(){return !"server".equals(environment);}
    }
    /**
     * One jar, or a pending preset entry (path null). active: Fabric will load it on the next launch (it is in
     * mods/ and not switched off in content.properties). parked: it sits in disabled-mods/.
     */
    record Entry(String file,Path path,Source source,boolean active,boolean parked,String sha512,Loader loader,ModInfo mod){
        String id(){return mod==null?null:mod.id();}
        String version(){return mod==null?null:mod.version();}
        boolean vesperManaged(){return source==Source.PRESET||source==Source.DEPENDENCY||source==Source.PENDING;}
    }
    /** A Vesper Engine module (hud/src/vesper/engine/Module): it steps aside when one of providedBy is loaded. */
    record EngineModule(String id,String name,Set<String> providedBy,boolean forcedOn){}
    record Scan(List<Entry> entries,List<String> unreadable){
        List<Entry> active(){return entries.stream().filter(Entry::active).toList();}
    }

    /** What the resolver needs to know about the profile. Built by {@link ModManager#context} or by tests. */
    static final class Context{
        String minecraft=Engine.MC,loader="Fabric",loaderVersion=Engine.LOADER,java="21";
        /** Extra ids the game provides without a jar in mods/ (Fabric Loader's own nested mods). Null version: present, version unknown. */
        final Map<String,String> builtins=new HashMap<>();
        RenderBackend backend=RenderBackend.OPENGL;
        /** True only when a verified Vesper bridge lets Sodium-family mods run on VulkanMod. None exists yet. */
        boolean vulkanBridge;
        /** False for Custom profiles (no Vesper preset). */
        boolean preset=true;
        /** Fabric mod id -> the version Vesper's preset pins (SHA-512 pinned, benchmarked). */
        final Map<String,String> presetPins=new HashMap<>();
        final Set<String> presetFiles=new HashSet<>(),dependencyFiles=new HashSet<>();
        /** Preset file name -> metadata for preset mods not on disk yet. */
        final Map<String,ModInfo> pending=new LinkedHashMap<>();
        /** The profile's Vesper HUD jar name (never moved), or null. */
        String hudFile;
        final List<EngineModule> engineModules=new ArrayList<>();
        /** content.properties: "mods/&lt;file&gt;" keys switch jars off. */
        Properties controls=new Properties();
        /** mod-choices.properties: per-profile selections ("keep.&lt;mod id&gt;=&lt;file&gt;"). */
        Properties choices=new Properties();
    }

    static Scan scan(Path mods,Path parked,Context ctx)throws IOException{
        var out=new ArrayList<Entry>();var unreadable=new ArrayList<String>();var onDisk=new HashSet<String>();
        for(Path dir:new Path[]{mods,parked}){
            if(dir==null||!Files.isDirectory(dir))continue;
            boolean inParked=dir==parked;
            List<Path> jars;
            try(var s=Files.list(dir)){
                jars=s.filter(Files::isRegularFile).filter(f->f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")).sorted().toList();
            }
            for(Path jar:jars){
                String name=jar.getFileName().toString();
                if(!inParked)onDisk.add(name);
                boolean active=!inParked&&Content.active(ctx.controls,name);
                Source source=name.equals(ctx.hudFile)?Source.VESPER:ctx.dependencyFiles.contains(name)?Source.DEPENDENCY
                    :ctx.presetFiles.contains(name)?Source.PRESET:Source.USER;
                try{
                    var r=read(jar);
                    out.add(new Entry(name,jar,source,active,inParked,r.sha512(),r.loader(),r.mod()));
                }catch(IOException|RuntimeException ex){
                    unreadable.add(name);
                    String sha=null;try{sha=sha512(jar);}catch(IOException ignored){}
                    out.add(new Entry(name,jar,source,active,inParked,sha,Loader.UNKNOWN,null));
                }
            }
        }
        for(var e:ctx.pending.entrySet())if(!onDisk.contains(e.getKey()))
            out.add(new Entry(e.getKey(),null,Source.PENDING,Content.active(ctx.controls,e.getKey()),false,null,Loader.FABRIC,e.getValue()));
        return new Scan(List.copyOf(out),List.copyOf(unreadable));
    }

    record Read(String sha512,Loader loader,ModInfo mod){}
    private record Stamp(Path path,long size,long modified){}
    private static final Map<Stamp,Read> CACHE=Collections.synchronizedMap(new LinkedHashMap<>(256,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<Stamp,Read> eldest){return size()>512;}
    });
    static final int META_LIMIT=1<<20,NESTED_LIMIT=64<<20,MAX_DEPTH=3;
    static final long NESTED_TOTAL=256L<<20;

    /** Metadata and SHA-512 of one jar, cached by path, size and modification time. */
    static Read read(Path jar)throws IOException{
        var key=new Stamp(jar.toAbsolutePath().normalize(),Files.size(jar),Files.getLastModifiedTime(jar).toMillis());
        var hit=CACHE.get(key);
        if(hit!=null)return hit;
        String sha=sha512(jar);Loader loader;ModInfo mod=null;
        try(var zip=new ZipFile(jar.toFile())){
            var meta=zip.getEntry("fabric.mod.json");
            if(meta!=null){
                mod=info(parse(entryBytes(zip,"fabric.mod.json",META_LIMIT)),name->entryBytes(zip,name,NESTED_LIMIT),1);
                loader=Loader.FABRIC;
            }else if(zip.getEntry("quilt.mod.json")!=null)loader=Loader.QUILT;
            else if(zip.getEntry("META-INF/neoforge.mods.toml")!=null)loader=Loader.NEOFORGE;
            else if(zip.getEntry("META-INF/mods.toml")!=null||zip.getEntry("mcmod.info")!=null)loader=Loader.FORGE;
            else loader=Loader.UNKNOWN;
        }
        var r=new Read(sha,loader,mod);CACHE.put(key,r);return r;
    }
    interface Opener{byte[] bytes(String name)throws IOException;}
    private static byte[] entryBytes(ZipFile zip,String name,int limit)throws IOException{
        var e=zip.getEntry(name);
        if(e==null||e.getSize()>limit)return null;
        try(var in=zip.getInputStream(e)){
            byte[] b=in.readNBytes(limit+1);
            return b.length>limit?null:b;
        }
    }
    /** Builds a ModInfo; jar-in-jar libraries are read recursively (Fabric loads nested jars of nested jars too). */
    static ModInfo info(JsonObject meta,Opener open,int depth){
        var nested=new ArrayList<ModInfo>();
        if(depth<=MAX_DEPTH&&meta.has("jars")&&meta.get("jars").isJsonArray())for(var el:meta.getAsJsonArray("jars")){
            if(!el.isJsonObject())continue;
            String file=text(el.getAsJsonObject(),"file");
            if(file.isEmpty())continue;
            try{
                byte[] bytes=open.bytes(file);
                if(bytes==null)continue;
                var inner=unzip(bytes);
                byte[] m=inner.get("fabric.mod.json");
                if(m!=null)nested.add(info(parse(m),inner::get,depth+1));
            }catch(IOException|RuntimeException ignored){/* An unreadable nested jar is skipped, like a missing one. */}
        }
        String env=meta.has("environment")&&meta.get("environment").isJsonPrimitive()?meta.get("environment").getAsString():"*";
        return new ModInfo(text(meta,"id"),text(meta,"version"),strings(meta,"provides"),rules(meta,"depends"),
            rules(meta,"breaks"),rules(meta,"conflicts"),env,List.copyOf(nested));
    }
    private static Map<String,byte[]> unzip(byte[] jar)throws IOException{
        var out=new HashMap<String,byte[]>();long total=0;
        try(var in=new ZipInputStream(new ByteArrayInputStream(jar))){
            for(ZipEntry e;(e=in.getNextEntry())!=null;){
                String n=e.getName();
                if(e.isDirectory()||!(n.equals("fabric.mod.json")||n.toLowerCase(Locale.ROOT).endsWith(".jar")))continue;
                byte[] b=in.readNBytes(NESTED_LIMIT+1);
                if(b.length>NESTED_LIMIT)continue;
                total+=b.length;
                if(total>NESTED_TOTAL)break;
                out.put(n,b);
            }
        }
        return out;
    }
    static JsonObject parse(byte[] bytes)throws IOException{
        if(bytes==null)throw new IOException("missing fabric.mod.json");
        String s=new String(bytes,StandardCharsets.UTF_8);
        if(s.startsWith("\uFEFF"))s=s.substring(1);
        try{return JsonParser.parseString(s).getAsJsonObject();}
        catch(RuntimeException ex){throw new IOException("unreadable fabric.mod.json",ex);}
    }
    static String text(JsonObject o,String k){return o.has(k)&&o.get(k).isJsonPrimitive()?o.get(k).getAsString():"";}
    static Set<String> strings(JsonObject o,String k){
        var out=new LinkedHashSet<String>();
        if(o.has(k)&&o.get(k).isJsonArray())for(var el:o.getAsJsonArray(k))if(el.isJsonPrimitive())out.add(el.getAsString());
        return Collections.unmodifiableSet(out);
    }
    static Map<String,JsonElement> rules(JsonObject o,String k){
        var out=new LinkedHashMap<String,JsonElement>();
        if(o!=null&&o.has(k)&&o.get(k).isJsonObject())for(var e:o.getAsJsonObject(k).entrySet())out.put(e.getKey(),e.getValue());
        return Collections.unmodifiableMap(out);
    }
    static String sha512(Path file)throws IOException{
        try{
            var d=MessageDigest.getInstance("SHA-512");
            try(var in=new DigestInputStream(Files.newInputStream(file),d)){in.transferTo(OutputStream.nullOutputStream());}
            return HexFormat.of().formatHex(d.digest());
        }catch(NoSuchAlgorithmException ex){throw new IOException(ex);}
    }
}
