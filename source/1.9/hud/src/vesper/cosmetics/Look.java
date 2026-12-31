package vesper.cosmetics;

import java.util.*;

/**
 * An outfit: one piece per slot plus its customisation. The text form is what is saved and synced:
 * comma-separated tokens "id[~v2][~cRRGGBB.-.RRGGBB][~s95][~y-1][~p1][~a2][~h]" followed by the smooth
 * wardrobe options "[~f3][~g1][~x-2][~z1][~r15][~d1]" (finish, glow, sideways, forward, tilt, hidden parts).
 * Parsing is strict and clamps everything, so a malformed or hostile look can never produce an
 * invalid model, an oversized accessory or an unbounded allocation.
 */
public final class Look {
    public static final int MAX_PIECES=12, MAX_TEXT=1200;
    public static final Look EMPTY=new Look(List.of());

    /**
     * Options added with the smooth wardrobe. finish: 0 as designed, 1 matte, 2 satin, 3 metal, 4 pearl.
     * glow: 0 off, 1 soft, 2 normal, 3 bright. x and z in pixels, tilt in degrees, parts: bit n hides part n.
     */
    public record Fit(int finish,int glow,int x,int z,int tilt,int parts){
        public static final Fit DEFAULT=new Fit(0,2,0,0,0,0);
        public static final int FINISHES=5, TILT_STEP=5;
        /** Everything inside what this item allows. */
        Fit clamp(Catalog.Item item){
            int s=item.shift(),t=item.tilt();
            return new Fit(Math.clamp(finish,0,FINISHES-1),Math.clamp(glow,0,3),Math.clamp(x,-s,s),Math.clamp(z,-s,s),
                Math.clamp(tilt,-t,t),parts&((1<<item.parts().size())-1));
        }
    }

    public record Piece(Catalog.Item item,int variant,int[] custom,int scale,int offset,int pose,int anim,boolean hidden,Fit fit){
        /** Final base colour per channel: custom colour, else the variant's, else the item default. */
        public int[] colors(){
            int[] base=variant>=0&&variant<item.variants().size()?item.variants().get(variant).colors():item.colors();
            int[] out=base.clone();
            for(int i=0;i<4;i++)if(custom[i]>=0)out[i]=custom[i];
            return out;
        }
        /** The animal and its skin: the style's own, else the item's. */
        public String extra(){
            String own=variant>=0&&variant<item.variants().size()?item.variants().get(variant).extra():"";
            return own.isEmpty()?item.extra():own;
        }
        public Piece with(int variant,int[] custom,int scale,int offset,int pose,int anim,boolean hidden){
            return new Piece(item,variant,custom,scale,offset,pose,anim,hidden,fit);
        }
        public Piece with(Fit fit){return new Piece(item,variant,custom,scale,offset,pose,anim,hidden,fit.clamp(item));}
        public static Piece of(Catalog.Item item){return new Piece(item,-1,new int[]{-1,-1,-1,-1},100,0,0,1,false,Fit.DEFAULT);}
        public String token(){
            var b=new StringBuilder(basic());
            if(fit.finish!=0)b.append("~f").append(fit.finish);
            if(fit.glow!=2)b.append("~g").append(fit.glow);
            if(fit.x!=0)b.append("~x").append(fit.x);
            if(fit.z!=0)b.append("~z").append(fit.z);
            if(fit.tilt!=0)b.append("~r").append(fit.tilt);
            if(fit.parts!=0)b.append("~d").append(fit.parts);
            return b.toString();
        }
        /** Only the options Vesper 2.2 and its wardrobe service accept. */
        String basic(){
            var b=new StringBuilder(item.id());
            if(variant>=0)b.append("~v").append(variant);
            if(custom[0]>=0||custom[1]>=0||custom[2]>=0||custom[3]>=0){
                b.append("~c");
                for(int i=0;i<4;i++){if(i>0)b.append('.');b.append(custom[i]<0?"-":String.format("%06x",custom[i]));}
            }
            if(scale!=100)b.append("~s").append(scale);
            if(offset!=0)b.append("~y").append(offset);
            if(pose!=0)b.append("~p").append(pose);
            if(anim!=1)b.append("~a").append(anim);
            if(hidden)b.append("~h");
            return b.toString();
        }
    }

    public final List<Piece> pieces;
    private final String text;
    private Look(List<Piece> pieces){
        this.pieces=List.copyOf(pieces);
        var b=new StringJoiner(",");for(var p:this.pieces)b.add(p.token());
        text=b.toString();
    }

    public boolean isEmpty(){return pieces.isEmpty();}
    public Piece in(String slot){for(var p:pieces)if(p.item().slot().equals(slot))return p;return null;}
    public boolean wears(String id){for(var p:pieces)if(p.item().id().equals(id))return true;return false;}
    @Override public String toString(){return text;}
    @Override public boolean equals(Object o){return o instanceof Look l&&l.text.equals(text);}
    @Override public int hashCode(){return text.hashCode();}

    public static Look of(List<Piece> pieces){return new Look(resolve(pieces));}

