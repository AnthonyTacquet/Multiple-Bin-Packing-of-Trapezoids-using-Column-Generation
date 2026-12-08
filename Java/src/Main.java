import com.gurobi.gurobi.*;
import java.nio.file.Path;
import java.util.List;

public final class Main {
    private static final int BIN_WIDTH = 4200;

    private Main() { }

    public static void main(String[] args) {
        if (args.length != 1) {
            System.err.println("Usage: java ... org.example.mbp.Main <instance-file|toy>");
            System.exit(2);
        }
        try (ColumnGenerationSolver solver = new ColumnGenerationSolver(BIN_WIDTH)) {
            List<Trapezoid> trapezoids;
            if (args[0].equalsIgnoreCase("toy")) {
                trapezoids = solver.toyTrapezoids();
            } else {
                InstanceReader.Instance instance = new InstanceReader().read(Path.of(args[0]));
                trapezoids = instance.trapezoids();
                System.out.printf("Read %d trapezoid types (max total length %d)%n",
                        trapezoids.size(), instance.maxTotalLength());
            }
            List<Pattern> initial = solver.initialPatterns(trapezoids);
            solver.solve(trapezoids, initial);
        } catch (GRBException e) {
            System.err.println("Gurobi error: " + e.getMessage());
            System.exit(1);
        } catch (Exception e) {
            System.err.println("Error: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }
}
