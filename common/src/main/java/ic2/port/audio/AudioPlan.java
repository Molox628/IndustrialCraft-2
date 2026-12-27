package ic2.port.audio;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Sound files are keyed by their original IC2 paths. The manifest maps them to valid modern resource IDs. */
final class AudioPlan {
    static final Map<String, String> FILES = loadFiles();
    static final String INTERRUPT = "Machines/InterruptOne.ogg";
    static final String SCRAP = "Generators/MassFabricator/MassFabScrapSolo.ogg";

    private static Map<String, String> loadFiles() {
        var in = AudioPlan.class.getResourceAsStream("/ic2/audio.tsv");
        if (in == null) throw new IllegalStateException("Missing IC2 audio manifest");
        var files = new LinkedHashMap<String, String>();
        try (var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                String[] columns = line.split("\t");
                if (columns.length != 2 || files.put(columns[0], columns[1]) != null)
                    throw new IllegalStateException("Invalid IC2 audio entry " + line);
            }
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
        return Collections.unmodifiableMap(files);
    }

    enum Hand {
        EMPTY(null), SAW("Tools/Chainsaw/ChainsawIdle.ogg"), SABER("Tools/Nanosabre/NanosabreIdle.ogg");
        final String loop;
        Hand(String loop) { this.loop = loop; }
        static Hand select(String id, int mode) {
            return switch (id) {
                case "ic2:chainsaw" -> SAW;
                case "ic2:nano_saber" -> mode == 1 ? SABER : EMPTY;
                default -> EMPTY;
            };
        }
    }

    static String drill(float hardness) {
        return hardness > 1 || hardness < 0 ? "Tools/Drill/DrillHard.ogg" : "Tools/Drill/DrillSoft.ogg";
    }

    static String laser(int mode) {
        return "Tools/MiningLaser/MiningLaser" + switch (mode) {
            case 1 -> "LowFocus";
            case 2 -> "LongRange";
            case 5, 7 -> "Scatter";
            case 6 -> "Explosive";
            default -> "";
        } + ".ogg";
    }

    static String operation(String name) {
        return switch (name) {
            case "macerator" -> "Machines/MaceratorOp.ogg";
            case "extractor" -> "Machines/ExtractorOp.ogg";
            case "compressor" -> "Machines/CompressorOp.ogg";
            case "recycler" -> "Machines/RecyclerOp.ogg";
            // Experimental Canner and SolidCanner return null for both sounds.
            default -> null;
        };
    }

    static String furnace(String name, String phase) {
        return switch (name) {
            case "electric_furnace" -> "Machines/Electro Furnace/ElectroFurnace" + phase + ".ogg";
            case "induction_furnace" -> "Machines/Induction Furnace/Induction" + phase + ".ogg";
            default -> null;
        };
    }

    static String loop(String name) {
        return switch (name) {
            case "generator" -> "Generators/GeneratorLoop.ogg";
            case "geo_generator", "semifluid_generator" -> "Generators/GeothermalLoop.ogg";
            case "wind_generator" -> "Generators/WindGenLoop.ogg";
            case "water_generator" -> "Generators/WatermillLoop.ogg";
            case "nuclear_reactor" -> "Generators/NuclearReactor/NuclearReactorLoop.ogg";
            case "mass_fabricator", "matter_generator" -> "Generators/MassFabricator/MassFabLoop.ogg";
            case "teleporter" -> "Machines/Teleporter/TeleChargedLoop.ogg";
            case "pump" -> "Machines/PumpOp.ogg";
            case "miner" -> "Machines/MinerOp.ogg";
            case "iron_furnace" -> "Machines/IronFurnaceOp.ogg";
            case "terraformer" -> "Terraformers/TerraformerGenericloop.ogg";
            default -> furnace(name, "Loop");
        };
    }

    static boolean observed(String name) {
        return loop(name) != null || operation(name) != null || name.equals("coke_kiln");
    }

    // TileEntityStandardMachine.updateEntityServer events 0..3.
    static final int START = 0, INTERRUPTED = 1, FINISHED = 2, IDLE = 3;
    static int event(String name, boolean wasActive, int before, int after, boolean running) {
        if (operation(name) == null && !name.equals("electric_furnace")) return -1;
        if (!running) return wasActive ? (before > 0 ? INTERRUPTED : IDLE) : -1;
        if (before == 0) return START;
        return after == 0 ? FINISHED : -1;
    }

