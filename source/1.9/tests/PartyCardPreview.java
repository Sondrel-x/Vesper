import com.google.gson.JsonObject;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.URI;
import java.nio.file.*;
import javax.imageio.ImageIO;
import javax.swing.*;

/**
 * Development preview (not a CI test): renders the real Home page with the Friends & party card filled from the local
 * test service, to <out.png>. Everything runs in a temporary home folder; no real account or launcher data is used.
 *   HEADLESS=false TEST_ARGS=C:/tmp/home.png tools/test-launcher.sh PartyCardPreview
 */
class PartyCardPreview {
    static String id(String name)throws Exception{
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("MD5").digest(name.toLowerCase(java.util.Locale.ROOT).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
    static Party client(URI service,String name)throws Exception{
        var http=new Party.Http(service);
        var session=new Accounts.Session(name,id(name),"token-"+name,"app","",false);
        Party.Transport t=new Party.Transport(){
            public JsonObject post(String path,JsonObject body,String bearer)throws IOException{return http.post(path,body,bearer);}
            public void mojangJoin(String accessToken,String uuid,String serverId){}
        };
        return new Party(Files.createTempDirectory("party-"+name),t,()->session);
    }
    public static void main(String[] args)throws Exception{
        Path home=Files.createTempDirectory("vesper-preview-home");
        System.setProperty("user.home",home.toString());
        var node=new ProcessBuilder("node","tests/party-harness.mjs").redirectErrorStream(true).start();
        try{
            String line=new BufferedReader(new InputStreamReader(node.getInputStream())).readLine();
            var service=URI.create("http://127.0.0.1:"+line.substring(5).trim());
            System.setProperty("vesper.party.service",service.toString());
            var bob=client(service,"Bob");var carol=client(service,"Carol");var dave=client(service,"Dave");
            var app=new Vesper[1];
            SwingUtilities.invokeAndWait(()->{try{app[0]=new Vesper(new Engine(home.resolve(".vesper-client")));}catch(Exception ex){throw new RuntimeException(ex);}});
            var a=app[0];
            Files.createDirectories(a.accounts.base);Files.write(a.accounts.vault(),new byte[]{0}); // "signed in" for the card
            var me=client(service,"Alice");PartyCard.clients.put(a.accounts.base,me);
            String A=id("Alice"),B=id("Bob"),C=id("Carol");
            for(var p:java.util.List.of(me,bob,carol,dave))p.presence("online",null,false,"windows");
            me.request(B,"Bob");bob.presence("online",null,false,"windows");bob.respond(A,"Alice",true);
            me.request(C,"Carol");carol.presence("online",null,false,"windows");carol.respond(A,"Alice",true);
            dave.request(A,"Dave");
            me.presence("online",null,false,"windows");
            bob.create();bob.presence("in-game","play.example.net",false,"windows");
            me.presence("online",null,false,"windows");bob.invite(A);
            var snap=me.presence("online",null,false,"windows");me.answer(snap.invites().get(0).party(),true);
            bob.presence("in-game","play.example.net",false,"windows");carol.presence("idle",null,false,"windows");
            me.presence("online",null,false,"windows");
            Thread.sleep(1500);
            SwingUtilities.invokeAndWait(()->{
                for(Window w:Window.getWindows())if(w!=a&&w.isShowing())w.dispose();
                a.studio.page="Play";a.safe(a::refresh);a.setSize(1400,820);a.setVisible(true);
            });
            Thread.sleep(2500);
            SwingUtilities.invokeAndWait(()->{
                for(Window w:Window.getWindows())if(w!=a&&w.isShowing())w.dispose();
                var c=a.getContentPane();var img=new BufferedImage(c.getWidth(),c.getHeight(),BufferedImage.TYPE_INT_RGB);
                var g=img.createGraphics();c.printAll(g);g.dispose();
                try{ImageIO.write(img,"png",new File(args[0]));}catch(IOException ex){throw new UncheckedIOException(ex);}
            });
            System.out.println("Preview written to "+args[0]);
        }finally{node.destroy();}
        System.exit(0);
    }
}
