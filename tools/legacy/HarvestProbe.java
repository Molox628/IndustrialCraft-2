package ic2.legacy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLServerStartedEvent;

/** Observe registered defaults only, without mining in an existing world. */
@Mod(modid = "ic2_harvest_probe", name = "IC2 machine defaults probe", version = "1",
        dependencies = "required-after:ic2", acceptableRemoteVersions = "*", serverSideOnly = true)
public final class HarvestProbe {
    @Mod.EventHandler
    public void measure(FMLServerStartedEvent event) throws Exception {
        if (!Files.isRegularFile(Paths.get("crafting.scratch"))) return;
        Class<?> type = Class.forName("ic2.core.ref.TeBlock");
        List<String> rows = new ArrayList<>();
        rows.add("block\tdrop\tharvest\trotate\tfacings\trarity");
        for (Object block : type.getEnumConstants()) {
            TreeSet<String> directions = new TreeSet<>();
            for (Object direction : (Iterable<?>)type.getMethod("getSupportedFacings").invoke(block))
                directions.add(((Enum<?>)direction).name());
            rows.add(String.join("\t", ((Enum<?>)block).name(),
                    String.valueOf(type.getMethod("getDefaultDrop").invoke(block)),
                    String.valueOf(type.getMethod("getHarvestTool").invoke(block)),
                    String.valueOf(type.getMethod("allowWrenchRotating").invoke(block)),
                    String.join(",", directions),
                    ((Enum<?>)type.getMethod("getRarity").invoke(block)).name()));
        }
        Files.write(Paths.get("harvest.tsv"), rows, StandardCharsets.UTF_8);
        Files.createFile(Paths.get("crafting.pass"));
    }
}