    static final String TELE_USE = "Machines/Teleporter/TeleUse.ogg";
    static final int COOLDOWN = 20;
    static final int FLASH = 32;

    // The arrival and the departure markers also carry the receiving pad's cooldown.
    static boolean teleportSignal(int data) {
        return data >= 0 && data <= COOLDOWN || data == FLASH || data == (FLASH | COOLDOWN);
    }

    static int matterState(boolean paused, int eu, int scrap) {
        return paused || eu <= 0 ? 0 : scrap > 0 ? 2 : 1;
    }

    // Keep block event 118 compatible with servers that send periodic running updates.
    static int inductionEvent(int code) {
        return code == 1 ? START : IDLE;
    }

    // The legacy Geiger compares the raw reactor output (unscaled EU/t divided by five).
    // Clientbound block event data is one byte. Six bits hold thousands of hull heat.
    static int reactorData(double rawEuPerTick, int heat) {
        int band = rawEuPerTick <= 0 ? 0 : rawEuPerTick < 200 ? 1 : rawEuPerTick < 400 ? 2 : 3;
        return Math.clamp(heat / 1000, 0, 63) << 2 | band;
    }

    static String geiger(int data) {
        return switch (data & 3) {
            case 1 -> "Generators/NuclearReactor/GeigerLowEU.ogg";
            case 2 -> "Generators/NuclearReactor/GeigerMedEU.ogg";
            case 3 -> "Generators/NuclearReactor/GeigerHighEU.ogg";
            default -> null;
        };
    }

    // Item and tile events in 2.8.222 use a 20-block horizontal gate, after truncation.
    static boolean eventInRange(double dx, double dz) {
        long x = (int) dx, z = (int) dz;
        return x * x + z * z <= 400;
    }

    // AudioSourceClient compares consecutive real gains, even if the device volume did not change.
    static boolean gainChanged(float previous, float current) {
        return current <= 0 || Math.abs(previous / current - 1f) > .06;
    }

    // Electric furnaces intentionally ignore event 2. A one-tick recipe produces
    // both START and FINISHED between two client ticks and must keep the start cue.
    static int mergeEvent(String name, int pending, int incoming) {
        return name.equals("electric_furnace") && incoming == FINISHED ? pending : incoming;
    }

    // A completed batch can flow straight into the next. Only an interruption
    // or an idle packet stops the electric furnace. Heat alone never starts induction.
    static boolean furnaceRunning(int event, boolean previous, boolean lit) {
        return switch (event) {
            case START -> true;
            case INTERRUPTED, IDLE -> false;
            default -> lit && previous;
        };
    }

    // Legacy heap comparisons discount only the left operand, then truncate the difference.
    // This is intentionally asymmetric and must not be used for sorting.
    static int compareSources(float gain, boolean culled, float otherGain) {
        float adjusted = culled ? gain * .9f : gain;
        return (int)((adjusted - otherGain) * 128f);
    }

    record Settings(boolean enabled, double volume, double fadeDistance, int sourceCount) {
        Settings {
            volume = Math.clamp(volume, 0, 1);
            enabled &= sourceCount > 6 && volume > 0 && fadeDistance > 0;
        }
        // Muting a live source does not change its physical range.
        double radius() { return 1.2f * (float)fadeDistance; }

        // Quick sounds get the IC2 volume only once. Their native linear attenuation
        // is separate from the block occlusion applied to persistent sources.
        float oneShot() { return enabled ? (float)volume : 0; }

        // AudioSourceClient uses a one-block reference distance and 1.2 default source gain.
        double gain(double distance) {
            if (!enabled || distance > radius()) return 0;
            float max = (float)radius();
            float falloff = distance <= 1 ? 1 : 1 - ((float)distance - 1) / (max - 1);
            return Math.max(0, falloff * 1.2f * (float)volume);
        }
        float output(double gain) { return (float)(volume * Math.clamp(gain, 0, 1)); }
    }

    private AudioPlan() {}
}
