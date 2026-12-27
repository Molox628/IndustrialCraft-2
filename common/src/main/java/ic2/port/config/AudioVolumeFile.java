package ic2.port.config;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.Locale;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/** Persist the sound slider only on a user edit. Startup and server loads stay read-only. */
public final class AudioVolumeFile {
    private static final Pattern LINE = Pattern.compile("[^\\r\\n]+");
    private static final Pattern BREAK = Pattern.compile("\\r\\n|[\\r\\n]");

    private AudioVolumeFile() {}

    public static synchronized void save(Path configDirectory, float volume) throws IOException {
        if (!(volume >= 0 && volume <= 1)) throw new IllegalArgumentException("Invalid IC2 volume");
        Path file = configDirectory.toAbsolutePath().resolve("IC2.ini");
        String original = read(file);
        String changed = update(original, String.format(Locale.ROOT, "%.2f", Math.max(0f, volume)));
        if (changed.equals(original)) return;

        Path temp = Files.createTempFile(file.getParent(), ".ic2-volume-", ".tmp");
        try {
            Files.writeString(temp, changed, UTF_8, NOFOLLOW_LINKS, java.nio.file.StandardOpenOption.WRITE);
            var view = Files.getFileAttributeView(file, PosixFileAttributeView.class, NOFOLLOW_LINKS);
            if (view != null) Files.setPosixFilePermissions(temp, view.readAttributes().permissions());
            if (!original.equals(read(file))) throw new IOException("IC2.ini changed during save");
            Files.move(temp, file, ATOMIC_MOVE, REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static String read(Path file) throws IOException {
        if (!Files.isDirectory(file.getParent(), NOFOLLOW_LINKS)
                || !Files.isRegularFile(file, NOFOLLOW_LINKS) || !Files.isWritable(file))
            throw new IOException("Expected an existing writable IC2.ini");
        try (var stream = Files.newInputStream(file, NOFOLLOW_LINKS)) {
            return UTF_8.newDecoder().decode(ByteBuffer.wrap(stream.readAllBytes())).toString();
        }
    }

    // Same section and key rules as ExperimentalConfig.parse. Only the last assignment wins.
    private static String update(String input, String volume) throws IOException {
        String prefix = "";
        int header = -1, start = -1, end = -1;
        var lines = LINE.matcher(input);
        while (lines.find()) {
            String raw = lines.group();
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith(";") || line.startsWith("#")) continue;
            if (line.startsWith("[") && line.endsWith("]")) {
                prefix = line.substring(1, line.length() - 1).strip().replaceAll("\\s*/\\s*", "/") + "/";
                if (prefix.equals("audio/")) header = lines.end();
                continue;
            }
            int eq = raw.indexOf('=');
            if (eq < 1 || raw.substring(0, eq).isBlank()) throw new IOException("Malformed IC2.ini");
            if (!(prefix + raw.substring(0, eq).strip()).equals("audio/volume")) continue;
            String value = raw.substring(eq + 1).stripLeading();
            start = lines.end() - value.length();
            end = start + numberPart(value).length();
        }
        if (start >= 0) return input.substring(0, start) + volume + input.substring(end);
        var breaks = BREAK.matcher(input);
        String newline = breaks.find() ? breaks.group() : "\n";
        String assignment = "volume = " + volume;
        if (header >= 0) return input.substring(0, header) + newline + assignment + input.substring(header);
        boolean terminated = input.endsWith("\n") || input.endsWith("\r");
        return input + (input.isEmpty() || terminated ? "" : newline) + "[audio]" + newline
                + assignment + (terminated ? newline : "");
    }

    static String numberPart(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) == ';' || value.charAt(i) == '#') return value.substring(0, i).stripTrailing();
        }
        return value.stripTrailing();
    }
}
