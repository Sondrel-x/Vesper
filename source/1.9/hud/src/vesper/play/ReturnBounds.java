package vesper.play;
import java.util.List;
import vesper.play.PlayLayout.Box;

public final class ReturnBounds {
    public static final int WIDTH=100, HEIGHT=20, EDGE=8, GAP=4;
    private ReturnBounds(){}
    // Keep the top edge if possible. Jump past the blocking widget instead of stepping pixel by pixel.
    public static Box place(int width,int height,List<Box> occupied){
        int right=width-EDGE-WIDTH;
        for(int y=EDGE;y+HEIGHT<=height-EDGE;){
            int next=height;
            for(int x=right;x>=EDGE;){
                int left=x;
                for(Box b:occupied){
                    if(b.w()<=0||b.h()<=0||b.bottom()+GAP<=y||b.y()>=y+HEIGHT+GAP)continue;
                    next=Math.min(next,b.bottom()+GAP);
                    if(b.right()+GAP>x&&b.x()<x+WIDTH+GAP)left=Math.min(left,b.x()-GAP-WIDTH);
                }
                if(left==x)return new Box(x,y,WIDTH,HEIGHT);
                x=left;
            }
            y=next;
        }
        return null;
    }
}
