import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** A clean vertical settings list: section headings, then one row per option with a short description. */
final class Rows extends JPanel implements Scrollable{
    Rows(){setLayout(new BoxLayout(this,BoxLayout.Y_AXIS));setOpaque(false);setBorder(new EmptyBorder(4,4,8,10));}
    /** Adds any component as a full-width row. */
    @Override public Component add(Component c){
        if(c instanceof JComponent j){j.setAlignmentX(LEFT_ALIGNMENT);
            if(c instanceof JLabel label&&label.getFont().isBold()&&!(label.getClientProperty("section")!=null))return heading(label.getText());
            if(c instanceof JCheckBox box)return option(box,box.getToolTipText());
            if(!(c instanceof Rows)){Dimension p=j.getPreferredSize();j.setMaximumSize(new Dimension(c instanceof AbstractButton?p.width:Integer.MAX_VALUE,p.height));}
            if(c instanceof AbstractButton){var gap=new JPanel(new FlowLayout(FlowLayout.LEFT,0,6));gap.setOpaque(false);gap.add(c);gap.setAlignmentX(LEFT_ALIGNMENT);
                gap.setMaximumSize(new Dimension(Integer.MAX_VALUE,gap.getPreferredSize().height));return super.add(gap);}}
        return super.add(c);
    }
    Component heading(String text){
        var label=new JLabel(text.toUpperCase(java.util.Locale.ROOT));label.putClientProperty("section",true);
        label.setFont(Look.font(11,true));label.setForeground(Vesper.MUTED);
        label.setBorder(new EmptyBorder(getComponentCount()==0?2:16,2,6,0));label.setAlignmentX(LEFT_ALIGNMENT);
        label.setMaximumSize(new Dimension(Integer.MAX_VALUE,label.getPreferredSize().height));
        return super.add(label);
    }
    Component option(JCheckBox box,String note){
        var row=new JPanel(new BorderLayout(0,1));row.setOpaque(false);row.setBorder(new EmptyBorder(5,0,5,0));row.setAlignmentX(LEFT_ALIGNMENT);
        box.setOpaque(false);box.setFont(Look.font(13,false));box.setIconTextGap(10);row.add(box,BorderLayout.NORTH);
        var hint=new JLabel();hint.setFont(Look.font(11,false));hint.setForeground(Vesper.MUTED);hint.setBorder(new EmptyBorder(0,29,0,0));row.add(hint,BorderLayout.CENTER);
        java.util.function.Consumer<String> show=text->{
            boolean some=text!=null&&!text.isBlank();
            if(some==hint.isVisible()&&java.util.Objects.equals(some?text:"",hint.getText()))return;
            hint.setText(some?text:"");hint.setVisible(some);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE,row.getPreferredSize().height));row.revalidate();
        };
        show.accept(note);
        box.putClientProperty(PresetOptions.HINT,show); // PresetOptions explains a blocked pick here
        return super.add(row);
    }
    @Override public Dimension getMaximumSize(){return new Dimension(Integer.MAX_VALUE,getPreferredSize().height);}
    public Dimension getPreferredScrollableViewportSize(){return getPreferredSize();}
    public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 24;}
    public int getScrollableBlockIncrement(Rectangle r,int o,int d){return r.height-24;}
    public boolean getScrollableTracksViewportWidth(){return true;}
    public boolean getScrollableTracksViewportHeight(){return false;}
}
