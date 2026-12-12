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
    static CompletableFuture<Map<UUID,String>> sync(URI service, UUID id, String name, String access,
                                                      String style, List<String> roster) {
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
                var found=new HashMap<UUID,String>();
                for(int start=0;start<Math.max(1,roster.size());start+=160){
                    var batch=roster.subList(start, Math.min(start+160,roster.size()));
                    JsonObject request=new JsonObject();request.addProperty("style",Closet.legacy(style));
                    String wing=Closet.slot(style,"Wings");
                    boolean newWing=wing.matches("v1(2[0-9]|3[0-2])");
                    String compatibleOutfit=style;
                    if(newWing){
                        compatibleOutfit=String.join(",",Arrays.stream(style.split(",")).filter(item->!item.equals(wing)).toList());
                        if(compatibleOutfit.isEmpty()) compatibleOutfit="badge";
                    }
                    request.addProperty("outfit",compatibleOutfit);request.addProperty("catalog",2);
                    request.addProperty("wingCollection",true);
                    if(newWing) request.addProperty("extraWing",wing);
                    JsonArray players=new JsonArray();batch.forEach(players::add);request.add("players",players);
                    var data=post(service.resolve("/sync"),request,token).getAsJsonObject("players");
                    for(String raw:batch) if(data.has(raw)) {
                        String value=data.get(raw).getAsString();
                        if(!Closet.valid(value))value="badge";
                        found.put(UUID.fromString(raw.substring(0,8)+"-"+raw.substring(8,12)+"-"+
                            raw.substring(12,16)+"-"+raw.substring(16,20)+"-"+raw.substring(20)),value);
                    }
                }
                return Map.copyOf(found);
            } catch(Exception ex) {throw new CompletionException(ex);}
        }, worker);
    }
}
