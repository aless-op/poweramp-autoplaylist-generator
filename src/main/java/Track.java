import java.nio.file.Path;

import java.util.Map;

public record Track(Path path, Map<String, String> tags, int duration, long dateModified) { }
