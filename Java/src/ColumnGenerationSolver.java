import com.gurobi.gurobi.*;
import java.util.*;

/** Column-generation pricing and restricted-master implementation of the Python main.py model. */
public final class ColumnGenerationSolver implements AutoCloseable {
    private static final double EPS = 1e-6;
    private static final int PATTERN_POOL_SIZE = 1;
    private static final boolean PRICE_AND_BRANCH = true; // true: no diving, Gurobi solves the RMP as an integer program
    private List<Pattern> integerSolution = new ArrayList<>();
    private final GRBEnv env;
    private final int binWidth;
    private long rmpNanos = 0;
    private long pricingNanos = 0;

    public ColumnGenerationSolver(int binWidth) throws GRBException {
        this.binWidth = binWidth;
        this.env = new GRBEnv(true);
        this.env.set(GRB.IntParam.OutputFlag, 0);
        this.env.start();
    }

    @Override public void close() throws GRBException {
        env.dispose();
    }

    public List<Trapezoid> toyTrapezoids() {
        int x = 100, c1 = 300, c2 = binWidth - c1 - x;
        if (c2 < 0)
            throw new IllegalArgumentException("Width not large enough to create toy instance");

        Trapezoid t1 = new Trapezoid(0, 0, c1 + x, x, 0, 0, 1);
        Trapezoid t2 = new Trapezoid(1, 1, c2 + x, 0, x, 0, 1);

        int y = 200, c3 = 500, p = 100, q = 50, c4 = binWidth - c3 - p - q - y;
        if (c4 < 0)
            throw new IllegalArgumentException("Width not large enough to create toy instance");

        Trapezoid t3 = new Trapezoid(2, 2, c3 + y + p, y, p, 0, 1);
        Trapezoid t4 = new Trapezoid(3, 3, c4 + y + q, y, q, 0, 1);

        return new ArrayList<>(List.of(t1, t2, t3, t4));
    }

    public List<Pattern> initialPatterns(List<Trapezoid> trapezoids) {
        List<Trapezoid> sorted = new ArrayList<>(trapezoids);
        sorted.sort(Comparator.comparingInt(Trapezoid::getTotLen).reversed());
        List<List<Pattern.Item>> bins = new ArrayList<>();
        List<Integer> space = new ArrayList<>();

        // Create initial patterns based on first fit
        for (Trapezoid t : sorted) {
            boolean placed = false;
            for (int b = 0; b < bins.size(); b++) {
                if (space.get(b) >= t.getTotLen()) {
                    bins.get(b).add(new Pattern.Item(t, false));
                    space.set(b, space.get(b) - t.getTotLen());
                    placed = true;
                    break;
                }
            }
            if (!placed) {
                bins.add(new ArrayList<>(List.of(new Pattern.Item(t, false))));
                space.add(binWidth - t.getTotLen());
            }
        }
        return bins.stream().map(Pattern::new).toList();
    }

    private static int count(Pattern pattern, int trapezoidId) {
        int result = 0;
        for (Pattern.Item item : pattern.items())
            if (item.trapezoid().getId() == trapezoidId)
                result++;

        return result;
    }

    private static final class Master implements AutoCloseable {
        final GRBModel model;
        final List<GRBVar> variables = new ArrayList<>();
        final Map<Integer, GRBConstr> constraints = new HashMap<>();

        Master(GRBEnv env, List<Trapezoid> trapezoids, List<Pattern> patterns, Map<Integer, Integer> remaining) throws GRBException {
            model = new GRBModel(env);
            model.set(GRB.IntAttr.ModelSense, GRB.MINIMIZE);

            // LP relaxation
            for (int k = 0; k < patterns.size(); k++) {
                GRBVar var = model.addVar(0, GRB.INFINITY, 1, GRB.CONTINUOUS, "x_" + k);
                variables.add(var);
            }
            model.update();

            // Constraint bin pack all necessary trapezoids
            for (Trapezoid t : trapezoids) {
                GRBLinExpr lhs = new GRBLinExpr();

                for (int k = 0; k < patterns.size(); k++) {
                    int a = count(patterns.get(k), t.getId());

                    if (a != 0)
                        lhs.addTerm(a, variables.get(k));
                }
                GRBConstr constr = model.addConstr(lhs, GRB.GREATER_EQUAL, remaining.get(t.getId()), "con_" + t.getId());
                constraints.put(t.getId(), constr);
            }
            model.update();
        }

