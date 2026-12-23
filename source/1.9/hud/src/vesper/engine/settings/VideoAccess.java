package vesper.engine.settings;

import java.util.List;

public final class VideoAccess {
    public static boolean sodiumMenu(){
        return VideoAccess.class.getClassLoader().getResource(
                "net/caffeinemc/mods/sodium/client/gui/VideoSettingsScreen.class")!=null;
    }

    public static boolean replace(boolean supported,boolean sodiumMenu){
        return supported&&!sodiumMenu;
    }

    public record Box(int x,int y,int w,int h){
        boolean overlaps(Box other){
            return x<other.x+other.w+2&&other.x<x+w+2&&y<other.y+other.h+2&&other.y<y+h+2;
        }
    }

    public static Box placement(int width,int height,List<Box> occupied){
        for(int y=height-24;y>=4;y-=2){
            for(int x:new int[]{4,width-100}){
                Box candidate=new Box(x,y,96,20);
                if(x>=4&&x+96<=width-4&&occupied.stream().noneMatch(candidate::overlaps))return candidate;
            }
        }
        return null;
    }
}
