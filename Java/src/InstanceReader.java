import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class InstanceReader {
    public record Instance(List<Trapezoid> trapezoids, int maxTotalLength) { }

    public Instance read(Path path) throws IOException {
        List<String> lines = Files.readAllLines(path);
        List<Trapezoid> trapezoids = new ArrayList<>();
        int maxLength = 0;
        int type = 0;
        for (int lineNo = 1; lineNo < lines.size(); lineNo++) {
            String line = lines.get(lineNo).trim();
            if (line.isEmpty())
                continue;

            String[] v = line.split("\\s+");
            if (v.length < 7)
                throw new IOException("Invalid instance row " + (lineNo + 1) + ": " + line);

            int count = Integer.parseInt(v[0]);
            int totalLength = Integer.parseInt(v[1]);
            int px = Integer.parseInt(v[2]);
            int py = Integer.parseInt(v[3]);
            int shape = Integer.parseInt(v[6]);
            trapezoids.add(new Trapezoid(trapezoids.size(), type++, totalLength, px, py, shape, count));
            maxLength = Math.max(maxLength, totalLength);
        }
        return new Instance(trapezoids, maxLength);
    }
}
