import gurobipy as gp
from pulp import *
import os
import time
import math
import sys
import argparse

from pattern import Pattern
from reader import Reader
from trapezoid import Trapezoid

os.environ["GRB_LICENSE_FILE"] = r"../gurobi.lic"
env = gp.Env(empty=True)
env.start()

def read(W, filename):
    reader = Reader(filename)

    K = []
    T, max_tot_len = reader.read()

    def generate_start_pattern():
        for trap in T:
            K.append(Pattern([(trap, False)]))

    def get_length(trap):
        return trap.get_tot_len()

    def generate_better_start_pattern():
        # Longest pieces first
        sorted_T = sorted(T, key=get_length, reverse=True)

        bin_items = []  # bin_items[b] = list of (trap, False) in bin b
        bin_space = []  # bin_space[b] = remaining length in bin b

        for trap in sorted_T:
            length = trap.get_tot_len()
            placed = False

            # Try to put the piece in the first bin where it fits
            for b in range(len(bin_items)):
                if bin_space[b] >= length:
                    bin_items[b].append((trap, False))
                    bin_space[b] = bin_space[b] - length
                    placed = True
                    break

            # No bin had room, so open a new one
            if not placed:
                bin_items.append([(trap, False)])
                bin_space.append(W - length)

        for items in bin_items:
            K.append(Pattern(items))

    # generate_start_pattern()
    generate_better_start_pattern()

    return T, K

def toy(W):
    # Make 4 trapezoids
    x = 100
    c1 = 300
    c2 = W - c1 - x

    if c2 < 0:
        raise RuntimeError("Width not large enough to create toy instance")

    T1 = Trapezoid(0, 0, c1 + x, x, 0, 0, 1)
    T2 = Trapezoid(1, 1, c2 + x, 0, x, 0, 1)

    y = 200
    c3= 500
    p = 100
    q = 50
    c4 = W - c3 - p - q - y

    if c4 < 0:
        raise RuntimeError("Width not large enough to create toy instance")

    T3 = Trapezoid(2, 2, c3 + y + p, y, p, 0)
    T4 = Trapezoid(3, 3, c4 + y + q, y, q, 0)

    K = [Pattern([(T1, False)]), Pattern([(T2, False)]), Pattern([(T3, False)]), Pattern([(T4, False)])]
    T = [T1, T2, T3, T4]

    return T, K

def build_rmp(T, K, remaining, integer=False):
    prob = LpProblem("RMP", LpMinimize)

    # Add the variables, one variable per pattern
    # Continuous and later use branch and bound then maybe

    # x_k is decides wether pattern k is selected or not
    x = []
    for k, pat in enumerate(K):
        if integer:
            x.append(prob.add_variable(f"x_{k}", lowBound=0, cat=LpInteger))
        else:
            x.append(prob.add_variable(f"x_{k}", lowBound=0))

    # Add constraints
    # Is trapezoid i in pattern k
    def a(i, pattern):
        # How many copies of the trapezoid with index i are in this pattern
        return sum(1 for trap, _ in pattern.items if trap.id == T[i].id)

    # Forall trapezoids i in T
    for i in range(len(T)):
        prob += lpSum(a(i, pat) * x[k] for k, pat in enumerate(K)) >= remaining[T[i].id], f"con_{T[i].id}"

    # Objective
    # Minimize the amount of patterns
    prob += lpSum(x)

    return prob, x

def add_pattern_to_rmp(prob, y, T, pattern):
    k = len(y)
    new_y = prob.add_variable(f"x_{k}", lowBound=0)
    y.append(new_y)

    counts = {}
    for trap, flipped in pattern.items:
        counts[trap.id] = counts.get(trap.id, 0) + 1

    for tid, cnt in counts.items():
        prob.get_constraint_by_name(f"con_{tid}").addInPlace(cnt * new_y)

    prob.objective += new_y

def make_copies(T, W, remaining):
    # parent[j] = index in T of the type that copy j belongs to
    parent = []
    for i, t in enumerate(T):
        max_fit = W // t.get_c() if t.get_c() > 0 else remaining[t.id]
        for _ in range(min(remaining[t.id], max_fit)):
            parent.append(i)
    return parent