        private void addPatternVariable(Pattern pattern, List<Trapezoid> trapezoids) throws GRBException {
            GRBVar var = model.addVar(0, GRB.INFINITY, 1, GRB.CONTINUOUS, "x_" + variables.size());
            variables.add(var);

            for (Trapezoid t : trapezoids) {
                int a = count(pattern, t.getId());

                if (a != 0) // Edit constraint when adding a pattern
                    model.chgCoeff(constraints.get(t.getId()), var, a);
            }
        }

        void addPattern(Pattern pattern, List<Trapezoid> trapezoids) throws GRBException {
            addPatternVariable(pattern, trapezoids);
            model.update();
        }

        @Override public void close() throws GRBException {
            model.dispose();
        }
    }

    private record Arc(int from, int to) { }
    private record PricingResult(List<List<Pattern.Item>> patterns, boolean provenNoMore) { }

    private int[] makeCopies(List<Trapezoid> trapezoids, Map<Integer, Integer> remaining) {
        List<Integer> parent = new ArrayList<>();
        for (int i = 0; i < trapezoids.size(); i++) {
            Trapezoid t = trapezoids.get(i);
            int maxFit = t.getC() > 0 ? binWidth / t.getC() : remaining.get(t.getId());

            for (int j = 0; j < Math.min(remaining.get(t.getId()), maxFit); j++)
                parent.add(i); // Don't add all available trapezoids of x, when only y fit into one bin
        }
        return parent.stream().mapToInt(Integer::intValue).toArray();
    }

    private int distance(int v, int w, int split, int n, int[] parent, List<Trapezoid> t) {
        int right = v == split ? 0 : (v < n ? t.get(parent[v]).getY() : t.get(parent[v - n]).getX());
        int left = w == split ? 0 : (w < n ? t.get(parent[w]).getX() : t.get(parent[w - n]).getY());
        return Math.max(right, left);
    }

