package radio.api;

import java.util.List;
import java.util.Set;
import net.minecraft.resources.Identifier;
import radio.RadioCatalog.Mode;

/** Version 1, invoked before any radio item or block is registered. Install on both ends. */
public interface ModelExtension {
    int API_VERSION=1;
    int apiVersion();
    void register(Registrar registrar);
    @FunctionalInterface interface Registrar { void add(Spec model); }
    record Spec(Identifier id,String maker,String label,boolean handheld,List<Double> watts,Set<Mode> modes,Set<String> bands) {}
}