def build_pricing(pi, T, W, remaining, filter_zero=True):
    # Pricing, maximize the dual prices
    pricing = LpProblem("pricing", LpMaximize)

    # Params
    parent = make_copies(T, W, remaining)
    n = len(parent)
    split = 2 * n

    # Sets
    V_T = list(range(2 * n))
    V = V_T + [split]

    # Distance between variants v and w (longest slope of the two)
    def d(v, w):
        if v == split:
            r_v = 0
        elif v < n:
            r_v = T[parent[v]].get_y()
        else:
            r_v = T[parent[v - n]].get_x()

        if w == split:
            l_w = 0
        elif w < n:
            l_w = T[parent[w]].get_x()
        else:
            l_w = T[parent[w - n]].get_y()

        return max(r_v, l_w)

    # Optimization 2: arcs between two items that can never fit in one bin
    def pair_ok(v, w):
        cv = T[parent[v % n]].get_c()
        cw = T[parent[w % n]].get_c()
        return cv + cw + d(v, w) <= W

    # Optimization 1: dont add trapezoids that have near 0 dual prices
    active = [v for v in V_T if not filter_zero or pi[parent[v % n]] > 1e-9]

    # The % is the make sure that variants of the same trapezoid are not in an arc together
    A = [(v, w) for v in active for w in active if v%n != w%n and pair_ok(v,w)] + [(split, v) for v in active] + [(v, split) for v in active]

    # Variables for each of the trapezoids variant but now for the pricing problem
    z = []
    for v in V_T:
        z.append(pricing.add_variable(f"z_{v}", cat=LpBinary))

    y = {}
    for (v, w) in A:
        y[(v, w)] = pricing.add_variable(f"y_{v}_{w}", cat=LpBinary)

    # position is for variants and lowerbound is 1
    p = []
    for v in V_T:
        p.append(pricing.add_variable(f"p_{v}", lowBound=1, upBound=n, cat=LpContinuous))

    # Objective
    pricing += lpSum(pi[parent[i]] * (z[i] + z[i + n]) for i in range(n))

    # Constraints
    # Only one variant or none at all
    for i in range(n):
        pricing += z[i] + z[i + n] <= 1

    # Symmetry breaking: copies of the same type are used in index order
    for i in range(n - 1):
        if parent[i] == parent[i + 1]:
            pricing += z[i] + z[i + n] >= z[i + 1] + z[i + 1 + n]

    # Dictionary comprehension
    out_arcs = {v: [] for v in V}
    in_arcs = {v: [] for v in V}
    for (v, w) in A:
        out_arcs[v].append((v, w))
        in_arcs[w].append((v, w))

    # A variant v can only be followed by one other variant w, or none at all
    for v in V_T:
        pricing += lpSum(y[a] for a in out_arcs[v]) == z[v]

    # A variant v van only be preceded by one other variant w, or none at all
    for v in V_T:
        pricing += lpSum(y[a] for a in in_arcs[v]) == z[v]

    # One variant should be connected to the split item, for both the lef and right side of the split
    pricing += lpSum(y[a] for a in out_arcs[split]) == 1
    pricing += lpSum(y[a] for a in in_arcs[split]) == 1

    pricing += lpSum(T[parent[i]].get_c() * (z[i] + z[i + n]) for i in range(n)) + lpSum(d(v, w) * y[(v, w)] for (v, w) in A) <= W

    # Subtour elimination
    for (v, w) in A:
        if v != split and w != split:
            pricing += p[w] >= p[v] + 1 - n * (1 - y[(v, w)])

    return pricing, z, y, A, split, parent

# pricing solve with early stopping.
def solve_pricing(pricing, EPS=1e-6, time_limit=120):
    # True if an improving column was found, False if proven that none exists.
    pricing.solve(GUROBI(env=env, msg=False, BestObjStop=1 + EPS, BestBdStop=1 + EPS, TimeLimit=time_limit))
    m = pricing.solverModel
    # If more than one solution and it is better then return true
    if m.SolCount > 0 and m.ObjVal > 1 + EPS:
        return True
    # Else return false if optimal or limit reached
    if m.Status in (gp.GRB.OPTIMAL, gp.GRB.USER_OBJ_LIMIT):
        return False

    raise RuntimeError(f"Pricing ended with Gurobi status {m.Status}")

def solve_multiple_pricing(pricing, z, T, A, split, parent,
                           EPS=1e-6, max_columns=10, extra_time=5):
    n = len(parent)
    orders = []
    for k in range(max_columns):
        try:
            found = solve_pricing(pricing, EPS, time_limit=120 if k == 0 else extra_time)
        except RuntimeError:
            if k == 0:
                raise  # first solve failed: no column and no proof
            break  # later solve timed out: keep what we have
        if not found:
            break

        # Extract the current solution
        order = extract_pattern_gurobi(pricing, A, split, T, parent)
        orders.append(order)

        # With a single column there is nothing to exclude, so stop here
        if max_columns == 1:
            break

        # Exclude this combination in subsequent solves
        # z is 1 or 0 tells if variant is selected or not
        selected_traps = {i for i in range(n) if value(z[i]) + value(z[i + n]) > 0.5}
        not_selected = set(range(n)) - selected_traps

        pricing += (
                lpSum(z[i] + z[i + n] for i in selected_traps)
                - lpSum(z[i] + z[i + n] for i in not_selected)
                <= len(selected_traps) - 1
        )

    return orders

