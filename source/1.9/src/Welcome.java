import javax.swing.*;
import java.awt.*;

/** A short first-run setup: theme and memory, then signing in from the Account page. */
final class Welcome {
    static void show(Vesper app)throws Exception{
        var prefs=Engine.launcherSettings(app.e.base);
        if(prefs.containsKey("welcomed"))return;
        var themes=new JComboBox<>(new String[]{"Tide","Solstice","Ion"});
        themes.setSelectedItem(prefs.getProperty("studioTheme","Tide"));
        long gb=Tuning.systemMemoryGb();int memory=Tuning.recommendedMemory(gb,20,false,false);
        var applyMemory=new JCheckBox("Give every profile "+memory+" GB of memory"+(gb>0?" (this computer has "+gb+" GB)":""),true);
        var title=Vesper.label("Welcome to Vesper",22,true);
        var note=Vesper.label("Free, open source, no ads. You can change all of this later in Themes and Settings.",13,false);
        var body=new Object[]{title,note," ","Theme",themes,applyMemory};
        int choice=JOptionPane.showOptionDialog(app,body,"Set up Vesper",JOptionPane.DEFAULT_OPTION,JOptionPane.PLAIN_MESSAGE,null,new String[]{"Start playing"},"Start playing");
        prefs=Engine.launcherSettings(app.e.base);
        prefs.setProperty("welcomed","1");
        if(choice==0)prefs.setProperty("studioTheme",(String)themes.getSelectedItem());
        Engine.saveLauncher(app.e.base,prefs);
        if(choice==0&&applyMemory.isSelected())for(int i=0;i<app.model.size();i++){
            var p=app.model.get(i);if(!Engine.intact(p))continue; // the other profiles still get theirs
            var personal=Engine.personalSettings(p);
            if(!personal.containsKey("ram")){personal.setProperty("ram",Integer.toString(memory));Engine.personalSettings(p,personal);}
        }
        app.refresh();
    }
}
