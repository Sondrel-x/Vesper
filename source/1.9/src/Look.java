import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.WeakHashMap;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/**
 * Shared drawing for the launcher. Built-in themes set a palette here; the
 * Custom theme (CustomTheme.active) still overrides every surface it styles.
 */
final class Look {
    // Neutral defaults; palette() retints them for the selected built-in theme.
    static Color base=new Color(11,21,24), surface=new Color(20,33,36), edge=new Color(38,56,58);
    static Color accent=new Color(115,229,194);
    static final int RADIUS=16;
    static final Image[] scenes = images();
    private static Image[] images() {
        String[] names = {"court","pier","rail"};
        Image[] result = new Image[names.length];
        for (int i=0;i<names.length;i++) result[i]=new ImageIcon(Look.class.getResource("/"+names[i]+".jpg")).getImage();
        return result;
    }

    /** Background bases for each built-in theme, indexed like Studio.titles. */
    static void palette(int theme,Color accentColor){
        accent=accentColor;
        base=switch(theme){
            case 0 -> new Color(11,21,24);   // Tide
            case 1 -> new Color(21,16,13);   // Solstice
            case 2 -> new Color(11,14,24);   // Ion
            default -> new Color(13,16,20);
        };
        // One hue throughout: cards are the base lifted a little toward the accent,
        // edges a little more. Flat fills, no gradients.
        surface=mix(base,accentColor,.06f,7);
        edge=mix(base,accentColor,.14f,20);
    }
    static Color line(){return edge;}
    /** base + a little of the accent, lifted by a fixed amount of light. */
    static Color mix(Color from,Color to,float amount,int lift){
        return new Color(clamp(from.getRed()+(to.getRed()-from.getRed())*amount+lift),
            clamp(from.getGreen()+(to.getGreen()-from.getGreen())*amount+lift),
            clamp(from.getBlue()+(to.getBlue()-from.getBlue())*amount+lift));
    }
    static Color blend(Color a,Color b,float t){
        t=Math.clamp(t,0f,1f);
        return new Color(clamp(a.getRed()+(b.getRed()-a.getRed())*t),clamp(a.getGreen()+(b.getGreen()-a.getGreen())*t),
            clamp(a.getBlue()+(b.getBlue()-a.getBlue())*t),clamp(a.getAlpha()+(b.getAlpha()-a.getAlpha())*t));
    }
    static Color alpha(Color c,int a){return new Color(c.getRed(),c.getGreen(),c.getBlue(),Math.clamp(a,0,255));}
    private static int clamp(float v){return Math.clamp(Math.round(v),0,255);}

    // Inter ships with the launcher (flatlaf-fonts-inter). Fall back to the platform UI font.
    private static String family="SansSerif";
    static void installFonts(){
        try{
            com.formdev.flatlaf.fonts.inter.FlatInterFont.install();
            family=com.formdev.flatlaf.fonts.inter.FlatInterFont.FAMILY;
        }catch(Throwable missing){family="SansSerif";}
    }
    static Font font(int size,boolean bold){
        return new Font(family,bold?Font.BOLD:Font.PLAIN,size);
    }
    static String family(){return family;}

    /** Focus rings appear only after keyboard navigation, not after every click. */
    static volatile boolean keyboard;
    static void trackFocusSource(){
        Toolkit.getDefaultToolkit().addAWTEventListener(event->{
            if(event instanceof KeyEvent k&&k.getID()==KeyEvent.KEY_PRESSED&&(k.getKeyCode()==KeyEvent.VK_TAB||k.getKeyCode()==KeyEvent.VK_SPACE))keyboard=true;
            else if(event instanceof MouseEvent m&&m.getID()==MouseEvent.MOUSE_PRESSED)keyboard=false;
        },AWTEvent.KEY_EVENT_MASK|AWTEvent.MOUSE_EVENT_MASK);
    }

