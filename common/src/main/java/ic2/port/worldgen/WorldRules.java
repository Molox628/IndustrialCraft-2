package ic2.port.worldgen;

import ic2.port.config.ExperimentalConfig;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/** New chunks only. IC2 reads these settings at startup. No persistent world data is modified. */
public final class WorldRules {
    private static final int MAX_ATTEMPTS = 256;

    private WorldRules() {}

    // Forge 14.23.5.2859 GameRegistry.generateWorld, followed by Ic2WorldDecorator.generate's five seeds.
    public enum Stream {
        RUBBER, COPPER, TIN, URANIUM, LEAD;

        public Random random(long world, int chunkX, int chunkZ) {
            var generator = new Random(world);
            long x = generator.nextLong() >> 3, z = generator.nextLong() >> 3;
            generator.setSeed((x * chunkX + z * chunkZ) ^ world);
            for (int i = 0; i < ordinal(); i++) generator.nextLong();
            generator.setSeed(generator.nextLong());
            return generator;
        }
    }

    public enum Distribution {
        UNIFORM, TRIANGLE, RAMP, REVRAMP, SMOOTH;

        int sample(Random random, int span) {
            return switch (this) {
                case UNIFORM -> random.nextInt(span);
                case TRIANGLE -> random.nextInt(span / 2 + 1) + random.nextInt(span - span / 2);
                case RAMP -> span - 1 - (int)Math.sqrt(random.nextInt(span * span));
                case REVRAMP -> (int)Math.sqrt(random.nextInt(span * span));
                case SMOOTH -> {
                    int a = (span * 4 + 6) / 7;
                    int b = ((span - a + 1) * 2 + 2) / 3;
                    yield random.nextInt(a) + random.nextInt(b) + random.nextInt(span - a - b + 2);
                }
            };
        }
    }

    // Decoration order differs from random stream order in Ic2WorldDecorator.
    public enum Ore {
        COPPER(15,10,68,Distribution.SMOOTH), LEAD(8,4,64,Distribution.UNIFORM),
        TIN(25,6,40,Distribution.UNIFORM), URANIUM(20,3,64,Distribution.UNIFORM);

        private final int count, size, max;
        private final Distribution distribution;

        Ore(int count,int size,int max,Distribution distribution) {
            this.count=count;
            this.size=size;
            this.max=max;
            this.distribution=distribution;
        }

        public String id() { return name().toLowerCase(Locale.ROOT); }

        public Deposit settings() {
            String path="worldgen/"+id()+"/";
            boolean enabled=ExperimentalConfig.flag(path+"enabled",true)
                    && (this!=COPPER || ExperimentalConfig.flag(path+"additional",false));
            Distribution profile=distribution;
            for (var value:Distribution.values()) {
                if (value.name().equalsIgnoreCase(ExperimentalConfig.text(path+"distribution",""))) profile=value;
            }
            return new Deposit(Stream.valueOf(name()), enabled,
                    integer(path+"count",count,Integer.MAX_VALUE), integer(path+"size",size,40),
                    integer(path+"minHeight",0,4096), integer(path+"maxHeight",max,4096),
                    profile, ExperimentalConfig.flag("worldgen/normalizeHeight",true),
                    factor("worldgen/oreDensityFactor",Integer.MAX_VALUE));
        }
    }

    public record Deposit(Stream stream, boolean enabled, int count, int size, int min, int max,
                          Distribution distribution, boolean normalize, float density) {
        public boolean active() { return enabled && count>0 && size>0 && density>0; }

        public Band band(int sea, int maxY) {
            if (maxY < 0) return new Band(0, 0, 0, distribution);
            long base = normalize ? Math.max(0L, (long) sea + 1) : 64;
            // getMaxY() already denotes the last block, equivalent to legacy worldHeight - 1.
            int low = Math.clamp(min * base / 64, 0, maxY);
            long requested = max * base / 64;
            // IC2 Util.limit tests the lower bound first. At the ceiling this allows
            // [maxY, maxY+1) but a higher requested end leaves no possible anchor.
            long high = requested <= low + 1L ? low + 1L : Math.min(requested, maxY);
            long span = high - low;
            // Ramp distributions square the span to obtain an int random bound.
            if (span == 0 || high > Integer.MAX_VALUE || span * span > Integer.MAX_VALUE)
                return new Band(low, low, 0, distribution);
            // Scale the configured count before drawing. Only the resulting work is capped.
            return new Band(low, (int) high, count*(density*base)/64f, distribution);
        }
    }

