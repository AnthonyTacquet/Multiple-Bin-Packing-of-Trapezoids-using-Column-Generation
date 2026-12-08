public final class Trapezoid {
    private final int id;
    private final int type;
    private final int totalLength;
    private final int px;
    private final int py;
    private final int shape;
    private final int count;

    public Trapezoid(int id, int type, int totalLength, int px, int py, int shape, int count) {
        this.id = id;
        this.type = type;
        this.totalLength = totalLength;
        this.px = px;
        this.py = py;
        this.shape = shape;
        this.count = count;
    }

    public int getId() { return id; }
    public int getType() { return type; }
    public int getTotLen() { return totalLength; }
    public int getX() { return px; }
    public int getY() { return py; }
    public int getCount() { return count; }
    public int getC() { return totalLength - px - py; }
    public int getShape() { return shape; }

    @Override public String toString() { return "Trapezoid{" + id + ", len=" + totalLength + "}"; }
}