    private PricingResult price(List<Trapezoid> trapezoids, double[] dual, Map<Integer, Integer> remaining) throws GRBException {
        int[] parent = makeCopies(trapezoids, remaining);
        int n = parent.length;
        if (n == 0)
            return new PricingResult(List.of(), true);

        int split = 2 * n;
        List<Integer> active = new ArrayList<>();
        for (int v = 0; v < 2 * n; v++) {
            if (dual[parent[v % n]] > 1e-9)
                active.add(v);
        }
        List<Arc> arcs = new ArrayList<>();
        for (int v : active) {
            for (int w : active) {
                if (v % n == w % n)
                    continue;

                int cv = trapezoids.get(parent[v % n]).getC();
                int cw = trapezoids.get(parent[w % n]).getC();

                // Only add an arc when arc is feasible, (in optimal linkage of two variants, distance should be less than bin width)
                if (cv + cw + distance(v, w, split, n, parent, trapezoids) <= binWidth)
                    arcs.add(new Arc(v, w));
            }
        }
        for (int v : active) {
            arcs.add(new Arc(split, v));
            arcs.add(new Arc(v, split));
        }

        GRBModel model = new GRBModel(env);
        try {
            model.set(GRB.IntAttr.ModelSense, GRB.MAXIMIZE);
            // Set gurobi variables
            GRBVar[] z = new GRBVar[2 * n];
            GRBVar[] position = new GRBVar[2 * n];
            for (int v = 0; v < 2 * n; v++) {
                z[v] = model.addVar(0, 1, 0, GRB.BINARY, "z_" + v);
                position[v] = model.addVar(1, n, 0, GRB.CONTINUOUS, "p_" + v);
            }
            Map<Arc, GRBVar> y = new LinkedHashMap<>();
            for (Arc arc : arcs)
                y.put(arc, model.addVar(0, 1, 0, GRB.BINARY, "y_" + arc.from + "_" + arc.to));
            model.update();

            // Set objective
            GRBLinExpr objective = new GRBLinExpr();
            for (int i = 0; i < n; i++) {
                objective.addTerm(dual[parent[i]], z[i]); // pi * z_left
                objective.addTerm(dual[parent[i]], z[i + n]); // pi * z_right

                // Only one variant or none at all
                GRBLinExpr oneVariant = new GRBLinExpr();
                oneVariant.addTerm(1, z[i]);
                oneVariant.addTerm(1, z[i + n]);
                model.addConstr(oneVariant, GRB.LESS_EQUAL, 1, "variant_" + i);
            }
            model.setObjective(objective, GRB.MAXIMIZE);

            // Symmetry breaking constraint
            for (int i = 0; i < n - 1; i++) {
                if (parent[i] == parent[i + 1]) {
                    GRBLinExpr lhs = new GRBLinExpr();
                    lhs.addTerm(1, z[i]);
                    lhs.addTerm(1, z[i + n]);
                    lhs.addTerm(-1, z[i + 1]);
                    lhs.addTerm(-1, z[i + 1 + n]);
                    model.addConstr(lhs, GRB.GREATER_EQUAL, 0, "sym_" + i);
                }
            }

            // Variant following constraints
            Map<Integer, List<GRBVar>> outgoing = new HashMap<>();
            Map<Integer, List<GRBVar>> incoming = new HashMap<>();
            for (int v = 0; v <= split; v++) {
                outgoing.put(v, new ArrayList<>());
                incoming.put(v, new ArrayList<>());
            }
            for (Map.Entry<Arc, GRBVar> e : y.entrySet()) {
                outgoing.get(e.getKey().from).add(e.getValue()); // LHS for followed
                incoming.get(e.getKey().to).add(e.getValue()); // LHS for preceded
            }
            for (int v = 0; v < 2 * n; v++) {
                GRBLinExpr out = sum(outgoing.get(v));
                model.addConstr(out, GRB.EQUAL, z[v], "out_" + v);

                GRBLinExpr in = sum(incoming.get(v));
                model.addConstr(in, GRB.EQUAL, z[v], "in_" + v);
            }

            // One variant should be connected to the split item
            model.addConstr(sum(outgoing.get(split)), GRB.EQUAL, 1, "split_out");
            model.addConstr(sum(incoming.get(split)), GRB.EQUAL, 1, "split_in");

            // Constraint bin size not exceeded
            GRBLinExpr width = new GRBLinExpr();
            for (int i = 0; i < n; i++) {
                int c = trapezoids.get(parent[i]).getC();
                width.addTerm(c, z[i]);
                width.addTerm(c, z[i + n]);
            }
            for (Map.Entry<Arc, GRBVar> e : y.entrySet()) {
                int dis = distance(e.getKey().from, e.getKey().to, split, n, parent, trapezoids);
                width.addTerm(dis, e.getValue());
            }
            model.addConstr(width, GRB.LESS_EQUAL, binWidth, "bin_width");

            // Constraint for sub routes
            for (Map.Entry<Arc, GRBVar> e : y.entrySet()) {
                int v = e.getKey().from;
                int w = e.getKey().to;

                if (v != split && w != split) {
                    // Reordering of the constraint
                    GRBLinExpr subtour = new GRBLinExpr();
                    subtour.addTerm(1, position[w]);
                    subtour.addTerm(-1, position[v]);
                    subtour.addTerm(-n, e.getValue());
                    model.addConstr(subtour, GRB.GREATER_EQUAL, 1 - n, "order_" + v + "_" + w);
                }
            }
            model.update();

            // Find multiple patterns
            List<List<Pattern.Item>> found = new ArrayList<>();
            for (int k = 0; k < PATTERN_POOL_SIZE; k++) {
                model.set(GRB.DoubleParam.TimeLimit, k == 0 ? 120 : 5); // Time limit depends on what pattern we are looking for
                model.set(GRB.DoubleParam.BestObjStop, 1 + EPS);
                model.set(GRB.DoubleParam.BestBdStop, 1 + EPS);

                System.out.printf(
                        "Pricing: n=%d, arcs=%d, active=%d%n",
                        n, arcs.size(), active.size()
                );
                long pricingStart = System.nanoTime();
                model.optimize();
                pricingNanos += System.nanoTime() - pricingStart;

                int status = model.get(GRB.IntAttr.Status);
                int solutions = model.get(GRB.IntAttr.SolCount);
                double value = model.get(GRB.DoubleAttr.ObjVal);
                System.out.printf(
                        "Pricing status=%d, solutions=%d, obj=%.5f, bound=%.5f%n",
                        status,
                        solutions,
                        solutions > 0 ? value : Double.NaN,
                        model.get(GRB.DoubleAttr.ObjBound)
                );
                if (solutions == 0 || value <= 1 + EPS) {
                    if (status == GRB.OPTIMAL || status == GRB.USER_OBJ_LIMIT)
                        break;
                    if (k == 0)
                        throw new GRBException("Pricing stopped without a solution or proof (status " + status + ")");
                    break;
                }

                // Reconstruct the pattern from the pricing problem
                Map<Integer, Integer> next = new HashMap<>();
                for (Map.Entry<Arc, GRBVar> e : y.entrySet()) {
                    if (e.getValue().get(GRB.DoubleAttr.X) > .5)
                        next.put(e.getKey().from, e.getKey().to);
                }

                List<Pattern.Item> order = new ArrayList<>();
                Integer current = next.get(split);
                int guard = 0; // infinite while loop prevention

                while (current != null && current != split && guard++ <= 2 * n) {
                    order.add(new Pattern.Item(trapezoids.get(parent[current % n]), current >= n));
                    current = next.get(current);
                }
                if (current == null || order.isEmpty())
                    throw new GRBException("Could not reconstruct pricing solution");

                found.add(order);
                // Find the trapezoids used in this pattern
                Set<Integer> selected = new HashSet<>();
                for (int i = 0; i < n; i++)
                    if (z[i].get(GRB.DoubleAttr.X) + z[i + n].get(GRB.DoubleAttr.X) > .5)
                        selected.add(i);

                // Prevent pricing from finding the exact same pattern again
                GRBLinExpr noGood = new GRBLinExpr();
                for (int i = 0; i < n; i++) {
                    noGood.addTerm(selected.contains(i) ? 1 : -1, z[i]);
                    noGood.addTerm(selected.contains(i) ? 1 : -1, z[i + n]);
                }
                model.addConstr(noGood, GRB.LESS_EQUAL, selected.size() - 1, "exclude_" + k);
            }
            return new PricingResult(found, found.isEmpty());
        } finally {
            model.dispose();
        }
    }

