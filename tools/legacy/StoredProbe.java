package ic2.legacy;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLServerStartedEvent;

/** Invoke the real drop hook on isolated instances, never on a placed block or the registry dummy. */
@Mod(modid = "ic2_storage_probe", name = "IC2 storage experiment", version = "1",
        dependencies = "required-after:ic2", acceptableRemoteVersions = "*", serverSideOnly = true)
public final class StoredProbe {
    private static Object storage(Object machine) throws ReflectiveOperationException {
        for (Class<?> c = machine.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField("energy");
                field.setAccessible(true);
                return field.get(machine);
            } catch (NoSuchFieldException inherited) {
                // Some machines inherit the energy component.
            }
        }
        throw new NoSuchFieldException("energy");
    }

    @Mod.EventHandler
    public void start(FMLServerStartedEvent event) throws Exception {
        if (!Files.isRegularFile(Paths.get("crafting.scratch"))) return;
        Class<?> type = Class.forName("ic2.core.ref.TeBlock");
        java.lang.reflect.Method drops = Class.forName("ic2.core.block.TileEntityBlock")
                .getDeclaredMethod("getSelfDrops", int.class, boolean.class);
        drops.setAccessible(true);
        List<String> rows = new ArrayList<>();
        rows.add("block\twrench\tstart\tdrop\teu");
        for (Object block : type.getEnumConstants()) {
            String id = ((Enum<?>)block).name();
            if (!id.matches("batbox|cesu|mfe|mfsu|chargepad_.*|advanced_miner")) continue;
            for (double eu : new double[]{1000, 1001, 800.8, .8, 1}) {
                Object machine = ((Class<?>)type.getMethod("getTeClass").invoke(block)).newInstance();
                Object energy = storage(machine);
                energy.getClass().getMethod("addEnergy", double.class).invoke(energy, eu);
                for (boolean wrench : new boolean[]{false, true}) {
                    Object item = ((List<?>)drops.invoke(machine, 0, wrench)).get(0);
                    Object tag = item.getClass().getMethod("func_77978_p").invoke(item);
                    Object value = tag == null ? 0.0
                            : tag.getClass().getMethod("func_74769_h", String.class).invoke(tag, "energy");
                    int drop = (Integer)item.getClass().getMethod("func_77960_j").invoke(item);
                    rows.add(id + "\t" + wrench + "\t" + eu + "\t" + drop + "\t" + value);
                }
            }
        }
        Files.write(Paths.get("retained.tsv"), rows, StandardCharsets.UTF_8);
        Files.createFile(Paths.get("crafting.pass"));
    }
}
