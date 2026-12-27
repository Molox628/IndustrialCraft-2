package ic2.port.audio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static ic2.port.audio.AudioPlan.*;
import static org.junit.jupiter.api.Assertions.*;

class AudioPlanTest {
    @EnabledIfEnvironmentVariable(named = "IC2_ORIGINAL_JAR", matches = ".+")
    @Test void originalFilesHaveDistinctPackSafeEventsAndValidAudioHeaders() throws IOException {
        assertEquals(66, FILES.size());
        assertEquals(FILES.size(), new HashSet<>(FILES.values()).size());
        String definitions;
        try (var in = getClass().getResourceAsStream("/assets/ic2/sounds.json")) {
            assertNotNull(in);
            definitions = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        for (String id : FILES.values()) {
            String path = id.equals("treetap") ? "tools/treetap" : id;
            assertTrue(id.matches("[a-z0-9/_-]+"), id);
            assertTrue(definitions.contains("\"" + id + "\""), id);
            assertTrue(definitions.contains("\"ic2:" + path + "\""), id);
            try (var in = getClass().getResourceAsStream("/assets/ic2/sounds/" + path + ".ogg")) {
                assertNotNull(in, path);
                assertEquals("OggS", new String(in.readNBytes(4), StandardCharsets.US_ASCII));
            }
        }
    }

    @Test void standardMachinesDoNotConfuseInterruptionCompletionOrIdle() {
        for (String id : List.of("macerator", "compressor", "extractor", "recycler", "electric_furnace")) {
            assertEquals(START, event(id, false, 0, 1, true));
            assertEquals(-1, event(id, true, 1, 2, true));
            assertEquals(INTERRUPTED, event(id, true, 2, 2, false));
            assertEquals(INTERRUPTED, event(id, true, 2, 0, false));
            assertEquals(-1, event(id, false, 2, 3, true));
            assertEquals(FINISHED, event(id, true, 99, 0, true));
            assertEquals(IDLE, event(id, true, 0, 0, false));
            assertEquals(-1, event(id, false, 0, 0, false));
            assertEquals(START, event(id, true, 0, 1, true));
        }
    }

    @Test void observingLitMachinesDoesNotCreateAnOperationOrAnElectricFurnaceStart() {
        for (String id : List.of("macerator", "extractor", "compressor", "recycler", "electric_furnace")) {
            int partial = event(id, true, 12, 13, true);
            assertEquals(-1, partial);
            assertNotEquals(START, mergeEvent(id, -1, FINISHED));
            assertEquals(IDLE, mergeEvent(id, -1, IDLE));
            assertEquals(START, mergeEvent(id, -1, START));
        }
        assertFalse(furnaceRunning(-1, false, true));
        assertFalse(furnaceRunning(FINISHED, false, true));
        assertTrue(furnaceRunning(-1, true, true));
        assertTrue(observed("iron_furnace"));
        assertNotNull(loop("iron_furnace"));
    }

    @Test void activeSourcesResolveToOriginalFileNames() {
        for (String name : List.of("generator", "geo_generator", "semifluid_generator", "wind_generator",
                "water_generator", "nuclear_reactor", "mass_fabricator", "matter_generator", "teleporter",
                "pump", "miner", "iron_furnace", "terraformer", "electric_furnace", "induction_furnace"))
            assertTrue(FILES.containsKey(loop(name)), name);
        for (String name : List.of("macerator", "compressor", "extractor", "recycler"))
            assertTrue(FILES.containsKey(operation(name)), name);
        for (String name : List.of("electric_furnace", "induction_furnace"))
            for (String phase : List.of("Start", "Loop", "Stop")) assertTrue(FILES.containsKey(furnace(name, phase)));
        assertTrue(FILES.containsKey(INTERRUPT));
        assertTrue(FILES.containsKey(SCRAP));
    }

    @Test void drillAndLaserRespectLegacyThresholdsAndModeGroups() {
        assertTrue(drill(1).endsWith("DrillSoft.ogg"));
        assertTrue(drill(1.01f).endsWith("DrillHard.ogg"));
        assertEquals(drill(-1), drill(2));
        assertEquals(laser(0), laser(3));
        assertEquals(laser(0), laser(4));
        assertEquals(laser(5), laser(7));
        assertTrue(laser(1).endsWith("LowFocus.ogg"));
        assertTrue(laser(2).endsWith("LongRange.ogg"));
        assertTrue(laser(5).endsWith("Scatter.ogg"));
        assertTrue(laser(6).endsWith("Explosive.ogg"));
        for (int i = 0; i < 8; i++) assertTrue(FILES.containsKey(laser(i)));
    }

    @Test void equippedChainsawAlwaysIdlesAndSaberRequiresActiveMode() {
        assertEquals(Hand.SAW, Hand.select("ic2:chainsaw", 0));
        assertEquals(Hand.SAW, Hand.select("ic2:chainsaw", 1));
        assertEquals(Hand.EMPTY, Hand.select("ic2:nano_saber", 0));
        assertEquals(Hand.SABER, Hand.select("ic2:nano_saber", 1));
        assertEquals(Hand.EMPTY, Hand.select("ic2:drill", 1));
        assertTrue(FILES.containsKey(Hand.SABER.loop));
        assertTrue(FILES.containsKey(Hand.SAW.loop));
        assertTrue(FILES.containsKey("Tools/Jetpack/JetpackLoop.ogg"));
        assertTrue(FILES.containsKey("Machines/o-mat.ogg"));
    }

    @Test void experimentalCannersDoNotUseTheClassicCannerSound() {
        for (String id : List.of("canner", "solid_canner", "batbox", "block_cutter", "centrifuge")) {
            assertNull(operation(id));
            assertNull(loop(id));
            assertEquals(-1, event(id, false, 0, 1, true));
        }
    }

    @Test void legacyAttenuationIncludesVolumeAndTheOneBlockReferenceDistance() {
        var normal = new Settings(true, .5, 10, 32);
        assertEquals(12, normal.radius());
        assertEquals(.6, normal.gain(0), 1e-6);
        assertEquals(.6, normal.gain(1), 1e-6);
        assertEquals(.3, normal.gain(6.5), 1e-6);
        assertEquals(.15f, normal.output(normal.gain(6.5)), 1e-6);
        assertEquals(0, normal.gain(12));
        assertEquals(0, normal.gain(13));
        assertFalse(new Settings(true, 1, 16, 6).enabled());
        assertTrue(new Settings(true, 1, 16, 7).enabled());
        assertFalse(new Settings(true, 0, 16, 32).enabled());
        assertFalse(new Settings(false, 1, 16, 32).enabled());
    }

    @Test void oneShotsTakeOneVolumeMultiplierAndKeepFractionalRange() {
        var settings = new Settings(true, .5, 13, 32);
        assertEquals(.5f, settings.oneShot());
        assertEquals(13 * 1.2f, settings.radius(), 0);
        assertEquals(.3f, settings.output(settings.gain(1)), 1e-6);
        assertEquals(0, new Settings(false, 1, 16, 32).oneShot());
        assertEquals(0, new Settings(true, 1, 16, 6).oneShot());
    }

    @Test void itemAndTileEventsTruncateBothHorizontalOffsetsBeforeCheckingTheRadius() {
        assertTrue(eventInRange(20.99, -.99));
        assertTrue(eventInRange(-12.9, 16.3));
        assertFalse(eventInRange(20, -1));
        assertFalse(eventInRange(-21, 0));
        assertFalse(eventInRange(30000000, -30000000));
    }

    @Test void persistentGainsCompareAdjacentSamples() {
        assertTrue(gainChanged(0, .3f));
        assertFalse(gainChanged(.95f, 1f));
        assertFalse(gainChanged(1.05f, 1f));
        assertTrue(gainChanged(.93f, 1f));
        assertTrue(gainChanged(1.07f, 1f));
        assertTrue(gainChanged(.01f, 0));
    }

    @Test void mutingKeepsThePhysicalRadiusButStopsNewAudibleRequests() {
        var audible = new Settings(true, .5, 48, 32);
        var silent = new Settings(true, 0, 48, 32);
        assertEquals(audible.radius(), silent.radius());
        assertTrue(silent.radius() > 32);
        assertFalse(silent.enabled());
        assertEquals(0, silent.oneShot());
        assertEquals(0, silent.gain(1));
        assertEquals(0, silent.output(1));
        assertTrue(gainChanged((float)audible.gain(1), 0));
        assertTrue(gainChanged(0, (float)audible.gain(1)));
    }

    @Test void priorityTruncatesOnlyTheDifferenceAndDiscountsOnlyTheLeftSource() {
        assertEquals(0, compareSources(.501f, false, .499f));
        assertEquals(0, compareSources(.499f, false, .501f));
        assertEquals(-6, compareSources(.5f, true, .5f));
        assertEquals(0, compareSources(.5f, false, .5f));
        assertEquals(12, compareSources(1.2f, false, 1.1f));
    }

    @Test void eighthSourceCompetesForTheLastOfSevenChannelsInHeapOrder() {
        var queue = new PriorityQueue<Float>((a, b) -> compareSources(a, false, b));
        queue.addAll(List.of(.05f, .1f, .15f, .2f, .25f, .3f, .499f, .501f));
        for (int i = 0; i < 6; i++) queue.remove();
        assertEquals(.501f, queue.remove().floatValue());
        assertEquals(.499f, queue.remove().floatValue());
    }

    @Test void overclockedElectricFurnaceKeepsThePendingStartWhenTheBatchEndsInOneTick() {
        assertEquals(START, mergeEvent("electric_furnace", START, FINISHED));
        assertEquals(-1, mergeEvent("electric_furnace", -1, FINISHED));
        assertEquals(IDLE, mergeEvent("electric_furnace", START, IDLE));
        assertEquals(START, mergeEvent("electric_furnace", IDLE, START));
        assertEquals(FINISHED, mergeEvent("macerator", START, FINISHED));
    }

    @Test void electricFurnaceChainsAdjacentBatchesButDoesNotRestartOnPartialProgress() {
        assertTrue(furnaceRunning(START, false, false));
        assertTrue(furnaceRunning(FINISHED, true, true));
        assertTrue(furnaceRunning(START, true, true));
        assertFalse(furnaceRunning(INTERRUPTED, true, true));
        assertFalse(furnaceRunning(-1, false, true));
        assertFalse(furnaceRunning(IDLE, true, true));
        assertFalse(furnaceRunning(-1, true, false));
    }

    @Test void geigerBandUsesUnscaledReactorOutputWhileHeatUsesTheRestOfTheByte() {
        assertNull(geiger(reactorData(0, 12000)));
        assertTrue(geiger(reactorData(199.99, 0)).endsWith("GeigerLowEU.ogg"));
        assertTrue(geiger(reactorData(200, 1000)).endsWith("GeigerMedEU.ogg"));
        assertTrue(geiger(reactorData(399.99, 5000)).endsWith("GeigerMedEU.ogg"));
        assertTrue(geiger(reactorData(400, 6000)).endsWith("GeigerHighEU.ogg"));
        assertEquals(9, reactorData(0, 9999) >> 2);
        assertEquals(255, reactorData(500, Integer.MAX_VALUE));
    }

    @Test void loadedGeneratorSoundFilesMatchTheExperimentalRegistry() throws IOException {
        Path path = Path.of("tools","legacy","effects.tsv");
        if (!Files.exists(path)) path = Path.of("..").resolve(path);
        var rows = Files.readAllLines(path);
        assertEquals(47, rows.size());
        for (String line : rows.subList(1, rows.size())) {
            var row = line.split("\t");
            assertEquals(row[4].equals("-") ? null : row[4], loop(row[0]), row[0]);
        }
    }

    @Test void amplifierFollowsStoredScrapBeforeConsumptionNotGeneratedBonus() {
        assertEquals(0, matterState(true, 100, 5000));
        assertEquals(0, matterState(false, 0, 5000));
        assertEquals(1, matterState(false, 100, 0));
        assertEquals(2, matterState(false, 100, 1));
        assertEquals(2, matterState(false, 100, 5000));
        assertTrue(FILES.containsKey(SCRAP));
    }

    @Test void inductionAcceptsPriorServerCodesWithoutStartingOnHeatAlone() {
        assertFalse(furnaceRunning(-1, false, true));
        assertEquals(START, inductionEvent(1));
        assertTrue(furnaceRunning(inductionEvent(1), false, true));
        assertTrue(furnaceRunning(inductionEvent(1), true, true));
        assertEquals(IDLE, inductionEvent(0));
        assertFalse(furnaceRunning(inductionEvent(0), true, true));
    }

    @Test void onlyTwoFlashMessagesAndTwentyCooldownTicksAreValid() {
        assertTrue(FILES.containsKey(TELE_USE));
        for (int data = -1; data <= 256; data++)
            assertEquals(data >= 0 && data <= 20 || data == 32 || data == 52, teleportSignal(data), "signal "+data);
        assertEquals(20, (FLASH | COOLDOWN) & ~FLASH);
        assertEquals(0, FLASH & ~FLASH);
    }
}