    private static String formatDuration(long nanos) {
        double seconds = nanos / 1e9;
        return String.format("%.2f s (%.2f min)", seconds, seconds / 60.0);
    }

    private static GRBLinExpr sum(List<GRBVar> vars) {
        GRBLinExpr expr = new GRBLinExpr();
        for (GRBVar var : vars)
            expr.addTerm(1, var);
        return expr;
    }

    private Pattern generateColumns(List<Trapezoid> trapezoids, List<Pattern> patterns, Map<Integer, Integer> remaining) throws GRBException {
        List<Pattern> allPatterns = new ArrayList<>(patterns);
        try (Master master = new Master(env, trapezoids, allPatterns, remaining)) {
            while (true) {
                long rmpStart = System.nanoTime();
                master.model.optimize();
                rmpNanos += System.nanoTime() - rmpStart;
                int status = master.model.get(GRB.IntAttr.Status);
                if (status != GRB.OPTIMAL)
                    throw new GRBException("Restricted master failed with status " + status);

                double[] dual = new double[trapezoids.size()];
                for (int i = 0; i < trapezoids.size(); i++)
                    dual[i] = master.constraints.get(trapezoids.get(i).getId()).get(GRB.DoubleAttr.Pi);

                PricingResult result = price(trapezoids, dual, remaining);
                if (result.patterns().isEmpty()) // If no patterns are generated during pricing, LP relaxation is solved
                    break;

                // Pricing can make multiple patterns, but depends
                for (List<Pattern.Item> items : result.patterns()) {
                    Pattern p = new Pattern(items);
                    allPatterns.add(p);
                    master.addPattern(p, trapezoids);
                }
                System.out.printf("Added %d pattern(s), total %d%n", result.patterns().size(), allPatterns.size());
            }
            double lpRelaxation = master.model.get(GRB.DoubleAttr.ObjVal);
            System.out.printf(
                    "LP relaxation converged: %.2f bins required -> integer lower bound = %.0f bins%n",
                    lpRelaxation, Math.ceil(lpRelaxation - EPS));
            if (PRICE_AND_BRANCH) {
                // Columns are generated on the LP relaxation (duals are needed), then the RMP is made integer
                for (GRBVar var : master.variables)
                    var.set(GRB.CharAttr.VType, GRB.INTEGER);
                long rmpStart = System.nanoTime();
                master.model.optimize();
                rmpNanos += System.nanoTime() - rmpStart;

                if (master.model.get(GRB.IntAttr.SolCount) == 0)
                    throw new GRBException("Integer restricted master found no solution");

                integerSolution = new ArrayList<>();
                for (int k = 0; k < allPatterns.size(); k++) {
                    int times = (int) Math.round(master.variables.get(k).get(GRB.DoubleAttr.X));
                    for (int c = 0; c < times; c++)
                        integerSolution.add(allPatterns.get(k));
                }
                return null;
            }
            int best = -1;
            double bestValue = -1;
            Set<Integer> currentIds = new HashSet<>();

            for (Trapezoid t : trapezoids)
                currentIds.add(t.getId());

            // Find the best pattern to return to the diving heuristic
            for (int k = 0; k < allPatterns.size(); k++) {
                // A pattern is relevant if it contains at least one trapezoid whose type is still in trapezoids
                boolean relevant = allPatterns.get(k).items().stream().anyMatch(i -> currentIds.contains(i.trapezoid().getId()));
                double value = master.variables.get(k).get(GRB.DoubleAttr.X); // How often this pattern is used in the RMP

                if (relevant && value > bestValue) {
                    best = k;
                    bestValue = value;
                }
            }
            if (best < 0)
                throw new GRBException("No usable pattern in restricted master");

            patterns.clear();
            patterns.addAll(allPatterns);

            // Return the most used pattern
            return allPatterns.get(best);
        }
    }