    /** Configured ranges apply to the sample position, not every voxel of the vein. */
    public record Band(int min, int max, float mean, Distribution distribution) {
        public int attempts(Random random) {
            if (max <= min) return 0;
            return Math.clamp(Math.round(random.nextGaussian()*Math.sqrt(mean)+mean),0,MAX_ATTEMPTS);
        }
        public int height(Random random) {
            if (max <= min) throw new IllegalStateException("Empty ore height interval");
            return min+distribution.sample(random,max-min);
        }
    }

    public record Grove(boolean enabled, float density, Set<String> blacklist) {
        @FunctionalInterface
        public interface Planting {
            /** Coordinates are absolute. Growth must use the same stream as candidate selection. */
            boolean plant(int x, int z, Random random);
        }

        public static Grove settings() {
            var blacklist=Arrays.stream(ExperimentalConfig.text("worldgen/rubberTreeBlacklist","").split(","))
                    .map(String::strip).filter(s -> !s.isEmpty()).map(name -> switch (name) {
                        case "0" -> "minecraft:overworld";
                        case "-1" -> "minecraft:the_nether";
                        case "1" -> "minecraft:the_end";
                        default -> name;
                    }).collect(Collectors.toUnmodifiableSet());
            return new Grove(ExperimentalConfig.flag("worldgen/rubberTree",true),
                    factor("worldgen/treeDensityFactor",8*MAX_ATTEMPTS),blacklist);
        }

        public boolean active(String dimension) { return enabled && density>0 && !blacklist.contains(dimension); }

        /** Four bit masks, one bit per corner. A swamp may also be a forest. */
        public int attempts(Random random, int swamps, int woods) {
            return Math.min(MAX_ATTEMPTS,budget(random,swamps,woods));
        }

        // A failed planting spends four points (one try and a penalty of three).
        // Even a single corner of weight one saturates this budget at density 8*MAX_ATTEMPTS.
        private int budget(Random random, int swamps, int woods) {
            int weight=0;
            for (int bit=1; bit<=8; bit<<=1) {
                if ((swamps & bit)!=0) weight+=random.nextInt(10)+5;
                if ((woods & bit)!=0) weight+=random.nextInt(5)+1;
            }
            int count=Math.min(4*MAX_ATTEMPTS,Math.round(weight*density)/2);
            return count>0 && random.nextInt(100)<count ? count : 0;
        }

        /** The original decorator owns a 16x16 square starting eight blocks inside the chunk. */
        public boolean populate(long seed, int chunkX, int chunkZ, int swamps, int woods, Planting planting) {
            if (!enabled || (swamps|woods)==0 || density<=0) return false;
            var random=Stream.RUBBER.random(seed,chunkX,chunkZ);
            int amount=budget(random,swamps,woods);
            boolean grew=false;
            for (int i=0; i<amount && i<MAX_ATTEMPTS; i++) {
                int x=chunkX*16+8+random.nextInt(16);
                int z=chunkZ*16+8+random.nextInt(16);
                if (planting.plant(x,z,random)) grew=true;
                else amount-=3;
            }
            return grew;
        }
    }

    private static int integer(String key, int fallback, int max) {
        return Math.clamp((int)ExperimentalConfig.number(key, fallback),0,max);
    }
    private static float factor(String key, int max) {
        return (float)Math.clamp(ExperimentalConfig.number(key,1),0,max);
    }
}
