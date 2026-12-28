package vesper.play;
record PauseBounds(int x,int y,int width,int rail,int railWidth,int modelWidth){
 static PauseBounds fit(int w,int h){
    int rw=w>=420?116:88;
    int cw=Math.min(204,w-rw-30);
    int x=Math.min((w-cw)/2,w-10-rw-10-cw);
    return new PauseBounds(x,Math.max(32,(h-124)/2),cw,Math.min(w-rw-10,x+cw+Math.max(10,(w-cw)/5)),rw,Math.max(0,x-18));
 }
}
