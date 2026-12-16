import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.io.File;
import java.nio.file.Path;
import java.util.Properties;
import java.util.function.IntConsumer;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;

final class ThemeEditor extends JDialog {
    final Studio studio;
    CustomTheme draft;
    final JButton save=new JButton("Save & apply");
    final JLabel status=new JLabel();
    final JPanel controls=new JPanel(new BorderLayout(0,8));
    final JPanel preview=new JPanel(){
        protected void paintComponent(Graphics raw){
            var g=Look.brush(raw);sample(g,draft,getWidth(),getHeight());g.dispose();
        }
    };
    static void sample(Graphics2D g,CustomTheme t,int w,int h){
        if(w<1||h<1)return;
        t.wallpaper(g,w,h);g.scale(w/460.0,h/280.0);
        var a=t.colors;
        g.setColor(a[1]);g.fillRect(0,0,460,38);
        g.setFont(new Font(t.font,Font.BOLD,14));g.setColor(a[6]);g.drawString("VESPER",16,24);
        g.setFont(new Font(t.font,Font.BOLD,12));g.setColor(a[4]);g.drawString("Home",116,24);g.fillRect(115,35,41,3);
        g.setColor(a[7]);g.drawString("Profiles",188,24);g.drawString("Themes",277,24);g.drawString("Settings",368,24);
        g.setFont(new Font(t.font,Font.BOLD,20));g.setColor(a[6]);g.drawString("Play",18,73);
        g.translate(18,88);t.panel(g,424,134);
        g.setColor(a[5]);g.setFont(new Font(t.font,Font.BOLD,11));g.drawString("ACTIVE PROFILE",17,24);
        g.setColor(a[6]);g.setFont(new Font(t.font,Font.BOLD,23));g.drawString("Horizon",16,54);
        g.setColor(a[7]);g.setFont(new Font(t.font,Font.PLAIN,13));g.drawString("Fabric    /    1.21.11",17,76);
        g.setFont(new Font(t.font,Font.BOLD,12));
        g.setColor(a[10]);g.fillRoundRect(16,90,154,30,t.radius*2,t.radius*2);
        g.setColor(a[11]);g.drawString("Launch Minecraft",31,110);
        g.setColor(a[8]);g.fillRoundRect(282,90,126,30,t.radius*2,t.radius*2);
        g.setColor(a[9]);g.drawString("Official launcher",291,110);
        g.setColor(a[7]);g.drawString("Ready",0,168);
    }
    ThemeEditor(Studio studio)throws Exception{
        super(studio.app,"Custom theme",true);this.studio=studio;
        var root=studio.app.e.base;
        draft=CustomTheme.load(root,Engine.read(root.resolve("launcher.properties")),studio.custom);
        var body=new JPanel(new BorderLayout(18,14));body.setBorder(new EmptyBorder(16,18,16,18));setContentPane(body);
        var left=new JPanel(new BorderLayout(0,10));left.add(Vesper.label("Live preview",19,true),BorderLayout.NORTH);
        preview.setPreferredSize(new Dimension(420,250));left.add(preview);
        var image=new JPanel(new GridLayout(0,1,0,4));
        image.add(new JLabel("Drop a PNG or JPEG on the preview"));
        var buttons=new JPanel(new GridLayout(1,2,8,0));
        var browse=new JButton("Choose image…");var remove=new JButton("Remove image");
        browse.addActionListener(ev->{
            var picker=new JFileChooser();picker.setFileFilter(new FileNameExtensionFilter("Pictures","png","jpg","jpeg"));
            if(picker.showOpenDialog(this)==JFileChooser.APPROVE_OPTION)picture(picker.getSelectedFile().toPath());
        });
        remove.addActionListener(ev->{if(!save.isEnabled())return;draft.file="";draft.image=null;redraw();});
        buttons.add(browse);buttons.add(remove);image.add(buttons);image.add(status);left.add(image,BorderLayout.SOUTH);
        preview.setTransferHandler(drop(()->save.isEnabled(),this::picture));
        var side=new JPanel(new BorderLayout(0,10));side.add(left);side.add(controls,BorderLayout.SOUTH);
        body.add(side);var colors=new JPanel(new GridLayout(0,2,8,6));
        for(int i=0;i<CustomTheme.labels.length;i++){
            int key=i;var swatch=new JButton(){
                protected void paintComponent(Graphics raw){
                    super.paintComponent(raw);var g=Look.brush(raw);
                    g.setColor(draft.colors[key]);g.fillRoundRect(9,7,22,getHeight()-14,7,7);
                    g.setColor(new Color(255,255,255,100));g.drawRoundRect(9,7,22,getHeight()-14,7,7);g.dispose();
                }
            };
            swatch.setMargin(new Insets(4,38,4,6));swatch.setHorizontalAlignment(SwingConstants.LEFT);
            swatch.setText(CustomTheme.labels[i]);swatch.addActionListener(ev->color(key));colors.add(swatch);
        }
        var palette=new JPanel(new BorderLayout(0,10));palette.setPreferredSize(new Dimension(370,480));
        palette.add(Vesper.label("Colors",19,true),BorderLayout.NORTH);palette.add(colors);
        palette.add(new JLabel("Select a color to use the picker or enter a hex code."),BorderLayout.SOUTH);
        body.add(palette,BorderLayout.EAST);
        var bottom=new JPanel(new BorderLayout());var reset=new JButton("Reset to defaults");
        reset.addActionListener(ev->{draft=new CustomTheme(new Properties());options();redraw();});bottom.add(reset,BorderLayout.WEST);
        var actions=Vesper.row();var cancel=new JButton("Cancel");cancel.addActionListener(ev->dispose());
        save.addActionListener(ev->{
            setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);save.setEnabled(false);status.setText("Saving…");body.setVisible(false);
            setContentPane(new JLabel("Saving theme…",SwingConstants.CENTER));revalidate();repaint();
            Thread.startVirtualThread(()->{
                try{draft.save(root);SwingUtilities.invokeLater(()->{studio.custom=draft;dispose();studio.app.safe(studio.app::refresh);});}
                catch(Exception ex){SwingUtilities.invokeLater(()->{setDefaultCloseOperation(DISPOSE_ON_CLOSE);setContentPane(body);body.setVisible(true);save.setEnabled(true);redraw();error(ex);});}
            });
        });
        actions.add(cancel);actions.add(save);bottom.add(actions,BorderLayout.EAST);body.add(bottom,BorderLayout.SOUTH);
        options();redraw();setDefaultCloseOperation(DISPOSE_ON_CLOSE);pack();
        var screen=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(930,screen.width),Math.min(650,screen.height));setLocationRelativeTo(studio.app);
    }
    static TransferHandler drop(BooleanSupplier ready,Consumer<Path> receive){
        return new TransferHandler(){
            public boolean canImport(TransferSupport s){return ready.getAsBoolean()&&s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);}
            public boolean importData(TransferSupport s){
                if(!canImport(s))return false;
                try{
                    var files=(java.util.List<?>)s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    if(files.size()!=1)throw new IllegalArgumentException("Drop one image at a time.");
                    receive.accept(((File)files.getFirst()).toPath());return true;
                }catch(Exception ex){JOptionPane.showMessageDialog(s.getComponent(),Vesper.message(ex));return false;}
            }
        };
    }
    void color(int i){
        var chooser=new JColorChooser(draft.colors[i]);var hex=new JTextField(CustomTheme.hex(draft.colors[i]),8);
        chooser.getSelectionModel().addChangeListener(e->hex.setText(CustomTheme.hex(chooser.getColor())));
        var line=Vesper.row();line.add(new JLabel("Hex #"));line.add(hex);
        while(JOptionPane.showConfirmDialog(this,new Object[]{chooser,line},CustomTheme.labels[i],JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==0){
            String v=hex.getText().strip().replaceFirst("^#","");
            if(v.matches("[a-fA-F0-9]{6}")){draft.colors[i]=new Color(Integer.parseInt(v,16));redraw();return;}
            JOptionPane.showMessageDialog(this,"Enter six hex digits, for example C7ACFF.");
        }
    }
    void options(){
        controls.removeAll();var pair=new JPanel(new GridLayout(1,2,8,0));
        var fit=new JComboBox<>(CustomTheme.modes);fit.setSelectedIndex(draft.mode);fit.setToolTipText("Wallpaper sizing");
        fit.addActionListener(e->{draft.mode=fit.getSelectedIndex();redraw();});pair.add(fit);
        var fonts=new JComboBox<>(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        fonts.setPrototypeDisplayValue("Launcher typeface");fonts.setSelectedItem(draft.font);fonts.setToolTipText("Launcher font");
        fonts.addActionListener(e->{draft.font=(String)fonts.getSelectedItem();redraw();});pair.add(fonts);
        controls.add(pair,BorderLayout.NORTH);var sliders=new JPanel(new GridLayout(3,1,0,3));
        sliders.add(slider("Image dimming",draft.dim,100,v->draft.dim=v));
        sliders.add(slider("Panel opacity",draft.opacity,100,v->draft.opacity=v));
        sliders.add(slider("Corner radius",draft.radius,32,v->draft.radius=v));controls.add(sliders);controls.revalidate();
    }
    JPanel slider(String title,int value,int max,IntConsumer change){
        var panel=new JPanel(new BorderLayout(6,0));var s=new JSlider(0,max,value);var label=new JLabel();
        label.setPreferredSize(new Dimension(156,23));label.setLabelFor(s);
        Runnable update=()->{label.setText(title+"  "+s.getValue()+(max==100?"%":" px"));change.accept(s.getValue());preview.repaint();};
        s.addChangeListener(ev->update.run());update.run();panel.add(label,BorderLayout.WEST);panel.add(s);return panel;
    }
    void picture(Path p){
        var target=draft;save.setEnabled(false);status.setText("Reading image…");
        Thread.startVirtualThread(()->{
            try{var img=CustomTheme.decode(p);SwingUtilities.invokeLater(()->{
                if(target==draft){target.image=img;target.file="";}save.setEnabled(true);redraw();
            });}catch(Exception ex){SwingUtilities.invokeLater(()->{save.setEnabled(true);redraw();error(ex);});}
        });
    }
    void redraw(){status.setText(draft.image==null?"Solid background":draft.image.getWidth()+" × "+draft.image.getHeight()+"   ·   Background image");repaint();}
    void error(Exception ex){JOptionPane.showMessageDialog(this,Vesper.message(ex),"Custom theme",JOptionPane.ERROR_MESSAGE);}
}
