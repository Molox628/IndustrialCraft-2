package ic2.port.logic;

import ic2.api.energy.Side;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MachineHarvestTest {
    @Test void registeredDefaultsMatchExperimental() throws Exception {
        Path file = Path.of("tools/legacy/harvest.tsv");
        var rows = Files.readAllLines(Files.exists(file) ? file : Path.of("..").resolve(file));
        assertEquals(115, rows.size());
        var special = Set.of("invalid","barrel","wall","itnt","nuke","cable","splitter_cable",
                "detector_cable","crop","fluid_pipe","luminator_flat","creative_generator");
        for (String line : rows.subList(1, rows.size())) {
            var fields = line.split("\t");
            String id = fields[0].equals("scanner") ? "scanner_machine" : fields[0];
            var rule = MachineHarvest.facing(id);
            if (special.contains(id)) {
                assertNull(rule, id);
                continue;
            }
            assertNotNull(rule, id);
            var allowed = Set.of(fields[4].split(","));
            for (var side : Side.values()) {
                assertEquals(Boolean.parseBoolean(fields[3]) && allowed.size() > 1 && allowed.contains(side.name()),
                        rule.accepts(side), id + " " + side);
            }
            String expected = switch (fields[1]) {
                case "Machine" -> "machine";
                case "AdvMachine" -> "advanced_machine";
                case "Generator" -> "generator";
                case "Self" -> id;
                default -> throw new AssertionError(line);
            };
            assertEquals(expected, MachineHarvest.ordinaryDrop(id), id);
        }
    }
}
