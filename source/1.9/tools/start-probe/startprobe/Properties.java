package startprobe;

import java.util.HashMap;
import java.util.Map;
import org.spongepowered.asm.service.IGlobalPropertyService;
import org.spongepowered.asm.service.IPropertyKey;

/** The mixin library's blackboard: a map. */
public final class Properties implements IGlobalPropertyService{
    private record Key(String name) implements IPropertyKey{}
    private final Map<IPropertyKey,Object> all=new HashMap<>();
    @Override public IPropertyKey resolveKey(String name){return new Key(name);}
    @SuppressWarnings("unchecked") @Override public <T> T getProperty(IPropertyKey key){return (T)all.get(key);}
    @Override public void setProperty(IPropertyKey key,Object value){all.put(key,value);}
    @SuppressWarnings("unchecked") @Override public <T> T getProperty(IPropertyKey key,T other){return (T)all.getOrDefault(key,other);}
    @Override public String getPropertyString(IPropertyKey key,String other){return String.valueOf(all.getOrDefault(key,other));}
}