# read the pattern straight from the Gurobi model
def extract_pattern_gurobi(pricing, A, split, T, parent):
    m = pricing.solverModel
    n = len(parent)
    nxt = {}
    # Create dictionary variants following each other: {1: 2, 2: 3, 3: 1}
    for (v, w) in A:
        if m.getVarByName(f"y_{v}_{w}").X > 0.5:
            nxt[v] = w

    order, cur = [], nxt[split]
    while cur != split:
        # Get the trapezoid connected to the variant and determine if flipped or not
        order.append((T[parent[cur % n]], cur >= n))
        cur = nxt[cur]
    return order

# heuristic pricing, returns a list of improving patterns (possibly empty)
def heuristic_pricing(T, pi, W, EPS=1e-6, seeds=5, max_evals=300):
    return False


def generate_columns(W, T, K, remaining, max_columns=3, pick_best=True):
    # Build the RMP
    prob, x = build_rmp(T, K, remaining)

    # For floating point precision problems
    EPS = 1e-6

    while True:
        print("##########################################################")
        # Solve the RMP as an LP relaxation
        status = prob.solve(GUROBI(env=env, msg=False, mip=False))
        print(f"RMP status {status}\n")

        if status.status != LpSolveStatus.Optimal:
            raise RuntimeError(f"RMP failed: {status.status}")

        # Retrieve dual prices
        pi = []

        for i in range(len(T)):
            pi.append(prob.get_constraint_by_name(f"con_{T[i].id}").pi)

        # cheapest first. 1) heuristic, 2) MIP on active items, 3) MIP on all items (proof)
        orders = heuristic_pricing(T, pi, W, EPS)
        if orders:
            print(f"Heuristic found {len(orders)} columns")

        if not orders:
            pricing, z, y, A, split, parent = build_pricing(pi, T, W, remaining)
            orders = solve_multiple_pricing(pricing, z, T, A, split, parent, EPS, max_columns=max_columns)

        if len(orders) == 0:
            break

        # Add the new patterns to the RMP
        for order in orders:
            new_pattern = Pattern(order)
            K.append(new_pattern)
            add_pattern_to_rmp(prob, x, T, new_pattern)

        print(f"Added {len(orders)} pattern(s), total {len(K)}\n")

    # LP bound of the converged column generation
    lp_value = value(prob.objective)

    # Without diving there is no pattern to pick
    if not pick_best:
        return None, K, lp_value

    ids = {t.id for t in T}

    best = None
    for k in range(len(K)):
        # skip patterns that only contain trapezoids that are already fixed
        if not any(t.id in ids for t, _ in K[k].items):
            continue
        if best is None or value(x[k]) > value(x[best]):
            best = k

    return K[best], K, lp_value

def main(is_toy, filename, use_dive, use_multi, max_columns):
    # In paper on page 5
    W = 4200

    if is_toy:
        T, K = toy(W)
    else:
        T, K = read(W, filename)

    # With multiple columns off, only 1 column is added per iteration
    cols_per_iter = max_columns if use_multi else 1

    print(f"Diving: {use_dive}, multiple columns: {use_multi} (max {cols_per_iter} per iteration)")

    remaining = {t.id: t.get_count() for t in T}

    start = time.perf_counter()

    if use_dive:
        diving_K = []
        while T != []:
            col, warm_K, lp_value = generate_columns(W, T, K, remaining, cols_per_iter, pick_best=True)

            # Copies of each type used by the chosen pattern
            used = {}
            for t, f in col.items:
                used[t.id] = used.get(t.id, 0) + 1

            # Clip to what is still needed, so nothing goes negative
            for tid, cnt in used.items():
                remaining[tid] = max(0, remaining[tid] - cnt)

            T = [t for t in T if remaining[t.id] > 0]
            K = warm_K
            diving_K.append(col)

        end = time.perf_counter()

        print(f"Duration = {end - start:.2f} s")
        print(f"Dive solution uses {len(diving_K)} bins")
    else:
        # Only solve the root node: column generation until convergence
        col, K, lp_value = generate_columns(W, T, K, remaining, cols_per_iter, pick_best=False)

        # Solve the master as an integer program using only the existing columns
        prob_int, x_int = build_rmp(T, K, remaining, integer=True)
        prob_int.solve(GUROBI(env=env, msg=False, TimeLimit=300))
        int_value = value(prob_int.objective)

        end = time.perf_counter()

        print(f"Duration = {end - start:.2f} s")
        print(f"Column generation converged. LP bound = {lp_value:.4f} (at least {math.ceil(lp_value - 1e-6)} bins)")
        print(f"Integer solution with existing columns: {int_value:.0f} bins")
        print(f"Total patterns generated: {len(K)}")

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("filename", help="instance file, or 'toy' for the toy instance")
    parser.add_argument("--no-dive", action="store_true", help="only solve the root column generation, no diving")
    parser.add_argument("--no-multi", action="store_true", help="add only 1 column per pricing round")
    parser.add_argument("--max-columns", type=int, default=3, help="columns per pricing round when multi is on")
    args = parser.parse_args()

    is_toy = args.filename == "toy"

    main(is_toy, args.filename, not args.no_dive, not args.no_multi, args.max_columns)