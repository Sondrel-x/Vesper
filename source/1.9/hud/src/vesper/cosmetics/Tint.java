package vesper.cosmetics;

import java.awt.Color;

final class Tint {
    // All three components in [0,1]. Keep the last hue when sliding to grey.
    static void hsv(int rgb,float[] out){
        float hue=out[0];
        Color.RGBtoHSB(rgb>>16&255,rgb>>8&255,rgb&255,out);
        if(out[1]==0)out[0]=hue;
    }
    static int rgb(float h,float s,float v){return Color.HSBtoRGB(h,s,v)&0xffffff;}
    static int parse(String hex){
        if(hex.startsWith("#"))hex=hex.substring(1);
        return hex.matches("[0-9a-fA-F]{6}")?Integer.parseInt(hex,16):-1;
    }
    static String hex(int rgb){return "#"+Integer.toHexString(0x1000000|rgb).substring(1);}

    // Dark base, pale neighbouring trim and a split complementary accent and glow.
    static int[] palette(float hue){
        return new int[]{rgb(hue,.63f,.46f),rgb(hue+.07f,.23f,.96f),
            rgb(hue+.43f,.71f,.93f),rgb(hue+.52f,.32f,1)};
    }
}
