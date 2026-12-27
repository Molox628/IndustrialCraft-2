package ic2.port.assets;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static ic2.port.assets.LegacyAssets.Result.*;
import static org.junit.jupiter.api.Assertions.*;

final class GameDataTest {
    @TempDir Path home;

    @Test void emptyOrPartialInputsCannotStartAServer() throws Exception {
        var server = LegacyAssets.server(home);
        assertEquals(MISSING, server.prepare(null));
        assertNull(server.snapshot());
        Files.write(server.folder.resolve("incomplete.jar"), new byte[2]);
        assertEquals(WRONG_FILE, server.prepare(null));
        assertFalse(Files.exists(server.pack));
        assertNull(server.snapshot());
        assertThrows(IOException.class, () -> CraftingImport.convert(Map.of()));
        assertThrows(IOException.class, () -> MachineImport.convert(Map.of()));
        assertThrows(IOException.class, () -> LayoutImport.convert(Map.of()));
    }

    @Test @RequiresImport void clientAndServerHaveExactlyTheSameData() throws Exception {
        byte[] bytes = Files.readAllBytes(Path.of(System.getenv("IC2_ORIGINAL_JAR")));
        var server = LegacyAssets.server(home);
        var client = new LegacyAssets(home);
        assertEquals(READY, client.prepare(() -> bytes));
        assertEquals(READY, server.prepare(() -> bytes));
        assertNotEquals(client.pack, server.pack);
        var a = server.snapshot();
        var b = client.snapshot();
        assertEquals(457, a.paths().size());
        assertEquals(451, a.paths().stream().filter(p -> p.startsWith(GameData.RECIPE)).count());
        assertEquals(a.paths(), b.paths());
        try (var archive = new ZipFile(server.pack.toFile())) {
            assertEquals(457, archive.size());
            for (String name : a.paths()) {
                assertTrue(name.endsWith(".tsv") || name.endsWith(".json"));
                try (var serverData = a.open(name); var clientData = b.open(name);
                     var fixture = getClass().getResourceAsStream("/" + name)) {
                    byte[] contents = serverData.readAllBytes();
                    assertArrayEquals(contents, clientData.readAllBytes(), name);
                    assertArrayEquals(contents, fixture.readAllBytes(), name);
                }
            }
        }
        assertNull(a.open("assets/ic2/sounds.json"));
        assertNull(a.open("../ic2/guidef.tsv"));
    }

