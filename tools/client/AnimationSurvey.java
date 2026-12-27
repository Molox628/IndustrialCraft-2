package ic2probe;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;

/** Read the live atlas clocks without advancing them or changing their phase. */
final class AnimationSurvey {
    private record Track(Object clock, List<?> frames, boolean interpolate) {}
    private final Map<String, Track> tracks = new TreeMap<>();
    private final List<String> rows = new ArrayList<>();
    private final List<String> control = new ArrayList<>();
    private Track water;
    private int tick;

    private static Object read(Object owner, String name) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private void inspect(TextureAtlas atlas) throws ReflectiveOperationException {
        for (Object clock : (List<?>)read(atlas, "animatedTexturesStates")) {
            Object strip = read(clock, "animationInfo");
            var sprite = (SpriteContents) read(strip, "this$0");
            boolean vanilla = sprite.name().toString().equals("minecraft:block/water_still");
            if (!vanilla && !sprite.name().getNamespace().equals("ic2")) continue;
            var track = new Track(clock, (List<?>)read(strip, "frames"), (boolean)read(strip, "interpolateFrames"));
            if (vanilla) {
                water = track;
                continue;
            }
            if (tracks.putIfAbsent(sprite.name().getPath(), track) != null)
                throw new AssertionError("Duplicate animation " + sprite.name());
        }
    }

    boolean tick(Minecraft mc) throws Exception {
        if (tick == 0) {
            var atlases = mc.getAtlasManager();
            inspect(atlases.getAtlasOrThrow(net.minecraft.data.AtlasIds.BLOCKS));
            inspect(atlases.getAtlasOrThrow(net.minecraft.data.AtlasIds.ITEMS));
            if (tracks.size() != 30 || !tracks.containsKey("block/fluid/water_still"))
                throw new AssertionError("Expected 29 IC2 animations and water, got " + tracks.keySet());
            if (water == null) throw new AssertionError("Missing animated vanilla water control");
            control.add("tick\tphase\tperiod");
            rows.add("tick\tsprite\tposition\tframe\tduration\tsubframe\tinterpolate");
        }
        // Record even stalled samples. A pause of the entire atlas must not be
        // mistaken for a different frame duration in each individual IC2 strip.
        int frameIndex = (int)read(water.clock(), "frame");
        int phase = (int)read(water.clock(), "subFrame"), period = 0;
        for (int i = 0; i < water.frames().size(); i++) {
            int duration = (int)read(water.frames().get(i), "time");
            if (i < frameIndex) phase += duration;
            period += duration;
        }
        control.add(tick + "\t" + phase + "\t" + period);
        for (var entry : tracks.entrySet()) {
            var track = entry.getValue();
            int position = (int)read(track.clock(), "frame");
            var frame = track.frames().get(position);
            rows.add(tick + "\t" + entry.getKey() + "\t" + position + "\t" + read(frame, "index")
                    + "\t" + read(frame, "time") + "\t" + read(track.clock(), "subFrame")
                    + "\t" + track.interpolate());
        }
        if (++tick < 513) return false;
        Files.write(Path.of("animation.tsv"), rows);
        Files.write(Path.of("animation-control.tsv"), control);
        System.out.println("IC2_ANIMATION_TRACKS " + tracks.size() + " ticks=" + tick);
        return true;
    }
}
