package vesper.cosmetics;

/** Distances in Minecraft model pixels, measured up from the head or shoulder pivot. */
final class WardrobeFit {
    static float crown(boolean helmet){ return helmet?9:8; }
    static float headLift(float bottom,float contact,boolean helmet){return crown(helmet)+.02f-(helmet?bottom:contact);}
    static float shoulder(boolean chest){ return chest?1:0; }
    static float haloLift(float bottom,float headTop,float petHeight,boolean helmet){
        float top=Math.max(crown(helmet)+petHeight,headTop);
        return Math.max(helmet?1:0,top+1.25f-bottom);
    }
}
