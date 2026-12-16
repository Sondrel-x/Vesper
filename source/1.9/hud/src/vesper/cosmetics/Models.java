package vesper.cosmetics;

import java.util.*;
import java.util.concurrent.*;

/** Lazy, asynchronous model loading. A piece appears once its model is read; nothing blocks a frame. */
final class Models {
    private static final Map<String,VcmModel> loaded=new ConcurrentHashMap<>();
    private static final Set<String> pending=ConcurrentHashMap.newKeySet();
    private static final Set<String> failed=ConcurrentHashMap.newKeySet();
    private static final ExecutorService loader=Executors.newSingleThreadExecutor(r->{
        var t=new Thread(r,"Vesper cosmetic loader");t.setDaemon(true);t.setPriority(Thread.MIN_PRIORITY);return t;});
    private Models(){}

    static VcmModel get(String key){
        var model=loaded.get(key);
        if(model!=null||failed.contains(key))return model;
        if(pending.add(key))loader.execute(()->{
            try(var in=Models.class.getResourceAsStream("/assets/vesper/cosmetics/models/"+key+".vcm")){
                if(in==null)throw new java.io.FileNotFoundException(key);
                loaded.put(key,new VcmModel(key,in));
            }catch(Exception e){failed.add(key);System.err.println("[Vesper] cosmetic model "+key+": "+e);}
            finally{pending.remove(key);}
        });
        return null;
    }

    /** Load synchronously (wardrobe thumbnails and tests). */
    static VcmModel now(String key){
        var m=get(key);
        for(int i=0;m==null&&i<200&&!failed.contains(key);i++){
            try{Thread.sleep(2);}catch(InterruptedException e){break;}
            m=loaded.get(key);
        }
        return m;
    }
}
