import java.util.List;
import java.util.Map;

import java.nio.file.Path;

public record PlaylistDefinition(Path destination, List<Path> library, Map<String, Criterion> criteria, String sortPreset) {
}
