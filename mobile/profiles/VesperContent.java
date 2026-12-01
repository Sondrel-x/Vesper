package net.kdt.pojavlaunch.fragments;

import android.app.AlertDialog;
import android.content.Context;
import android.net.Uri;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.concurrent.*;
import org.apache.commons.io.IOUtils;

public final class VesperContent {
    private final File root;
    private final String name, game;
    private final WebView web;
    private final ExecutorService jobs = Executors.newSingleThreadExecutor();

    public static void open(Context c, File dir, String name, String version) {
        if (version == null || !version.matches("fabric-loader-[0-9.]+-[0-9.]+")) {
            new AlertDialog.Builder(c).setMessage("Select a Fabric game version to manage content.").setPositiveButton("OK",null).show();
            return;
        }
        new VesperContent(c, dir, name, version.substring(version.lastIndexOf('-')+1));
    }
    private VesperContent(Context c, File dir, String profile, String mc) {
        root=dir; name=profile; game=mc; web=new WebView(c);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.setWebViewClient(new WebViewClient(){
            public boolean shouldOverrideUrlLoading(WebView w,String url){return true;}
            public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return true;}
        });
        web.addJavascriptInterface(this,"Vesper");
        try(InputStream in=c.getAssets().open("vesper-content.html")){
            web.loadDataWithBaseURL("https://vesper.invalid/",IOUtils.toString(in,"UTF-8"),"text/html","UTF-8",null);
        }catch(IOException e){throw new IllegalStateException(e);}
        AlertDialog d=new AlertDialog.Builder(c).setView(web).setNegativeButton("Done",null).create();
        d.setOnDismissListener(x->{web.removeJavascriptInterface("Vesper");jobs.shutdown();web.destroy();});
        d.show();
    }
    @JavascriptInterface public void send(String json){
        if(jobs.isShutdown())return;
        jobs.execute(()->{int id=0;try{
            JSONObject m=new JSONObject(json);id=m.getInt("id");reply(id,true,handle(m));
        }catch(Exception e){reply(id,false,e.getMessage()==null?e.toString():e.getMessage());}});
    }
    private void reply(int id,boolean ok,Object value){
        JSONArray args=new JSONArray().put(id).put(ok).put(value);
        web.post(()->{if(!jobs.isShutdown())web.evaluateJavascript("window.vesperReply.apply(null,"+args+")",null);});
    }
    private Object handle(JSONObject m)throws Exception{
        String op=m.getString("action");
        if(op.equals("profile")){
            net.kdt.pojavlaunch.tasks.AsyncAssetManager.seedVesperProfile(web.getContext(),root);
            return new JSONObject().put("name",name).put("game",game);
        }
        String folder=m.getString("folder");
        if(!folder.equals("mods")&&!folder.equals("resourcepacks"))throw new IOException("Unknown content folder");
        File dir=new File(root,folder).getCanonicalFile();
        if(!root.getCanonicalFile().equals(dir.getParentFile()))throw new IOException("Invalid profile folder");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cannot open "+folder);
        String ext=folder.equals("mods")?".jar":".zip";
        if(op.equals("list")){
            JSONArray rows=new JSONArray();File[] files=dir.listFiles();if(files==null)throw new IOException("Cannot read "+folder);
            for(File f:files)if(f.isFile()&&(f.getName().endsWith(ext)||f.getName().endsWith(ext+".disabled")))rows.put(f.getName());
            return rows;
        }
        String n=m.getString("name");
        if(n.startsWith(".")||n.contains("/")||n.contains("\\")||!(n.endsWith(ext)||n.endsWith(ext+".disabled")))throw new IOException("Invalid filename");
        File target=new File(dir,n);if(!target.getCanonicalFile().equals(target))throw new IOException("Invalid file");
        String base=n.endsWith(".disabled")?n.substring(0,n.length()-9):n;
        File marker=new File(dir,base+".removed");
        if(op.equals("remove")){
            if(!target.isFile())throw new IOException("File missing");
            marker.createNewFile();
            if(!target.delete())throw new IOException("Could not remove "+n);
        }else if(op.equals("toggle")){
            File dest=new File(dir,n.equals(base)?n+".disabled":base);
            if(dest.exists()||!target.renameTo(dest))throw new IOException("Could not switch "+n);
        }else if(op.equals("install")){
            URL url=new URL(m.getString("url"));
            if(!url.getProtocol().equals("https")||!url.getHost().equals("cdn.modrinth.com")||url.getPort()!=-1||url.getUserInfo()!=null||!n.equals(base))throw new IOException("Invalid Modrinth file");
            if(target.exists())throw new IOException("Already installed");
            HttpURLConnection con=(HttpURLConnection)url.openConnection();con.setInstanceFollowRedirects(false);con.setConnectTimeout(20000);con.setReadTimeout(60000);
            File tmp=File.createTempFile("vesper-",".part",dir);
            try{
                if(con.getResponseCode()!=200)throw new IOException("Download failed: "+con.getResponseCode());
                MessageDigest hash=MessageDigest.getInstance("SHA-512");
                try(InputStream in=con.getInputStream();OutputStream out=new FileOutputStream(tmp)){
                    byte[] buf=new byte[32768];int len;while((len=in.read(buf))!=-1){hash.update(buf,0,len);out.write(buf,0,len);}
                }
                if(!new String(org.apache.commons.codec.binary.Hex.encodeHex(hash.digest())).equalsIgnoreCase(m.getString("hash")))throw new IOException("Download checksum mismatch");
                if(!tmp.renameTo(target))throw new IOException("Could not save "+n);
                marker.delete();
            }finally{con.disconnect();tmp.delete();}
        }else throw new IOException("Unknown operation");
        return true;
    }
}
