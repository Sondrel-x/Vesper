package vesper.cosmetics;

import com.google.gson.*;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

final class Presence {
    private static final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        var thread = new Thread(r,"Vesper cosmetics sync"); thread.setDaemon(true); return thread;
    });
    // Only the worker accesses the service token. The Minecraft credential is sent exclusively to Mojang.
    private static String token;
    private static JsonObject post(URI uri, JsonObject data, String bearer) throws Exception {
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(uri.getPath().equals("/challenge") ? 65 : 12))
            .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(data.toString()));
        if (bearer != null) request.header("Authorization","Bearer "+bearer);
        var result = http.send(request.build(),HttpResponse.BodyHandlers.ofString());
        if (result.statusCode() / 100 != 2) {
            if (result.statusCode()==401) token=null;
            throw new IOException("HTTP "+result.statusCode());
        }
        return result.body().isBlank() ? new JsonObject() : JsonParser.parseString(result.body()).getAsJsonObject();
    }
    static void leave(URI service) {
        worker.execute(()->{
            String old=token; token=null;
            if (service!=null && old!=null) try {post(service.resolve("/leave"),new JsonObject(),old);} catch(Exception ignored) {}
        });
    }
    /** True once the service has answered with full outfits (wardrobe service 2.2 or later). */
    static volatile boolean extended;
    /** Emote ids of other Vesper players from the last sync (needs the 2.2 wardrobe service). */
    static volatile Map<UUID,String> emotes=Map.of();
    // Vesper 2.1 and earlier only know these ids in "style"; "outfit" may also carry the v-ids.
    private static final Set<String> ORIGINAL=Set.of("slwi_rose","nug_hoard","rtg_crossroads","sondrel_void","sin_greed",
        "sin_wrath","sin_envy","sin_pride","sin_lust","sin_gluttony","sin_sloth","twilight","tide","solstice","rose",
        "midnight","summit","luna","koi","prism","jay","aurora","ember","corona","binary","frost","petal","comet","wisp");

    static CompletableFuture<Map<UUID,Look>> sync(URI service, UUID id, String name, String access,
                                                    Look look, List<String> roster) {
        return CompletableFuture.supplyAsync(()->{
            try {
                if(token==null) {
                    String nonce=post(service.resolve("/challenge"),new JsonObject(),null).get("nonce").getAsString();
                    if(!nonce.matches("[a-f0-9]{40}")) throw new IOException("Invalid challenge");
                    JsonObject join=new JsonObject();
                    join.addProperty("accessToken",access);join.addProperty("selectedProfile",id.toString().replace("-",""));
                    join.addProperty("serverId",nonce);
                    post(URI.create("https://sessionserver.mojang.com/session/minecraft/join"),join,null);
                    JsonObject proof=new JsonObject();proof.addProperty("name",name);proof.addProperty("nonce",nonce);
                    token=post(service.resolve("/verify"),proof,null).get("token").getAsString();
                }
                // Legacy fields keep 2.1 clients and the 2.1 service working; 2.2 reads only "look".
                String outfit=look.wire();
                String style=String.join(",",Arrays.stream(outfit.split(",")).filter(ORIGINAL::contains).toList());
                if(style.isEmpty())style="badge";
                String wing=Arrays.stream(outfit.split(",")).filter(i->i.matches("v1(2[0-9]|3[0-2])")).findFirst().orElse(null);
                if(wing!=null){
                    final String w=wing;
                    outfit=String.join(",",Arrays.stream(outfit.split(",")).filter(i->!i.equals(w)).toList());
                    if(outfit.isEmpty())outfit="badge";
                }
                var found=new HashMap<UUID,Look>();
                var moves=new HashMap<UUID,String>();
                boolean full=false;
                String basic=look.basic();
                for(int start=0;start<Math.max(1,roster.size());start+=160){
                    var batch=roster.subList(start, Math.min(start+160,roster.size()));
                    JsonObject request=new JsonObject();
                    request.addProperty("style",style);request.addProperty("outfit",outfit);request.addProperty("catalog",2);
                    request.addProperty("wingCollection",true);
                    if(wing!=null) request.addProperty("extraWing",wing);
                    request.addProperty("look",basic);
                    request.addProperty("look2",look.toString());
                    request.addProperty("emote",Emotes.wire());
                    JsonArray players=new JsonArray();batch.forEach(players::add);request.add("players",players);
                    var data=post(service.resolve("/sync"),request,token);
                    var legacy=data.getAsJsonObject("players");
                    var looks=data.has("looks")&&data.get("looks").isJsonObject()?data.getAsJsonObject("looks"):null;
                    var looks2=data.has("looks2")&&data.get("looks2").isJsonObject()?data.getAsJsonObject("looks2"):null;
                    full|=looks!=null||looks2!=null;
                    if(data.has("emotes")&&data.get("emotes").isJsonObject())
                        for(var e:data.getAsJsonObject("emotes").entrySet()){
                            String raw=e.getKey();
                            if(!raw.matches("[0-9a-f]{32}")||!e.getValue().isJsonPrimitive())continue;
                            String emote=e.getValue().getAsString();
                            if(!emote.matches("[a-z_]{1,24}"))continue;
                            moves.put(UUID.fromString(raw.substring(0,8)+"-"+raw.substring(8,12)+"-"+
                                raw.substring(12,16)+"-"+raw.substring(16,20)+"-"+raw.substring(20)),emote);
                        }
                    for(String raw:batch){
                        var entries=looks2!=null&&looks2.has(raw)&&looks2.get(raw).isJsonPrimitive()?looks2:looks;
                        if(!legacy.has(raw)&&(entries==null||!entries.has(raw)))continue;
                        UUID player=UUID.fromString(raw.substring(0,8)+"-"+raw.substring(8,12)+"-"+
                            raw.substring(12,16)+"-"+raw.substring(16,20)+"-"+raw.substring(20));
                        Look value=null;
                        if(entries!=null&&entries.has(raw)&&entries.get(raw).isJsonPrimitive())
                            value=Look.parse(entries.get(raw).getAsString(),raw);
                        if(value==null&&legacy.has(raw)&&legacy.get(raw).isJsonPrimitive())
                            value=Look.legacy(legacy.get(raw).getAsString(),raw);
                        found.put(player,value==null?Look.EMPTY:value);
                    }
                }
                extended=full;
                emotes=Map.copyOf(moves);
                return Map.copyOf(found);
            } catch(Exception ex) {throw new CompletionException(ex);}
        }, worker);
    }
}
