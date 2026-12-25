package vesper.engine;

import com.google.gson.JsonObject;
import java.util.BitSet;

// Client thread only. The shutdown report reads totals after play ends.
public final class LightScan {
    private static long chunksHandled, sectionsVisited, sectionsSkipped;
    private static boolean failed;

    private LightScan(){}

    static int next(int from,int height,BitSet data,BitSet empty){
        int a=data.nextSetBit(from);
        if(a==from)return from;
        int b=empty.nextSetBit(from);
        return Math.min(height,Math.min(a<0?height:a,b<0?height:b));
    }

    public static int advance(int from,int height,BitSet data,BitSet empty,boolean firstLayer){
        if(failed||from>=height)return from;
        try{
            int index=next(from,height,data,empty);
            if(firstLayer&&from==0)chunksHandled++;
            sectionsSkipped+=index-from;
            if(index<height)sectionsVisited++;
            return index;
        }catch(RuntimeException|LinkageError e){
            failed=true;
            ModuleGuard.fail("lightscan","light scan failed",e);
            return from;
        }
    }

    static void stop(){failed=true;}

    static Modules.State report(JsonObject entry,Modules.State state){
        entry.addProperty("chunksHandled",chunksHandled);
        entry.addProperty("sectionsVisited",sectionsVisited);
        entry.addProperty("sectionsSkipped",sectionsSkipped);
        entry.addProperty("failed",failed);
        if(failed)return new Modules.State(false,"light scan failed");
        if(chunksHandled==0)return new Modules.State(false,"awaiting light chunks");
        return state;
    }
}
