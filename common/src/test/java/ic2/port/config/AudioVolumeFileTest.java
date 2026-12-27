package ic2.port.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class AudioVolumeFileTest {
    @TempDir Path config;

    private Path ini() { return config.resolve("IC2.ini"); }

    private void check(String original, float slider, String expected) throws IOException {
        Files.writeString(ini(), original);
        AudioVolumeFile.save(config, slider);
        assertEquals(expected, Files.readString(ini()));
        var timestamp = Files.getLastModifiedTime(ini());
        AudioVolumeFile.save(config, slider);
        assertEquals(timestamp, Files.getLastModifiedTime(ini()));
        try (var entries = Files.list(config)) { assertEquals(1, entries.count()); }
    }

    @Test void lastEffectiveAssignmentRetainsSurroundingTextAndLineEndings() throws IOException {
        String before = "; проверка\r\n[audio]\r\nvolume = 0.70\r\n# volume = 0.1\r\n"
                + "[other]\r\nvolume=5\r\ncustom = x=y\r\n [ audio ] \r\n \tvolume\t = \t";
        String after = " \t\r\n[audio / sub]\r\nvolume=3\r\n[audio]\r\nenabled=true";
        check(before + "1" + after, 0.375f, before + "0.38" + after);
        assertEquals("0.38", ExperimentalConfig.parse(Files.readString(ini())).get("audio/volume"));
    }

    @Test void missingKeyUsesLastAudioSectionAndMissingSectionUsesExistingNewlines() throws IOException {
        check("[audio]\n[audio]\n[misc]", 0f, "[audio]\n[audio]\nvolume = 0.00\n[misc]");
        check("[audio]", 1f, "[audio]\nvolume = 1.00");
        check("; x\r\n[custom]\r\n", 0.5f, "; x\r\n[custom]\r\n[audio]\r\nvolume = 0.50\r\n");
        check("# test", -0f, "# test\n[audio]\nvolume = 0.00");
        check("", 0.9f, "[audio]\nvolume = 0.90");
    }

    @Test void flatKeyAndInlineNotesArePreserved() throws IOException {
        check("audio/volume = .5 \t; note\n[user]\nvolume = 5", 1f,
                "audio/volume = 1.00 \t; note\n[user]\nvolume = 5");
        check("[audio]\rvolume = 1 # note", 0.5f, "[audio]\rvolume = 0.50 # note");
        assertEquals("0.50", AudioVolumeFile.numberPart(ExperimentalConfig.parse(Files.readString(ini())).get("audio/volume")));
    }

    @Test void missingFileInvalidVolumeOrInvalidEncodingCannotReplaceUserData() throws IOException {
        assertThrows(IOException.class, () -> AudioVolumeFile.save(config, 0.5f));
        assertFalse(Files.exists(ini()));
        Files.writeString(ini(), "[audio]\nvolume=1");
        for (float invalid : new float[]{Float.NaN, Float.POSITIVE_INFINITY, -0.1f, 1.1f})
            assertThrows(IllegalArgumentException.class, () -> AudioVolumeFile.save(config, invalid));
        assertEquals("[audio]\nvolume=1", Files.readString(ini()));
        Files.writeString(ini(), "[audio]\nvolume=0.25\nbroken");
        assertThrows(IOException.class, () -> AudioVolumeFile.save(config, 0.5f));
        assertEquals("[audio]\nvolume=0.25\nbroken", Files.readString(ini()));
        byte[] bytes = {(byte)0xc3, 0x28};
        Files.write(ini(), bytes);
        assertThrows(IOException.class, () -> AudioVolumeFile.save(config, 0.5f));
        assertArrayEquals(bytes, Files.readAllBytes(ini()));
    }

    @Test void neverFollowLinkedFileOrConfigDirectory() throws IOException {
        Path nested = Files.createDirectory(config.resolve("actual"));
        Path original = Files.writeString(nested.resolve("IC2.ini"), "[audio]\nvolume=0.25");
        try {
            Files.createSymbolicLink(ini(), original);
        } catch (IOException | UnsupportedOperationException denied) {
            org.junit.jupiter.api.Assumptions.abort("Symbolic links unavailable in test directory");
        }
        assertThrows(IOException.class, () -> AudioVolumeFile.save(config, 0.75f));
        assertTrue(Files.isSymbolicLink(ini()));
        Path linked = Files.createSymbolicLink(config.resolve("alias"), nested);
        assertThrows(IOException.class, () -> AudioVolumeFile.save(linked, 0.75f));
        assertEquals("[audio]\nvolume=0.25", Files.readString(original));
    }
}
