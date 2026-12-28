package vesper.play;
record SettingsCanvas(int x,int y,int width,int height,int virtualWidth,int virtualHeight,float scale){
    static SettingsCanvas fit(int x,int y,int w,int h){
        w=Math.max(1,w);h=Math.max(1,h);
        float s=Math.min(1f,Math.min(w/360f,h/224f));
        return new SettingsCanvas(x,y,w,h,Math.max(360,(int)(w/s)),Math.max(224,(int)(h/s)),s);
    }
    boolean contains(double a,double b){return a>=x&&a<x+width&&b>=y&&b<y+height;}
    double localX(double a){return (a-x)/scale;}
    double localY(double b){return (b-y)/scale;}
}
