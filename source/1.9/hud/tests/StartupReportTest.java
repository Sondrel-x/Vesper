import com.google.gson.*;
import vesper.render.startup.StartupReport;

class StartupReportTest{
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    public static void main(String[] args){
        var report=new StartupReport(1,"{broken");
        report.mark("clientInit",120);
        report.mark("loadFinished",350);
        check(!report.mark("loadFinished",400),"first load stays fixed");
        report.mark("firstScreen",360);
        report.mark("worldJoin",800);
        report.mark("playerFrame",855);
        report.reload(45);
        report.reload(65);
        String json=report.json();
        var latest=JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("latest");
        var phases=latest.getAsJsonObject("phasesMs");
        check(phases.get("jvmToClientInit").getAsLong()==120,"init");
        check(phases.get("initToLoad").getAsLong()==230,"load");
        check(phases.get("loadToScreen").getAsLong()==10,"screen");
        check(phases.get("joinToPlayerFrame").getAsLong()==55,"player");
        check(latest.get("reloadsMs").toString().equals("[45,65]"),"reload durations");
        for(int i=2;i<=12;i++){
            var next=new StartupReport(i,json);
            next.mark("clientInit",10);
            json=next.json();
            var root=JsonParser.parseString(json).getAsJsonObject();
            var history=root.getAsJsonArray("history");
            check(history.size()==Math.min(i,10),"history limit");
            check(history.get(0).getAsJsonObject().get("jvmStartEpochMs").getAsLong()==Math.max(1,i-9),"oldest");
            check(history.get(history.size()-1).equals(root.get("latest")),"latest");
            if(i==2)check(history.get(0).equals(latest),"round trip");
        }
        System.out.println("Startup report verified.");
    }
}