    /** Put on (or swap in) a piece; conflicting pieces come off. */
    public Look with(Piece piece){
        var out=new ArrayList<Piece>();
        for(var p:pieces){
            if(p.item().slot().equals(piece.item().slot()))continue;
            if(conflicts(p.item(),piece.item()))continue;
            out.add(p);
        }
        out.add(piece);
        return new Look(resolve(out));
    }
    public Look without(String slot){
        var out=new ArrayList<Piece>();for(var p:pieces)if(!p.item().slot().equals(slot))out.add(p);return new Look(out);
    }
    public Look replace(Piece piece){
        var out=new ArrayList<Piece>();for(var p:pieces)out.add(p.item().slot().equals(piece.item().slot())?piece:p);return new Look(out);
    }

    static boolean conflicts(Catalog.Item a,Catalog.Item b){
        return a.conflicts().contains(b.slot())||b.conflicts().contains(a.slot());
    }
    private static List<Piece> resolve(List<Piece> in){
        var out=new ArrayList<Piece>();var slots=new HashSet<String>();
        for(var p:in){
            if(!slots.add(p.item().slot()))continue;
            boolean clash=false;for(var o:out)clash|=conflicts(o.item(),p.item());
            if(clash){slots.remove(p.item().slot());continue;}
            out.add(p);
            if(out.size()>=MAX_PIECES)break;
        }
        // Stable slot order so equal outfits compare and sync identically.
        var order=Catalog.get().slots;
        out.sort(Comparator.comparingInt(p->{for(int i=0;i<order.size();i++)if(order.get(i).id().equals(p.item().slot()))return i;return order.size();}));
        return out;
    }

    /** Parse saved or synced text. Unknown ids and malformed options are dropped. owner: account UUID or null. */
    public static Look parse(String text,String owner){
        if(text==null||text.isEmpty()||text.length()>MAX_TEXT||text.equals("badge"))return EMPTY;
        var cat=Catalog.get();
        var out=new ArrayList<Piece>();
        for(String token:text.split(",",MAX_PIECES+1)){
            if(out.size()>=MAX_PIECES)break;
            var parts=token.split("~");
            var item=cat.byId.get(parts[0]);
            if(item==null)continue;
            if(!item.owner().isEmpty()&&(owner==null||!CapeAccess.allows(item.id(),owner)))continue;
            int variant=-1,scale=100,offset=0,pose=0,anim=1,finish=0,glow=2,x=0,z=0,tilt=0,hide=0;boolean hidden=false;int[] custom={-1,-1,-1,-1};
            for(int i=1;i<parts.length;i++){
                String s=parts[i];
                if(s.isEmpty())continue;
                try{
                    switch(s.charAt(0)){
                        case 'v' -> {int v=Integer.parseInt(s.substring(1));if(v>=0&&v<item.variants().size())variant=v;}
                        case 'c' -> {
                            var hex=s.substring(1).split("\\.",-1);
                            if(hex.length<=4)for(int k=0;k<hex.length;k++)
                                if(hex[k].matches("[0-9a-f]{6}")&&item.channels()[k])custom[k]=Integer.parseInt(hex[k],16);
                        }
                        case 's' -> scale=Math.clamp(Integer.parseInt(s.substring(1)),item.minScale(),item.maxScale());
                        case 'y' -> offset=Math.clamp(Integer.parseInt(s.substring(1)),-item.offset(),item.offset());
                        case 'p' -> {int p=Integer.parseInt(s.substring(1));if(p>=0&&p<Math.max(1,item.poses().size()))pose=p;}
                        case 'a' -> anim=Math.clamp(Integer.parseInt(s.substring(1)),0,2);
                        case 'h' -> hidden=s.length()==1;
                        case 'f' -> finish=Integer.parseInt(s.substring(1));
                        case 'g' -> glow=Integer.parseInt(s.substring(1));
                        case 'x' -> x=Integer.parseInt(s.substring(1));
                        case 'z' -> z=Integer.parseInt(s.substring(1));
                        case 'r' -> tilt=Integer.parseInt(s.substring(1));
                        case 'd' -> hide=Integer.parseInt(s.substring(1));
                        default -> {}
                    }
                }catch(NumberFormatException ignored){}
            }
            out.add(new Piece(item,variant,custom,scale,offset,pose,anim,hidden,new Fit(finish,glow,x,z,tilt,hide).clamp(item)));
        }
        return new Look(resolve(out));
    }

    /** Map an outfit from Vesper 2.1 and earlier (one id per old group) to the new catalog. */
    public static Look legacy(String style,String owner){
        if(style==null||style.isEmpty()||style.equals("badge"))return EMPTY;
        var cat=Catalog.get();var out=new ArrayList<Piece>();
        for(String id:style.split(",")){
            var item=cat.byId.containsKey(id)?cat.byId.get(id):cat.byLegacy.get(id);
            if(item==null)continue;
            if(!item.owner().isEmpty()&&(owner==null||!CapeAccess.allows(item.id(),owner)))continue;
            out.add(Piece.of(item));
        }
        return new Look(resolve(out));
    }

    /** The outfit without the smooth wardrobe options, for the 2.2 wardrobe service and 2.2 clients. */
    public String basic(){
        var b=new StringJoiner(",");for(var p:pieces)b.add(p.basic());return b.toString();
    }

    /** The closest outfit an older Vesper client or the older wardrobe service understands. */
    public String wire(){
        var ids=new ArrayList<String>();
        for(var p:pieces)if(!p.hidden()&&!p.item().wire().isEmpty())ids.add(p.item().wire());
        return ids.isEmpty()?"badge":String.join(",",ids);
    }
}
