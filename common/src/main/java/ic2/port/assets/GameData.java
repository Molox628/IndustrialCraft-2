package ic2.port.assets;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** One complete, verified snapshot per process. An open world never observes a partial update. */
public final class GameData {
    static final String RECIPE = "data/ic2/recipe/";
    static final int FILES = 457;
    private static volatile GameData active;
    private final Map<String, byte[]> files;

    GameData(Map<String, byte[]> verified) {
        if (verified.size() != FILES) throw new IllegalArgumentException("Incomplete IC2 game data");
        files = Map.copyOf(verified);
    }

    private GameData(GameData base, Map<String,byte[]> local) throws IOException {
        var merged = new HashMap<>(base.files);
        MachineImport.override(local,merged);
        CraftingImport.override(local,merged);
        files = Map.copyOf(merged);
    }

    // Read overrides once at startup. Neither the verified ZIP nor the import manifest
    // contains user data. Client resource reloads must not change an open world's rules.
    public static synchronized void activate(LegacyAssets assets) {
        var base = Objects.requireNonNull(assets.snapshot(), "IC2 data has not passed validation");
        if (active != null) return;
        try {
            active = base.withOverrides(assets.pack.getParent().resolveSibling("config").resolve("ic2"));
        } catch (IOException | RuntimeException invalid) {
            System.getLogger("ic2.recipes").log(System.Logger.Level.ERROR,
                    "Rejected config/ic2 recipe overrides, using verified defaults", invalid);
            active = base;
        }
    }

    GameData withOverrides(Path directory) throws IOException {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return this;
        var local = new HashMap<String,byte[]>();
        for (String name : MachineImport.CONFIGS) {
            var path = directory.resolve(name + ".ini");
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) continue;
            try (var stream = Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)) {
                var bytes = stream.readNBytes(1024 * 1024 + 1);
                if (bytes.length > 1024 * 1024) throw new IOException("Oversized IC2 table " + path);
                local.put("assets/ic2/config/" + name + ".ini", bytes);
            }
        }
        return local.isEmpty() ? this : new GameData(this, local);
    }

    public static boolean ready() { return active != null; }
    public static GameData current() { return Objects.requireNonNull(active, "Import IC2 before opening a world"); }

    public static InputStream table(String name) {
        var current = active;
        String path = "ic2/" + name;
        // The test source set contains generated fixtures only when running the local reference suite.
        if (current == null) return GameData.class.getResourceAsStream("/" + path);
        return current.open(path);
    }

    public Set<String> paths() { return files.keySet(); }

    public InputStream open(String path) {
        byte[] bytes = files.get(path);
        return bytes == null ? null : new ByteArrayInputStream(bytes);
    }

    static boolean source(String name) {
        return (name.startsWith("assets/ic2/config/") && name.endsWith(".ini"))
                || (name.startsWith("assets/ic2/guidef/") && name.endsWith(".xml"))
                || name.equals("ic2/core/block/machine/tileentity/TileEntityCanner.class")
                || name.equals("ic2/core/recipe/ScrapboxRecipeManager.class");
    }

    static void convert(Map<String, byte[]> source, Map<String, byte[]> output) throws IOException {
        output.putAll(LayoutImport.convert(source));
        output.putAll(MachineImport.convert(source));
        output.putAll(UuImport.convert(source, output));
        output.putAll(CraftingImport.convert(source));
    }
}