    public List<Pattern> solve(List<Trapezoid> trapezoids, List<Pattern> initialPatterns) throws GRBException {
        List<Trapezoid> remainingTypes = new ArrayList<>(trapezoids);
        List<Pattern> patterns = new ArrayList<>(initialPatterns);
        Map<Integer, Integer> remaining = new HashMap<>(); // Id of remaining trapezoid and how many

        for (Trapezoid t : trapezoids)
            remaining.put(t.getId(), t.getCount());

        List<Pattern> solution = new ArrayList<>();
        long start = System.nanoTime();
        if (PRICE_AND_BRANCH) {
            generateColumns(remainingTypes, patterns, remaining); // one CG run + integer RMP
            solution.addAll(integerSolution);
        } else {
            while (!remainingTypes.isEmpty()) {
                System.out.println("##########################################################");
                Pattern chosen = generateColumns(remainingTypes, patterns, remaining);

                Map<Integer, Integer> used = new HashMap<>();
                for (Pattern.Item item : chosen.items())
                    used.merge(item.trapezoid().getId(), 1, Integer::sum);

                for (Map.Entry<Integer, Integer> e : used.entrySet())
                    remaining.put(e.getKey(), Math.max(0, remaining.get(e.getKey()) - e.getValue()));

                remainingTypes.removeIf(t -> remaining.get(t.getId()) <= 0);
                solution.add(chosen); // Diving heuristic
            }
        }
        long elapsed = System.nanoTime() - start;
        System.out.printf("Total Duration = %.2f s (%.2f min)%n", elapsed / 1e9, elapsed / 1e9 / 60.0);
        System.out.printf("RMP time       = %s (%.2f%%)%n", formatDuration(rmpNanos), 100.0 * rmpNanos / elapsed);
        System.out.printf("Pricing time   = %s (%.2f%%)%n", formatDuration(pricingNanos), 100.0 * pricingNanos / elapsed);
        System.out.printf("Other time     = %s (%.2f%%)%n", formatDuration(elapsed - rmpNanos - pricingNanos), 100.0 * (elapsed - rmpNanos - pricingNanos) / elapsed);
        System.out.println("Dive solution uses " + solution.size() + " bins");
        for (int i = 0; i < solution.size(); i++) {
            System.out.printf("Bin %d: ", i + 1);
            for (Pattern.Item item : solution.get(i).items())
                System.out.printf("%d%s ", item.trapezoid().getId(), item.flipped() ? " (flipped)" : "");
            System.out.println();
        }
        return solution;
    }
}
