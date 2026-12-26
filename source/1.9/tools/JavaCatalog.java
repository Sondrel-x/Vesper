import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import static java.nio.charset.StandardCharsets.*;

/** Offline inventory. Class references alone do not imply an unconditional dependency. */
public class JavaCatalog {
    static void inspect(String name,byte[] bytes)throws IOException{
        int major=0;
        boolean foreign=false;
        String java="undeclared";
        try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes))){
            for(ZipEntry entry;(entry=zip.getNextEntry())!=null;){
                String path=entry.getName();
                if(path.equals("fabric.mod.json")){
                    var mod=JsonParser.parseString(new String(zip.readAllBytes(),UTF_8)).getAsJsonObject();
                    var deps=mod.getAsJsonObject("depends");
                    if(deps!=null&&deps.has("java"))java=deps.get("java").toString();
                }else if(path.endsWith(".jar")){
                    inspect(name+"/"+path,zip.readAllBytes());
                }else if(path.endsWith(".class")&&!path.startsWith("META-INF/versions/")){
                    byte[] data=zip.readAllBytes();
                    major=Math.max(major,((data[6]&255)<<8)|(data[7]&255));
                    foreign|=new String(data,ISO_8859_1).contains("java/lang/foreign/");
                }
            }
        }
        if(!name.contains("/")||major>65||foreign||java.matches(".*2[2-9].*"))
            System.out.println(name+" java="+java+" class="+major+" FFM="+foreign);
    }

    public static void main(String[] args)throws Exception{
        int checked=0,missing=0;
        for(String line:Files.readAllLines(Path.of(args[0]))){
            if(line.isBlank()||line.toLowerCase(Locale.ROOT).matches(".*(polydium|hotwire|essential).*"))continue;
            var row=line.split("\t");
            Path jar=Path.of(args[1],row[3]);
            if(!Files.isRegularFile(jar)){System.out.println("Missing "+row[1]);missing++;continue;}
            byte[] bytes=Files.readAllBytes(jar);
            if(!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-512").digest(bytes)).equals(row[4]))
                throw new IOException("Wrong catalog hash for "+row[1]);
            inspect(row[0]+":"+row[1],bytes);
            checked++;
        }
        System.out.println("Verified "+checked+", missing "+missing);
    }
}
