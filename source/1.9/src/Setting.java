import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Settings layout: a section heading over a card of rows, each row a title, a one-line description and its controls. */
final class Setting{
    private Setting(){}
    /** A titled card. Add rows with {@link #row}. */
    static JPanel section(String title,JComponent... rows){
        var holder=new JPanel(new BorderLayout(0,8));holder.setOpaque(false);holder.setAlignmentX(Component.LEFT_ALIGNMENT);
        var heading=new JLabel(title.toUpperCase(java.util.Locale.ROOT));heading.setFont(Look.font(11,true));heading.setForeground(Vesper.MUTED);heading.setBorder(new EmptyBorder(0,4,0,0));
        holder.add(heading,BorderLayout.NORTH);
        var card=Look.card(null);card.setLayout(new BoxLayout(card,BoxLayout.Y_AXIS));card.setBorder(new EmptyBorder(4,20,4,20));
        for(int i=0;i<rows.length;i++){if(rows[i]==null)continue;if(card.getComponentCount()>0)card.add(new Line());rows[i].setAlignmentX(Component.LEFT_ALIGNMENT);card.add(rows[i]);}
        holder.add(card);holder.setMaximumSize(new Dimension(Integer.MAX_VALUE,holder.getPreferredSize().height));return holder;
    }
    static JPanel row(String title,String description,JComponent... controls){
        var row=new JPanel(new BorderLayout(18,0));row.setOpaque(false);row.setBorder(new EmptyBorder(14,0,14,0));
        var words=new JPanel(new GridLayout(0,1,0,3));words.setOpaque(false);
        var name=new JLabel(title);name.setFont(Look.font(14,true));name.setForeground(Vesper.INK);words.add(name);
        if(description!=null&&!description.isBlank()){var d=new JLabel(description);d.setToolTipText(description);d.setMinimumSize(new Dimension(40,d.getPreferredSize().height));d.setFont(Look.font(12,false));d.setForeground(Vesper.MUTED);words.add(d);}
        row.add(words);
        if(controls.length>0){var right=new JPanel(new FlowLayout(FlowLayout.RIGHT,8,0));right.setOpaque(false);for(var c:controls)right.add(c);
            var wrap=new JPanel(new GridBagLayout());wrap.setOpaque(false);wrap.add(right);row.add(wrap,BorderLayout.EAST);}
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE,row.getPreferredSize().height));return row;
    }
    /** A note line inside a section. */
    static JPanel note(String text){
        var row=new JPanel(new BorderLayout());row.setOpaque(false);row.setBorder(new EmptyBorder(12,0,12,0));
        var l=new JLabel("<html><div style='width:640px'>"+text+"</div></html>");l.setFont(Look.font(12,false));l.setForeground(Vesper.MUTED);row.add(l);return row;
    }
    /** A vertical page of sections that always fits the window's width. */
    static final class Page extends JPanel implements Scrollable{
        Page(){setOpaque(false);setLayout(new BoxLayout(this,BoxLayout.Y_AXIS));}
        public Dimension getPreferredScrollableViewportSize(){return getPreferredSize();}
        public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 28;}
        public int getScrollableBlockIncrement(Rectangle r,int o,int d){return r.height-28;}
        public boolean getScrollableTracksViewportWidth(){return true;}
        public boolean getScrollableTracksViewportHeight(){return false;}
    }
    private static final class Line extends JComponent{
        Line(){setAlignmentX(Component.LEFT_ALIGNMENT);setMaximumSize(new Dimension(Integer.MAX_VALUE,1));setPreferredSize(new Dimension(10,1));}
        protected void paintComponent(Graphics g){g.setColor(Look.line());g.fillRect(0,0,getWidth(),1);}
    }

    /** An on/off switch. The knob eases between positions. */
    static JCheckBox toggle(boolean on){
        var box=new JCheckBox();box.setSelected(on);box.setOpaque(false);box.setFocusPainted(false);box.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        float[] pos={on?1:0};
        var timer=new Timer(15,null);
        timer.addActionListener(e->{float target=box.isSelected()?1:0;pos[0]+=(target-pos[0])*.3f;if(Math.abs(target-pos[0])<.02f){pos[0]=target;timer.stop();}box.repaint();});
        box.addItemListener(e->timer.start());
        Icon icon=new Icon(){
            public int getIconWidth(){return 38;}public int getIconHeight(){return 22;}
            public void paintIcon(Component c,Graphics raw,int x,int y){
                var g=Look.brush(raw);float t=pos[0];
                Color off=Look.mix(Look.surface,Color.WHITE,.10f,0);
                g.setColor(Look.blend(off,c.isEnabled()?Look.accent:Look.alpha(Look.accent,90),t));g.fillRoundRect(x,y,38,22,22,22);
                int knob=16,kx=x+3+Math.round(t*(38-6-knob));
                g.setColor(c.isEnabled()?Color.WHITE:new Color(200,200,200));g.fillOval(kx,y+3,knob,knob);
                if(c.hasFocus()&&Look.keyboard){g.setColor(Look.alpha(Look.accent,200));g.setStroke(new BasicStroke(2f));g.drawRoundRect(x-1,y-1,39,23,24,24);}
                g.dispose();
            }
        };
        box.setIcon(icon);box.setSelectedIcon(icon);box.setRolloverIcon(icon);box.setRolloverSelectedIcon(icon);box.setDisabledIcon(icon);box.setDisabledSelectedIcon(icon);box.setPressedIcon(icon);
        return box;
    }
}
