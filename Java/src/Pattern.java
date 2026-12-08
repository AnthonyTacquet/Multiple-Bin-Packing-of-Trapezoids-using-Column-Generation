import java.util.List;

public record Pattern(List<Item> items) {
    public Pattern { items = List.copyOf(items); }
    public record Item(Trapezoid trapezoid, boolean flipped) { } // Equals to variant
}
