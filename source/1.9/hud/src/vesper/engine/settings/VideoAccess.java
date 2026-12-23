package vesper.engine.settings;

import java.util.List;

public final class VideoAccess {
    public static final String LABEL="Vesper Engine";
    public static final int WIDTH=96, HEIGHT=20;

    public static boolean replace(boolean supported,boolean sodiumMenu){
        return supported&&!sodiumMenu;
    }

    public record Box(int x,int y,int w,int h){
        boolean overlaps(Box other){
            return x<other.x+other.w+2&&other.x<x+w+2&&y<other.y+other.h+2&&other.y<y+h+2;
        }
    }

    public static Box placement(int width,int height,List<Box> occupied){
        for(int y=height-HEIGHT-4;y>=4;y-=2){
            for(int x=4;x+WIDTH<=width-4;x++){
                Box candidate=new Box(x,y,WIDTH,HEIGHT);
                boolean free=true;
                for(Box other:occupied)if(candidate.overlaps(other)){free=false;break;}
                if(free)return candidate;
            }
        }
        return null;
    }
}
