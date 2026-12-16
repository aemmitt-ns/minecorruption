package minecorruption.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import minecorruption.core.msp430.Msp430;

public final class Architectures {
    private static final Map<String, Architecture> REGISTRY = new LinkedHashMap<>();

    static {
        register(new Msp430());
    }

    private Architectures() {}

    public static void register(Architecture arch) {
        REGISTRY.put(arch.id(), arch);
    }

    public static Architecture get(String id) {
        Architecture a = REGISTRY.get(id);
        if (a == null) throw new IllegalArgumentException("unknown architecture: " + id);
        return a;
    }

    public static Set<String> ids() {
        return REGISTRY.keySet();
    }
}
