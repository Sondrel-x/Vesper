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
    public interface Picker { void open(VesperContent manager); }
    private final Picker pickFiles;
    private int importRequest;
    private String importFolder;
    private final String name, game;
    private final WebView web;
    private final ExecutorService jobs = Executors.newSingleThreadExecutor();

    public static void open(Context c, File dir, String name, String version, Picker picker) {
        if (version == null || !version.matches("fabric-loader-[0-9.]+-[0-9.]+")) {
            new AlertDialog.Builder(c).setMessage("Select a Fabric game version to manage content.").setPositiveButton("OK",null).show();
            return;
        }
        new VesperContent(c, dir, name, version.substring(version.lastIndexOf('-')+1),picker);
    }
    private VesperContent(Context c, File dir, String profile, String mc, Picker picker) {
        pickFiles=picker; root=dir; name=profile==null||profile.trim().isEmpty()?"Profile":profile; game=mc; web=new WebView(c);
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
        // AlertDialog treats a WebView as non-editable and may set ALT_FOCUSABLE_IM,
        // preventing the keyboard from reaching HTML text fields. Use a regular
        // focusable dialog with an explicit resize policy instead.
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        android.app.Dialog d=new android.app.Dialog(c,android.R.style.Theme_Material_NoActionBar);
        android.widget.LinearLayout screen=new android.widget.LinearLayout(c);
        screen.setOrientation(android.widget.LinearLayout.VERTICAL);
        screen.setBackgroundColor(0xFF0F191D);
        android.widget.Button close=new android.widget.Button(c);
        close.setText("Done");
        close.setAllCaps(false);
        close.setTextColor(0xFF85E8C4);
        close.setOnClickListener(v->d.dismiss());
        screen.addView(close,new android.widget.LinearLayout.LayoutParams(-1,-2));
        screen.addView(web,new android.widget.LinearLayout.LayoutParams(-1,0,1f));
        d.setContentView(screen);
        d.setOnDismissListener(x->{web.removeJavascriptInterface("Vesper");jobs.shutdown();web.destroy();});
        d.show();
        android.view.Window window=d.getWindow();
        if(window!=null){
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                    | android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            window.setStatusBarColor(0xFF0F191D);
            window.setNavigationBarColor(0xFF0F191D);
            window.setLayout(-1,-1);
        }
        web.requestFocus();
    }
    @JavascriptInterface public void send(String json){
        if(jobs.isShutdown())return;
        jobs.execute(()->{int id=0;try{
            JSONObject m=new JSONObject(json);id=m.getInt("id");
            if("import".equals(m.getString("action"))){
                importFolder=m.getString("folder");
                if(!importFolder.equals("mods")&&!importFolder.equals("resourcepacks"))throw new IOException("Invalid folder");
                importRequest=id;web.post(()->pickFiles.open(this));return;
            }
            reply(id,true,handle(m));
        }catch(Exception e){reply(id,false,e.getMessage()==null?e.toString():e.getMessage());}});
    }
    private void reply(int id,boolean ok,Object value){
        JSONArray args=new JSONArray().put(id).put(ok).put(value);
        web.post(()->{if(!jobs.isShutdown())web.evaluateJavascript("window.vesperReply.apply(null,"+args+")",null);});
    }
    public void picked(java.util.List<Uri> uris){
        if(jobs.isShutdown())return;
        jobs.execute(()->{try{
            File dir=new File(root,importFolder).getCanonicalFile();
            if(!dir.getParentFile().equals(root.getCanonicalFile()))throw new IOException("Invalid content folder");
            if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cannot create folder");
            String ext=importFolder.equals("mods")?".jar":".zip";
            android.content.ContentResolver resolver=web.getContext().getContentResolver();
            for(Uri uri:uris){
                String n=null;
                try(android.database.Cursor c=resolver.query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
                    if(c!=null&&c.moveToFirst())n=c.getString(0);
                }
                if(n==null||n.startsWith(".")||!new File(n).getName().equals(n)||!n.endsWith(ext))throw new IOException("Choose a "+ext+" file");
                File target=new File(dir,n);
                if(target.exists()||new File(dir,n+".disabled").exists())throw new IOException(n+" is already installed");
                File tmp=File.createTempFile("import-",".part",dir);
                try{
                    try(InputStream in=resolver.openInputStream(uri);OutputStream out=new FileOutputStream(tmp)){IOUtils.copy(in,out);}
                    try(java.util.zip.ZipFile archive=new java.util.zip.ZipFile(tmp)){
                        String metadata=importFolder.equals("mods")?"fabric.mod.json":"pack.mcmeta";
                        if(archive.getEntry(metadata)==null)throw new IOException(n+" is missing "+metadata);
                    }
                    if(!tmp.renameTo(target))throw new IOException("Could not save "+n);
                    new File(dir,n+".removed").delete();
                }finally{tmp.delete();}
            }
            reply(importRequest,true,true);
        }catch(Exception e){reply(importRequest,false,e.toString());}});
    }
    private Object handle(JSONObject m)throws Exception{
        String op=m.getString("action");
        android.content.SharedPreferences appearance=web.getContext().getSharedPreferences("vesperTheme",0);
        if(op.equals("theme")){
            String palette=m.getString("palette");
            if(!palette.matches("#[0-9a-fA-F]{6}(,#[0-9a-fA-F]{6}){4}"))throw new IOException("Invalid colors");
            appearance.edit().putString("palette",palette).apply();
            return true;
        }
        if(op.equals("profile")){
            if("1.21.11".equals(game))net.kdt.pojavlaunch.tasks.AsyncAssetManager.seedVesperProfile(web.getContext(),root);
            return new JSONObject().put("name",name).put("game",game).put("palette",appearance.getString("palette",""));
        }
        String folder=m.getString("folder");
        if(!folder.equals("mods")&&!folder.equals("resourcepacks"))throw new IOException("Unknown content folder");
        File dir=new File(root,folder).getCanonicalFile();
        if(!root.getCanonicalFile().equals(dir.getParentFile()))throw new IOException("Invalid profile folder");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cannot open "+folder);
        String ext=folder.equals("mods")?".jar":".zip";
        File library=new File(root.getCanonicalFile(),"vesper-library");
        if(op.equals("builtins")){
            JSONObject result=new JSONObject();
            if(!library.isDirectory())return result;
            java.util.Properties catalog=new java.util.Properties(), deps=new java.util.Properties();
            try(InputStream f=new FileInputStream(new File(library,"catalog.properties"))){catalog.load(f);}
            try(InputStream f=new FileInputStream(new File(library,"dependencies.properties"))){deps.load(f);}
            for(String slug:catalog.stringPropertyNames())result.put(slug,new JSONObject()
                    .put("file",catalog.getProperty(slug)).put("deps",deps.getProperty(slug,"")));
            return result;
        }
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
        if(op.equals("enableBundled")){
            File src=new File(library,n);
            if(!folder.equals("mods")||!n.endsWith(".jar")||!src.getCanonicalFile().equals(src)||!src.isFile()||target.exists())throw new IOException("Invalid bundled mod");
            File tmp=File.createTempFile("vesper-",".part",dir);
            try{org.apache.commons.io.FileUtils.copyFile(src,tmp);if(!tmp.renameTo(target))throw new IOException("Unable to enable "+n);}finally{tmp.delete();}
            marker.delete();
        }else if(op.equals("remove")){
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
