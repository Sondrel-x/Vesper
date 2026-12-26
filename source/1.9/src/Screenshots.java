import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Screenshots page: the profile's screenshots folder, newest first. */
final class Screenshots{
    private Screenshots(){}
    static final int W=240,H=135;
    private static final ExecutorService THUMBS=Executors.newFixedThreadPool(2,r->{var t=new Thread(r,"vesper-thumbs");t.setDaemon(true);return t;});
    private static final Map<String,ImageIcon> CACHE=Collections.synchronizedMap(new LinkedHashMap<>(64,.75f,true){protected boolean removeEldestEntry(Map.Entry<String,ImageIcon> e){return size()>120;}});

    static Path folder(Engine.Profile p){return p.game().resolve("screenshots");}

    static List<Path> list(Engine.Profile p){
        try(var s=Files.list(folder(p))){
            return s.filter(f->f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")).sorted(Comparator.comparing((Path f)->{try{return Files.getLastModifiedTime(f).toMillis();}catch(Exception e){return 0L;}}).reversed()).toList();
        }catch(Exception e){return List.of();}
    }

    static JComponent page(Vesper app,Engine.Profile p){
        var root=new JPanel(new BorderLayout(0,10));root.setOpaque(false);
        var shots=list(p);
        var bar=Vesper.row();bar.add(Vesper.action("Open folder",()->Desktop.getDesktop().open(Files.createDirectories(folder(p)).toFile()),app));
        bar.add(Vesper.label(shots.isEmpty()?"No screenshots in "+p.name()+" yet. Press F2 in game to take one.":shots.size()+" screenshots in "+p.name(),13,false));
        root.add(bar,BorderLayout.NORTH);
        var grid=new JPanel(new WrapLayout());grid.setOpaque(false);
        for(var f:shots)grid.add(tile(app,p,f));
        root.add(Look.scroll(grid));return root;
    }

    static JComponent tile(Vesper app,Engine.Profile p,Path f){
        var c=Look.card(new BorderLayout(0,6));c.setBorder(new EmptyBorder(8,8,8,8));
        var img=new JLabel("…",SwingConstants.CENTER);img.setPreferredSize(new Dimension(W,H));img.setForeground(Vesper.MUTED);
        img.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));img.setToolTipText("Open "+f.getFileName());
        img.addMouseListener(new java.awt.event.MouseAdapter(){public void mouseClicked(java.awt.event.MouseEvent e){app.safe(()->Desktop.getDesktop().open(f.toFile()));}});
        String key=f+"@"+f.toFile().lastModified();var cached=CACHE.get(key);
        if(cached!=null){img.setText(null);img.setIcon(cached);}
        else THUMBS.submit(()->{try{var icon=new ImageIcon(thumb(ImageIO.read(f.toFile())));CACHE.put(key,icon);SwingUtilities.invokeLater(()->{img.setText(null);img.setIcon(icon);});}catch(Exception e){SwingUtilities.invokeLater(()->img.setText("Can't read"));}});
        c.add(img);
        var foot=new JPanel(new BorderLayout(0,6));foot.setPreferredSize(new Dimension(W,58));foot.setOpaque(false);
        var name=Vesper.label(f.getFileName().toString().replace(".png","").replace('_',' '),11,false);name.setToolTipText(f.getFileName().toString());foot.add(name,BorderLayout.NORTH);
        var tools=new JPanel(new GridLayout(1,3,6,0));tools.setOpaque(false);
        var show=Vesper.action("Folder",()->{if(Desktop.getDesktop().isSupported(Desktop.Action.BROWSE_FILE_DIR))Desktop.getDesktop().browseFileDirectory(f.toFile());else Desktop.getDesktop().open(f.getParent().toFile());},app);
        show.setToolTipText("Show this screenshot in its folder");tools.add(show);
        var copy=Vesper.action("Copy",()->copy(f),app);copy.setToolTipText("Copy the image to the clipboard");tools.add(copy);
        var del=Vesper.action("Delete",()->{
            if(JOptionPane.showConfirmDialog(app,"Delete "+f.getFileName()+"?","Delete screenshot",JOptionPane.OK_CANCEL_OPTION)!=0)return;
            Engine.checkSettings(p);
            if(!(Desktop.isDesktopSupported()&&Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH)&&Desktop.getDesktop().moveToTrash(f.toFile())))Files.deleteIfExists(f);
            app.refresh();},app);
        tools.add(del);for(var b:tools.getComponents())if(b instanceof JButton jb){jb.setBorder(new EmptyBorder(6,6,6,6));jb.setFont(Look.font(12,false));}foot.add(tools,BorderLayout.CENTER);c.add(foot,BorderLayout.SOUTH);return c;
    }

    static BufferedImage thumb(BufferedImage src){
        if(src==null)throw new IllegalArgumentException("Not an image");
        double s=Math.max((double)W/src.getWidth(),(double)H/src.getHeight());int w=(int)Math.ceil(src.getWidth()*s),h=(int)Math.ceil(src.getHeight()*s);
        var out=new BufferedImage(W,H,BufferedImage.TYPE_INT_RGB);var g=out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);g.setRenderingHint(RenderingHints.KEY_RENDERING,RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src,(W-w)/2,(H-h)/2,w,h,null);g.dispose();return out;
    }

    static void copy(Path f)throws Exception{
        var image=ImageIO.read(f.toFile());
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new Transferable(){
            public DataFlavor[] getTransferDataFlavors(){return new DataFlavor[]{DataFlavor.imageFlavor};}
            public boolean isDataFlavorSupported(DataFlavor d){return DataFlavor.imageFlavor.equals(d);}
            public Object getTransferData(DataFlavor d)throws UnsupportedFlavorException{if(!isDataFlavorSupported(d))throw new UnsupportedFlavorException(d);return image;}
        },null);
    }

    /** FlowLayout that wraps inside a scroll pane. */
    static final class WrapLayout extends FlowLayout{
        WrapLayout(){super(FlowLayout.LEFT,12,12);}
        public Dimension preferredLayoutSize(Container t){return size(t);}
        public Dimension minimumLayoutSize(Container t){var d=size(t);d.width-=getHgap()+1;return d;}
        private Dimension size(Container t){synchronized(t.getTreeLock()){
            int width=t.getWidth();Container s=SwingUtilities.getAncestorOfClass(JScrollPane.class,t);if(s!=null)width=((JScrollPane)s).getViewport().getWidth();if(width<=0)width=Integer.MAX_VALUE;
            var in=t.getInsets();int max=width-in.left-in.right-getHgap()*2,x=0,y=0,row=0,w=0;
            for(var c:t.getComponents()){if(!c.isVisible())continue;var d=c.getPreferredSize();if(x+d.width>max&&x>0){w=Math.max(w,x);y+=row+getVgap();x=0;row=0;}x+=d.width+getHgap();row=Math.max(row,d.height);}
            w=Math.max(w,x);y+=row;return new Dimension(w+in.left+in.right+getHgap(),y+in.top+in.bottom+getVgap()*2);}}
    }
}
