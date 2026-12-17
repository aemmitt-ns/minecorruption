package minecorruption.mod;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import minecorruption.core.Architecture;
import minecorruption.core.Architectures;
import minecorruption.core.Firmware;
import minecorruption.core.IntelHex;
import net.fabricmc.fabric.api.resource.v1.reloader.SimpleReloadListener;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.Resource;

/**
 * Firmware from datapacks: {@code data/<namespace>/minecorruption/firmware/<arch>/<name>.s} (assembly)
 * or {@code .hex} (Intel HEX) becomes firmware {@code <namespace>:<name>}. A {@code .hex} file may have a
 * {@code .sym} file beside it (the output of {@code nm}) to give the debugger names. Any firmware may have a
 * {@code .hints} file beside it: hints separated by lines of "---", given out by the debugger's hint command.
 */
public final class FirmwareRegistry extends SimpleReloadListener<Map<Identifier, FirmwareRegistry.Entry>> {
    /** {@code source} is the assembly text, for the in-game editor; null for firmware that arrived already built. */
    public record Entry(Architecture arch, Firmware firmware, int hash, String source) {}

    private static final String ROOT = "minecorruption/firmware";
    private static volatile Map<Identifier, Entry> entries = Map.of();

    private static volatile int generation;

    /** Goes up every time firmware is reloaded, so that computers can tell theirs may have changed. */
    public static int generation() {
        return generation;
    }

    public static Entry get(Identifier id) {
        return entries.get(id);
    }

    public static Set<Identifier> ids() {
        return entries.keySet();
    }

    @Override protected Map<Identifier, Entry> prepare(PreparableReloadListener.SharedState state) {
        Map<Identifier, Entry> found = new TreeMap<>();
        Map<Identifier, Resource> files = state.resourceManager().listResources(ROOT,
                id -> id.getPath().matches(".*\\.(s|hex|sym|hints)"));
        for (Map.Entry<Identifier, Resource> file : files.entrySet()) {
            if (file.getKey().getPath().endsWith(".sym") || file.getKey().getPath().endsWith(".hints")) continue;
            // path is minecorruption/firmware/<arch>/<name>.<ext>
            String[] parts = file.getKey().getPath().substring(ROOT.length() + 1).split("/");
            if (parts.length != 2) {
                Minecorruption.LOG.warn("Ignoring {}: expected {}/<arch>/<name>", file.getKey(), ROOT);
                continue;
            }
            String name = parts[1].substring(0, parts[1].lastIndexOf('.'));
            try (InputStream in = file.getValue().open()) {
                byte[] bytes = in.readAllBytes();
                String text = new String(bytes, StandardCharsets.UTF_8);
                Architecture arch = Architectures.get(parts[0]);
                Firmware firmware;
                if (parts[1].endsWith(".hex")) {
                    firmware = IntelHex.parse(text);
                    Resource symbols = files.get(file.getKey().withPath(path -> path.substring(0, path.length() - 4) + ".sym"));
                    if (symbols != null) {
                        try (InputStream sym = symbols.open()) {
                            firmware = firmware.withSymbols(Firmware.parseSymbols(new String(sym.readAllBytes(), StandardCharsets.UTF_8)));
                        }
                    }
                } else {
                    firmware = arch.assemble(text);
                }
                Resource hints = files.get(file.getKey().withPath(path -> path.substring(0, path.lastIndexOf('.')) + ".hints"));
                if (hints != null) {
                    try (InputStream h = hints.open()) {
                        firmware = firmware.withHints(Firmware.parseHints(new String(h.readAllBytes(), StandardCharsets.UTF_8)));
                    }
                }
                Identifier id = Identifier.fromNamespaceAndPath(file.getKey().getNamespace(), name);
                found.put(id, new Entry(arch, firmware, Arrays.hashCode(bytes), parts[1].endsWith(".s") ? text : null));
            } catch (IOException | RuntimeException e) {
                Minecorruption.LOG.error("Could not load firmware {}: {}", file.getKey(), e.getMessage());
            }
        }
        return found;
    }

    @Override protected void apply(Map<Identifier, Entry> found, PreparableReloadListener.SharedState state) {
        entries = Map.copyOf(found);
        generation++;
        Minecorruption.LOG.info("Loaded {} firmware image(s): {}", found.size(), found.keySet());
    }
}
