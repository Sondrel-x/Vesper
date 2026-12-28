package vesper.play;
import java.lang.reflect.*;
/** Only bind against a complete installed Iris contract. A pack can lock its own distance. */
record IrisDistance(Field value,Object config,Method save){
    static IrisDistance detect(){
        if(!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("iris"))return null;
        for(String name:new String[]{"config","gui.option","gui","gui.screen"})try{
            var type=Class.forName("net.irisshaders.iris."+name+".IrisVideoSettings");
            var field=type.getField("shadowDistance");
            if(field.getType()!=int.class||!Modifier.isStatic(field.getModifiers())||Modifier.isFinal(field.getModifiers()))return null;
            if(Boolean.FALSE.equals(type.getMethod("isShadowDistanceSliderEnabled").invoke(null)))return null;
            var config=Class.forName("net.irisshaders.iris.Iris").getMethod("getIrisConfig").invoke(null);
            return new IrisDistance(field,config,config.getClass().getMethod("save"));
        }catch(ReflectiveOperationException|LinkageError|RuntimeException unavailable){}
        return null;
    }
    int read()throws IllegalAccessException{return value.getInt(null);}
    void write(int chunks){
        try{
            int old=read();value.setInt(null,chunks);
            try{save.invoke(config);}catch(ReflectiveOperationException|RuntimeException e){value.setInt(null,old);throw e;}
        }catch(ReflectiveOperationException e){throw new IllegalStateException("Iris config not saved",e);}
    }
}
