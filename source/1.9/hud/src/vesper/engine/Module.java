package vesper.engine;
import java.util.*;

public record Module(String id,String name,Set<String> providedBy,boolean defaultOn,Optional<Tier> minimumTier){
    public enum Tier{LOW,MID,HIGH}
    public Module{
        // "engine" is the master key in config/vesper-engine.properties.
        if(!id.matches("[a-z0-9_]+")||id.equals("engine"))throw new IllegalArgumentException(id);
        Objects.requireNonNull(name);
        providedBy=Collections.unmodifiableSet(new TreeSet<>(providedBy));
        Objects.requireNonNull(minimumTier);
    }
}
