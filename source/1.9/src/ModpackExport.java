import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.*;

/** Writes a profile as a Modrinth modpack (.mrpack) that other launchers can import. */
final class ModpackExport{
    private ModpackExport(){}
    static final List<String> OVERRIDES=List.of("config","options.txt","resourcepacks","shaderpacks");

    static String digest(Path f,String alg)throws Exception{
        var d=MessageDigest.getInstance(alg);try(var in=new java.security.DigestInputStream(Files.newInputStream(f),d)){in.transferTo(java.io.OutputStream.nullOutputStream());}
        return HexFormat.of().formatHex(d.digest());
    }
    static String loader(Engine.Profile p){
        try{var f=p.dir().resolve("fabric-import.json");if(Files.isRegularFile(f)){String id=Net.str(JsonParser.parseString(Files.readString(f)).getAsJsonObject(),"id");var m=java.util.regex.Pattern.compile("fabric-loader-([^-]+)-").matcher(id);if(m.find())return m.group(1);}}
        catch(Exception ignored){}
        return Engine.LOADER;
    }

    static String export(Engine e,Engine.Profile p,Path out,Consumer<String> progress)throws Exception{
        Path mods=p.game().resolve("mods");var jars=new ArrayList<Path>();
        if(Files.isDirectory(mods))try(var s=Files.list(mods)){for(var f:s.toList()){String n=f.getFileName().toString();if(n.endsWith(".jar")&&!ProfileUpgrade.isHud(n))jars.add(f);}}
        var sha512=new LinkedHashMap<Path,String>();for(var f:jars){progress.accept("Hashing "+f.getFileName());sha512.put(f,digest(f,"SHA-512"));}
        // Ask Modrinth which jars it hosts, so the pack links to them instead of copying them.
        var known=new HashMap<String,JsonObject>();
        if(!sha512.isEmpty())try{
            progress.accept("Looking up mods on Modrinth…");
            var body=new JsonObject();var list=new JsonArray();sha512.values().forEach(list::add);body.add("hashes",list);body.addProperty("algorithm","sha512");
            var res=Net.post(Catalog.MR+"version_files",body);
            for(var entry:res.entrySet())for(var file:entry.getValue().getAsJsonObject().getAsJsonArray("files")){var o=file.getAsJsonObject();if(entry.getKey().equalsIgnoreCase(Net.str(o.getAsJsonObject("hashes"),"sha512")))known.put(entry.getKey().toLowerCase(Locale.ROOT),o);}
        }catch(Exception offline){/* Without Modrinth every mod goes into overrides. */}
        var index=new JsonObject();index.addProperty("formatVersion",1);index.addProperty("game","minecraft");
        index.addProperty("versionId","1.0.0");index.addProperty("name",p.name());index.addProperty("summary","Exported from Vesper");
        var files=new JsonArray();var bundled=new ArrayList<Path>();
        for(var entry:sha512.entrySet()){
            var hit=known.get(entry.getValue().toLowerCase(Locale.ROOT));if(hit==null){bundled.add(entry.getKey());continue;}
            var f=new JsonObject();f.addProperty("path","mods/"+entry.getKey().getFileName());
            var hashes=new JsonObject();hashes.addProperty("sha1",digest(entry.getKey(),"SHA-1"));hashes.addProperty("sha512",entry.getValue());f.add("hashes",hashes);
            var env=new JsonObject();env.addProperty("client","required");env.addProperty("server","optional");f.add("env",env);
            var dl=new JsonArray();dl.add(Net.str(hit,"url"));f.add("downloads",dl);f.addProperty("fileSize",Files.size(entry.getKey()));files.add(f);
        }
        index.add("files",files);
        var deps=new JsonObject();deps.addProperty("minecraft",p.version());if(!p.loader().equals("Vanilla"))deps.addProperty("fabric-loader",loader(p));index.add("dependencies",deps);
        Path tmp=Files.createTempFile(out.toAbsolutePath().getParent(),"export",".part");
        try{
            try(var zip=new ZipOutputStream(Files.newOutputStream(tmp))){
                zip.putNextEntry(new ZipEntry("modrinth.index.json"));zip.write(new GsonBuilder().setPrettyPrinting().create().toJson(index).getBytes(StandardCharsets.UTF_8));zip.closeEntry();
                for(var jar:bundled)add(zip,jar,"overrides/mods/"+jar.getFileName());
                for(String name:OVERRIDES){Path src=p.game().resolve(name);if(!Files.exists(src))continue;progress.accept("Adding "+name);
                    try(var walk=Files.walk(src)){for(var f:walk.filter(Files::isRegularFile).toList())add(zip,f,"overrides/"+p.game().relativize(f).toString().replace('\\','/'));}}
            }
            Files.move(tmp,out,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(tmp);}
        return "Exported "+p.name()+": "+files.size()+" mods linked from Modrinth"+(bundled.isEmpty()?"":", "+bundled.size()+" included in the file")+".";
    }
    private static void add(ZipOutputStream zip,Path f,String name)throws Exception{zip.putNextEntry(new ZipEntry(name));Files.copy(f,zip);zip.closeEntry();}
}
