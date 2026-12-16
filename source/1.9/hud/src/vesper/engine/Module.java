package vesper.engine;
import java.util.*;

public record Module(String id,String name,Set<String> providedBy,boolean defaultOn,Optional<Tier> minimumTier){
    public enum Tier{LOW,MID,HIGH}
    public Module{
        if(!id.matches("[a-z0-9_]+"))throw new IllegalArgumentException(id);
        Objects.requireNonNull(name);
        providedBy=Collections.unmodifiableSet(new TreeSet<>(providedBy));
        Objects.requireNonNull(minimumTier);
    }
}
