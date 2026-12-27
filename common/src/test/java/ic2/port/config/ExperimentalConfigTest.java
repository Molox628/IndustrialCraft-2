package ic2.port.config;

import ic2.port.worldgen.WorldRules;
import ic2.port.worldgen.OreVeins;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class ExperimentalConfigTest {
    @Test void freshInstallUsesAllExperimentalDefaults(@TempDir Path folder) throws Exception {
        var config = folder.resolve("config");
        ExperimentalConfig.load(config);
        var generated = Files.readString(config.resolve("IC2.ini"));
        assertEquals(ExperimentalConfig.parse(generated), ExperimentalConfig.entries());
        assertEquals(117, ExperimentalConfig.entries().size());

        // Pin every key and value without tying the defaults to comments, whitespace or order.
        var digest = MessageDigest.getInstance("SHA-256");
        new TreeMap<>(ExperimentalConfig.entries()).forEach((key, value) ->
                digest.update((key + "=" + value + "\n").getBytes(UTF_8)));
        assertEquals("118217a69650ac245d23821a4b1eec74f2cb79c424f3c6c6d10c8feb80eba906",
                HexFormat.of().formatHex(digest.digest()));
        assertFalse(ExperimentalConfig.entries().containsKey("worldgen/copper/additional"));
        assertEquals("1333", ExperimentalConfig.text("balance/uu-values/predefined/IC2:misc_resource#iridium_shard", ""));
        assertEquals("", ExperimentalConfig.text("balance/recyclerWhitelist", "missing"));
        assertEquals(1, ExperimentalConfig.number("balance/energy/generator/nuclear", -1));
        assertTrue(ExperimentalConfig.flag("misc/enableEnetExplosions", false));
    }

    @Test @EnabledIfEnvironmentVariable(named = "IC2_ORIGINAL_JAR", matches = ".+")
    void compareGeneratedFileAgainstLocalReference(@TempDir Path folder) throws Exception {
        ExperimentalConfig.load(folder);
        var generated = Files.readString(folder.resolve("IC2.ini"));
        try (var archive = new ZipFile(System.getenv("IC2_ORIGINAL_JAR"));
             var stream = archive.getInputStream(archive.getEntry("assets/ic2/config/general.ini"))) {
            var reference = new String(stream.readAllBytes(), UTF_8);
            assertEquals(ExperimentalConfig.parse(reference), ExperimentalConfig.parse(generated));
            assertTrue(Collections.disjoint(comments(reference), comments(generated)),
                    "The template must use independently written comments");
        }
    }

    private static Set<String> comments(String ini) {
        return ini.lines().map(String::strip)
                .filter(line -> line.startsWith(";") || line.startsWith("#"))
                .map(line -> line.substring(1).strip()).filter(line -> !line.isEmpty())
                .collect(Collectors.toSet());
    }

    @Test void defaultsAndUserOverrides(@TempDir Path folder) throws Exception {
        ExperimentalConfig.load(folder);
        var ini = folder.resolve("IC2.ini");
        var original = Files.readString(ini);
        String override = "; user settings\r\n[balance / energy / generator]\r\nnuclear = 2.5\r\n"
                + "[misc]\r\nenableEnetExplosions=false\r\n[worldgen/copper]\r\nadditional=yes\r\n"
                + "[balance/SteamKineticGenerator]\r\nrotorlivetime = 1200\r\n[custom]\r\nextra = a=b";
        Files.writeString(ini, override);
        try {
            ExperimentalConfig.load(folder);
            assertEquals(override, Files.readString(ini));
            assertEquals(2.5, ExperimentalConfig.number("balance/energy/generator/nuclear", -1));
            assertFalse(ExperimentalConfig.flag("misc/enableEnetExplosions", true));
            assertTrue(ExperimentalConfig.flag("worldgen/copper/additional", false));
            assertEquals(1200, ExperimentalConfig.number("balance/SteamKineticGenerator/rotorlivetime", -1));
            assertEquals("a=b", ExperimentalConfig.text("custom/extra", ""));
            assertEquals("Experimental", ExperimentalConfig.text("profiles/selected", ""));
            Files.writeString(ini, "[profiles]\nselected = Classic\n");
            assertThrows(IllegalArgumentException.class, () -> ExperimentalConfig.load(folder));
            assertEquals("[profiles]\nselected = Classic\n", Files.readString(ini));
        } finally {
            Files.writeString(ini, original);
            ExperimentalConfig.load(folder);
        }
    }

    private static void readOnlyLoad(Path folder, String text) throws Exception {
        var file = Files.writeString(folder.resolve("IC2.ini"), text);
        var modified = Files.getLastModifiedTime(file);
        ExperimentalConfig.load(folder);
        assertEquals(text, Files.readString(file));
        assertEquals(modified, Files.getLastModifiedTime(file));
    }

    @Test void oldOreSwitchesRequireCopperMarkerAndCanOnlyDisable(@TempDir Path folder) throws Exception {
        try {
            readOnlyLoad(folder, "[worldgen]\ntinOre=false\nleadOre=false\nuraniumOre=false");
            assertTrue(WorldRules.Ore.TIN.settings().active());
            assertEquals("false", ExperimentalConfig.text("worldgen/tinOre", ""));
            readOnlyLoad(folder, "[worldgen]\nCopperOre=false\ntinOre=0");
            assertTrue(WorldRules.Ore.TIN.settings().active());
            readOnlyLoad(folder, "[ worldgen ]\r\n copperOre = TrUe \r\n tinOre = FALSE \r\n"
                    + "leadOre = true\r\nuraniumOre = 1\r\n[worldgen / tin]\r\nenabled=true\r\n"
                    + "[worldgen / lead]\r\nenabled=false\r\n");
            assertTrue(ExperimentalConfig.flag("worldgen/copper/enabled", false));
            assertFalse(ExperimentalConfig.entries().containsKey("worldgen/copper/additional"));
            var deposits = java.util.Arrays.stream(WorldRules.Ore.values()).map(WorldRules.Ore::settings).toList();
            assertTrue(deposits.stream().noneMatch(WorldRules.Deposit::active));
            assertFalse(OreVeins.populate(deposits,42,0,0,63,319,(index,x,y,z) -> fail("Disabled vein")));
            for (String id : new String[]{"copper","tin","uranium","lead"})
                assertFalse(ExperimentalConfig.entries().containsKey("worldgen/" + id + "Ore"));
            readOnlyLoad(folder, "[worldgen]\ncopperOre=0\ntinOre=false\ntinOre=TRUE\n[worldgen / copper]\nadditional=true");
            assertFalse(WorldRules.Ore.COPPER.settings().active());
            assertTrue(WorldRules.Ore.TIN.settings().active());
            readOnlyLoad(folder, "[worldgen / copper]\nadditional=true");
            assertTrue(WorldRules.Ore.COPPER.settings().active());
            assertTrue(WorldRules.Ore.LEAD.settings().active());
            assertTrue(WorldRules.Ore.URANIUM.settings().active());
        } finally {
            ExperimentalConfig.load(folder.resolve("restore"));
        }
    }

    @Test void oldSoundSwitchesSurviveVolumeEditsWithoutRewritingKeys(@TempDir Path folder) throws Exception {
        try {
            String old = "[misc]\r\nenableIc2Audio=TrUe\r\nmaxAudioSourceCount=7\r\nmaxAudioSourceCount=14\r\n"
                    + "[audio]\r\nenabled=false\r\nmaxSourceCount=50\r\nvolume = 0.25  # keep\r\n"
                    + "[worldgen]\r\ncopperOre=false\r\nleadOre=false";
            readOnlyLoad(folder, old);
            assertTrue(ExperimentalConfig.flag("audio/enabled", false));
            assertEquals(14, ExperimentalConfig.number("audio/maxSourceCount", -1));
            assertFalse(ExperimentalConfig.entries().containsKey("misc/enableIc2Audio"));
            assertFalse(ExperimentalConfig.entries().containsKey("misc/maxAudioSourceCount"));
            assertEquals(.25, ExperimentalConfig.number("audio/volume", -1));
            assertFalse(WorldRules.Ore.LEAD.settings().active());
            AudioVolumeFile.save(folder, .5f);
            var ini = folder.resolve("IC2.ini");
            assertEquals(old.replace("0.25", "0.50"), Files.readString(ini));
            ExperimentalConfig.load(folder);
            assertTrue(ExperimentalConfig.flag("audio/enabled", false));
            assertEquals(14, ExperimentalConfig.number("audio/maxSourceCount", -1));
            assertEquals(.5, ExperimentalConfig.number("audio/volume", -1));
            assertFalse(WorldRules.Ore.LEAD.settings().active());
            for (String flag : new String[]{"0", "1", "yes", "false", ""}) {
                readOnlyLoad(folder, "[audio]\nenabled=true\n[misc]\nenableIc2Audio=" + flag);
                assertFalse(ExperimentalConfig.flag("audio/enabled", true));
                assertEquals(32, ExperimentalConfig.number("audio/maxSourceCount", -1));
                assertTrue(WorldRules.Ore.LEAD.settings().active());
            }
            readOnlyLoad(folder, "[misc]\nenableIC2Audio=false\nMaxAudioSourceCount=6");
            assertTrue(ExperimentalConfig.flag("audio/enabled", false));
            assertEquals(32, ExperimentalConfig.number("audio/maxSourceCount", -1));
        } finally {
            ExperimentalConfig.load(folder.resolve("restore"));
        }
    }

    @Test void oldSourceLimitParsingIsIsolatedPerLoad(@TempDir Path folder) throws Exception {
        try {
            for (String[] row : new String[][]{{"0","0"}, {"1","1"}, {"-2","-2"}, {"13.9","13"},
                    {"1,004","1004"}, {"11 # old","11"}, {"1E2","100"}, {"1e2","1"},
                    {"invalid","42"}, {"NaN","42"}, {"","42"}}) {
                readOnlyLoad(folder, "[misc]\nmaxAudioSourceCount=" + row[0] + "\n[audio]\nmaxSourceCount=42");
                assertEquals(row[1], ExperimentalConfig.text("audio/maxSourceCount", ""), row[0]);
            }
            readOnlyLoad(folder, "[misc]\nmaxAudioSourceCount=bad");
            assertEquals(32, ExperimentalConfig.number("audio/maxSourceCount", -1));
            var previous = ExperimentalConfig.entries();
            Files.writeString(folder.resolve("IC2.ini"), "[misc]\nmaxAudioSourceCount=5\n[profiles]\nselected=Classic");
            assertThrows(IllegalArgumentException.class, () -> ExperimentalConfig.load(folder));
            assertEquals(previous, ExperimentalConfig.entries());
            readOnlyLoad(folder, "");
            assertEquals(117, ExperimentalConfig.entries().size());
            assertEquals(32, ExperimentalConfig.number("audio/maxSourceCount", -1));
            assertTrue(ExperimentalConfig.flag("audio/enabled", false));
        } finally {
            ExperimentalConfig.load(folder.resolve("restore"));
        }
    }
}