    @Test @RequiresImport void localTablesReplaceWholeGroupsWithoutModifyingOfflineCache() throws Exception {
        var server = LegacyAssets.server(home);
        assertEquals(READY,server.prepare(() -> Files.readAllBytes(Path.of(System.getenv("IC2_ORIGINAL_JAR")))));
        byte[] zip = Files.readAllBytes(server.pack);
        var directory = Files.createDirectories(home.resolve("config/ic2"));
        var extractor = directory.resolve("extractor.ini");
        Files.writeString(extractor,"; replacement\nminecraft:paper*2=minecraft:feather*3\n");
        Files.writeString(directory.resolve("shaped_recipes.ini"),"\"P\" P:minecraft:paper = minecraft:feather*2\n");
        Files.writeString(directory.resolve("furnace.ini"),"minecraft:feather = minecraft:paper*3 @xp:0.125\n");
        Files.writeString(directory.resolve("block_cutter_late.ini"),"");
        Files.writeString(directory.resolve("uu_recipes.ini"),"\"U  |   |   \" U:ic2:misc_resource#matter = minecraft:paper*2\n");
        var offline = LegacyAssets.server(home);
        assertEquals(READY,offline.prepare(null));
        var original = offline.snapshot();
        var changed = original.withOverrides(directory);
        String rows = text(changed,"ic2/machine-recipes.tsv");
        assertTrue(rows.contains("extractor\t0\tminecraft:paper*2\t\tminecraft:feather*3"));
        assertFalse(rows.contains("extractor\t0\tic2:resin"));
        assertTrue(rows.contains("block_cutter\t0\tminecraft:spruce_log"));
        assertFalse(rows.contains("block_cutter\t0\tminecraft:oak_log"));
        assertTrue(rows.contains("electric_furnace\t0\tminecraft:feather*1\t\tminecraft:paper*3\t0\t0.125"));
        assertTrue(rows.contains("electric_furnace\t0\tminecraft:clay_ball"));
        assertFalse(rows.contains("electric_furnace\t0\tic2:resin"));
        assertNull(changed.open(GameData.RECIPE + "macerator.json"));
        assertNotNull(changed.open(GameData.RECIPE + "special/dye_quantum.json"));
        assertTrue(text(changed,GameData.RECIPE + "vanilla_feather.json").contains("minecraft:paper"));
        assertTrue(text(changed,GameData.RECIPE + "smelt_feather.json").contains("0.125"));
        assertEquals("U........\tminecraft:paper\t2\n",text(changed,"ic2/legacy-assembly.tsv"));
        assertNotNull(changed.open(GameData.RECIPE + "fertilizer.json"));
        Files.writeString(directory.resolve("shapeless_recipes.ini"),"minecraft:paper = minecraft:feather\n");
        var both = original.withOverrides(directory);
        assertNull(both.open(GameData.RECIPE + "fertilizer.json"));
        assertTrue(text(both,GameData.RECIPE + "vanilla_feather_2.json").contains("ingredients"));
        var washer = directory.resolve("ore_washer.ini");
        Files.writeString(washer,"minecraft:paper = minecraft:feather\n");
        assertThrows(IOException.class, () -> original.withOverrides(directory));
        Files.writeString(washer,"minecraft:paper = minecraft:feather @fluid:500\n");
        assertTrue(text(original.withOverrides(directory),"ic2/machine-recipes.tsv")
                .contains("ore_washing_plant\t0\tminecraft:paper*1\t\tminecraft:feather*1\t500"));
        Files.writeString(extractor,"minecraft:paper = minecraft:paper*2\n");
        assertThrows(IOException.class, () -> original.withOverrides(directory));
        Files.writeString(extractor,"");
        assertFalse(text(original.withOverrides(directory),"ic2/machine-recipes.tsv").contains("\textractor\t"));
        Files.writeString(extractor,"broken");
        assertThrows(IOException.class, () -> original.withOverrides(directory));
        Files.delete(extractor);
        assertTrue(text(original.withOverrides(directory),"ic2/machine-recipes.tsv").contains("extractor\t0\tic2:resin"));
        assertArrayEquals(zip,Files.readAllBytes(server.pack));
        assertTrue(offline.validPack());
    }

    private static String text(GameData data, String path) throws IOException {
        try (var stream = data.open(path)) {
            return new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    @Test @RequiresImport void oneChangedSlotRejectsTheWholeCacheAndCanBeRecovered() throws Exception {
        byte[] bytes = Files.readAllBytes(Path.of(System.getenv("IC2_ORIGINAL_JAR")));
        var first = LegacyAssets.server(home);
        assertEquals(READY, first.prepare(() -> bytes));
        var data = first.snapshot();
        var original = Files.readAllBytes(first.pack);
        try (var zip = new ZipOutputStream(Files.newOutputStream(first.pack))) {
            for (String name : data.paths()) {
                zip.putNextEntry(new ZipEntry(name));
                try (var stream = data.open(name)) {
                    byte[] entry = stream.readAllBytes();
                    if (name.equals("ic2/guidef.tsv")) entry[entry.length - 3] ^= 1;
                    zip.write(entry);
                }
                zip.closeEntry();
            }
        }
        var server = LegacyAssets.server(home);
        assertEquals(MISSING, server.prepare(null));
        assertNull(server.snapshot());
        Files.write(server.folder.resolve(LegacyAssets.FILENAME), bytes);
        assertEquals(READY, server.prepare(() -> fail("must prefer the local file")));
        assertArrayEquals(original, Files.readAllBytes(server.pack));
        assertTrue(server.validPack());
    }
}