    static Graphics2D brush(Graphics raw) {
        var g=(Graphics2D)raw.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,RenderingHints.VALUE_STROKE_PURE);
        return g;
    }
    static void crop(Graphics2D g,Image img,int w,int h){
        int sw=img.getWidth(null),sh=img.getHeight(null);
        double factor=Math.max(w/(double)sw,h/(double)sh);
        int width=(int)Math.ceil(sw*factor),height=(int)Math.ceil(sh*factor);
        g.drawImage(img,(w-width)/2,(h-height)/2,width,height,null);
    }

    /**
     * Eases a 0..1 value toward a target on the Swing timer and repaints the
     * component on each step. One shared timer drives every animation.
     */
    static final class Fade {
        private static final WeakHashMap<JComponent,float[]> live=new WeakHashMap<>();
        private static final Timer timer=new Timer(15,e->step());
        static float value(JComponent c){var v=live.get(c);return v==null?0:v[0];}
        static void to(JComponent c,float target){
            var v=live.computeIfAbsent(c,k->new float[2]);v[1]=target;
            if(!timer.isRunning())timer.start();
        }
        private static void step(){
            boolean moving=false;
            for(var entry:live.entrySet()){
                var v=entry.getValue();float d=v[1]-v[0];
                if(Math.abs(d)<.02f){if(v[0]!=v[1]){v[0]=v[1];entry.getKey().repaint();}continue;}
                v[0]+=d*.28f;moving=true;entry.getKey().repaint();
            }
            if(!moving)timer.stop();
        }
        static void hover(JComponent c){
            c.addMouseListener(new MouseAdapter(){
                public void mouseEntered(MouseEvent e){if(c.isEnabled())to(c,1);}
                public void mouseExited(MouseEvent e){to(c,0);}
            });
        }
    }

    static class Art extends JPanel {
        final int scene; final boolean shade;
        Art(int scene,int height,boolean shade){
            super(new BorderLayout(14,0));this.scene=scene;this.shade=shade;
            setOpaque(false);setPreferredSize(new Dimension(130,height));
        }
        protected void paintComponent(Graphics raw){
            var g=brush(raw);int w=getWidth(),h=getHeight();
            g.clip(new RoundRectangle2D.Double(0,0,w,h,20,20));crop(g,scenes[scene],w,h);
            if(shade){g.setPaint(new GradientPaint(0,0,new Color(16,12,26,245),w*.9f,0,new Color(22,14,37,12)));g.fillRect(0,0,w,h);}
            g.dispose();
        }
    }
    static JPanel card(LayoutManager layout){
        var p=new JPanel(layout){
            protected void paintComponent(Graphics raw){
                var g=brush(raw);
                if(CustomTheme.active!=null){CustomTheme.active.panel(g,getWidth(),getHeight());g.dispose();return;}
                int w=getWidth(),h=getHeight();var bg=getBackground();
                surface(g,w,h,bg);g.dispose();
            }
        };p.setOpaque(false);p.setBackground(surface);return p;
    }
    /** A card: flat fill with a hairline edge. Calm surfaces read cleaner than depth effects. */
    static void surface(Graphics2D g,int w,int h,Color bg){
        g.setColor(bg);g.fillRoundRect(0,0,w,h,RADIUS,RADIUS);
        g.setColor(edge);g.drawRoundRect(0,0,w-1,h-1,RADIUS,RADIUS);
    }
    /** Text colour that stays readable on an accent fill. */
    static Color on(Color fill){
        double l=(0.2126*fill.getRed()+0.7152*fill.getGreen()+0.0722*fill.getBlue())/255;
        return l>0.55?mix(fill,Color.BLACK,.82f,0):Color.WHITE;
    }
    static JButton button(String title,boolean primary) {
        var b=new JButton(title){
            protected void paintComponent(Graphics raw){
                var g=brush(raw);var base=getBackground();var t=CustomTheme.active;
                int arc=t==null?12:t.radius*2;int w=getWidth(),h=getHeight();
                boolean nav=Boolean.TRUE.equals(getClientProperty("navigation"));
                boolean selected=Boolean.TRUE.equals(getClientProperty("selected"));
                float hover=isEnabled()?Fade.value(this):0;
                if(getModel().isPressed())hover=1.4f;
                if(nav){
                    // Navigation: text only. Hover tints the label, the current page gets a soft pill.
                    if(selected){g.setColor(t!=null?base:alpha(accent,30));g.fillRoundRect(0,6,w,h-12,arc,arc);}
                    else if(hover>0){g.setColor(alpha(Color.WHITE,(int)(10*Math.min(1,hover))));g.fillRoundRect(0,6,w,h-12,arc,arc);}
                }else if(t!=null){
                    Color lit=t.colors[13];g.setColor(blend(base,lit,Math.min(1,hover)));g.fillRoundRect(0,0,w,h,arc,arc);
                    g.setColor(t.colors[12]);g.drawRoundRect(0,0,w-1,h-1,arc,arc);
                }else if(primary){
                    float k=Math.min(1,hover);
                    if(isEnabled())for(int i=4;i>=1;i--){g.setColor(alpha(base,(int)((6+10*k)/i)));g.fillRoundRect(-i,-i+2,w+2*i,h+2*i-2,arc+i*2,arc+i*2);}
                    g.setColor(isEnabled()?blend(base,mix(base,Color.WHITE,.12f,0),k):alpha(base,110));g.fillRoundRect(0,0,w,h,arc,arc);
                }else{
                    float k=Math.min(1,hover);
                    if(k>0||!isEnabled()){g.setColor(isEnabled()?alpha(mix(surface,Color.WHITE,.06f,0),(int)(255*k)):alpha(surface,120));g.fillRoundRect(0,0,w,h,arc,arc);}
                    g.setColor(blend(edge,mix(edge,accent,.45f,0),k));g.drawRoundRect(0,0,w-1,h-1,arc,arc);
                }
                if(hasFocus()&&keyboard){
                    g.setStroke(new BasicStroke(2f));g.setColor(t!=null?t.colors[4]:alpha(accent,220));
                    g.drawRoundRect(1,1,w-3,h-3,arc,arc);
                }
                g.dispose();super.paintComponent(raw);
            }
        };b.setOpaque(false);b.setContentAreaFilled(false);b.setBorderPainted(false);b.setFocusPainted(false);b.setRolloverEnabled(true);
        b.setFont(font(13,primary));b.setForeground(primary?on(accent):Vesper.INK);b.setBackground(primary?accent:surface);
        b.setBorder(new EmptyBorder(9,18,9,18));b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        Fade.hover(b);return b;
    }
    /** A search field with a clear button and a search icon; Ctrl/Cmd+K finds it. */
    static JTextField search(){
        var f=new JTextField();f.putClientProperty("vesperSearch",true);f.putClientProperty("JTextField.showClearButton",true);
        f.putClientProperty("JTextField.leadingIcon",new Icon(){public int getIconWidth(){return 16;}public int getIconHeight(){return 16;}
            public void paintIcon(Component c,Graphics raw,int x,int y){var g=brush(raw);g.setColor(Vesper.MUTED);g.setStroke(new BasicStroke(1.6f));g.drawOval(x+2,y+2,9,9);g.drawLine(x+10,y+10,x+14,y+14);g.dispose();}});
        f.setFont(font(13,false));return f;
    }
    static JTextField findSearch(Container root){
        for(var c:root.getComponents()){
            if(c instanceof JTextField f&&Boolean.TRUE.equals(f.getClientProperty("vesperSearch"))&&f.isShowing())return f;
            if(c instanceof Container inner){var hit=findSearch(inner);if(hit!=null)return hit;}
        }return null;
    }
    static JScrollPane scroll(Component item){
        var s=new JScrollPane(item);s.setBorder(null);s.setOpaque(false);s.getViewport().setOpaque(false);s.getVerticalScrollBar().setUnitIncrement(32);
        s.putClientProperty("JScrollPane.smoothScrolling",true);
        return s;
    }
    static Icon icon(String name){
        return new Icon(){
            public int getIconWidth(){return 20;}public int getIconHeight(){return 20;}
            public void paintIcon(Component c,Graphics raw,int x,int y){
                var g=brush(raw);g.translate(x,y);g.setColor(c.getForeground());g.setStroke(new BasicStroke(1.6f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                switch(name){
                    case "Play" -> g.drawPolygon(new int[]{5,16,5},new int[]{3,10,17},3);
                    case "Player" -> {g.drawOval(7,2,6,7);g.drawArc(3,11,14,12,0,180);}
                    case "Settings" -> {for(int i=0;i<3;i++){int yy=4+i*6,xx=i==1?6:13;g.drawLine(2,yy,xx-2,yy);g.drawOval(xx-2,yy-2,4,4);g.drawLine(xx+2,yy,18,yy);}}
                    case "Performance" -> {g.drawArc(2,4,16,16,0,180);g.drawLine(10,12,15,7);g.drawLine(3,15,17,15);}
                    case "Themes" -> {g.drawOval(2,2,13,13);g.drawOval(7,7,11,11);}
                    case "Down" -> g.drawPolyline(new int[]{5,10,15},new int[]{8,13,8},3);
                    default -> {g.drawPolygon(new int[]{2,10,18,10},new int[]{6,2,6,10},4);g.drawPolyline(new int[]{2,10,18},new int[]{10,14,10},3);g.drawPolyline(new int[]{2,10,18},new int[]{14,18,14},3);}
                }g.dispose();
            }
        };
    }
}
