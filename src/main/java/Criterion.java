import java.util.List;

public record Criterion(String matchingMethod, List<String> values) {
}
