package vesper.engine;

import java.util.BitSet;

public final class LightScanCheck {
    private static void compare(int height,BitSet data,BitSet empty){
        int actual=LightScan.next(0,height,data,empty);
        for(int i=0;i<height;i++){
            if(!data.get(i)&&!empty.get(i))continue;
            if(actual!=i)throw new AssertionError(actual+" != "+i);
            actual=LightScan.next(actual+1,height,data,empty);
        }
        if(actual!=height)throw new AssertionError("past lighting height");
    }

    static boolean run(){
        for(int a=0;a<64;a++)for(int b=0;b<64;b++)
            compare(6,BitSet.valueOf(new long[]{a}),BitSet.valueOf(new long[]{b}));
        for(int height:new int[]{0,26,64,130}){
            BitSet data=new BitSet(),empty=new BitSet();
            data.set(1); data.set(64); empty.set(63); empty.set(height);
            compare(height,data,empty);
            data.set(0,height);
            compare(height,data,empty);
            empty.set(0,height);
            compare(height,new BitSet(),empty);
        }
        return true;
    }

    public static void main(String[] args){run();}
}
