from pulp import *

from pattern import Pattern
from trapezoid import Trapezoid

# The reduced master problem is a minimization problem
prob = LpProblem("RMP", LpMinimize)

# Important, start id from 0, important for the constraints and such
trap_0 = Trapezoid(0, 0, 6, 2, 3, 0)
trap_1 = Trapezoid(1, 1, 4, 1, 1, 1)

T = [trap_0, trap_1]

pat_0 = Pattern([trap_0])
pat_1 = Pattern([trap_1])
pat_2 = Pattern([trap_0, trap_1])

K = [
    pat_0,
    pat_1,
]

# Add the variables, one variable per pattern
# Continuous and later use branch and bound then maybe
lam = []
for k, pat in enumerate(K):
    lam.append(prob.add_variable(f"lam_{k}", lowBound=0))

# Add constraints
def a(i, pattern):
    # 1 if the trapezoid with index i is in this pattern, else 0
    # pat.items is a list of trapezoids
    trapezoids = pattern.items
    return 1 if any(trap.id == T[i].id for trap in trapezoids) else 0

# Forall trapezoids i in T
for i in range(len(T)):
    prob += lpSum(a(i, pat) * lam[k] for k, pat in enumerate(K)) >= 1, f"row_{i}"

# Objective
# Minimize the amount of patterns
prob += lpSum(lam)

# Solve
prob.solve(GUROBI(msg=False))
print(value(prob.objective))
for k in range(len(lam)):
    print(lam[k].name, lam[k].value())

for i in range(len(T)):
    c = prob.get_constraint_by_name(f"row_{i}")
    print(c.name, c.pi)

# Pricing, maximize the dual prices
pricing = LpProblem("pricing", LpMaximize)

# Get the dual prices for each of the trapezoids
pi = [prob.get_constraint_by_name(f"row_{i}").pi for i in range(len(T))]

# Params
n = len(T)
split = 2 * n
W = 10 # Todo: change to dynamic, W is binwidth

# Sets
V_T = list(range(2 * n))
V = V_T + [split]

# The % is the make sure that variants of the same trapezoid are not in an arc together
A = [(v, w) for v in V_T for w in V_T if v%n != w%n] + [(split, v) for v in V_T] + [(v, split) for v in V_T]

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
pricing += lpSum(pi[i] * (z[i] + z[i + n]) for i in range(n))

# Constraints
# Only one variant or none at allhttps://claude.ai/chat/496d4252-580a-4205-8b5f-9d3db2e67f4d
for i in range(n):
    pricing += z[i] + z[i + n] <= 1

# A variant v can only be followed by one other variant w, or none at all
for v in V_T:
    pricing += lpSum(y[v, w] for (x, w) in A if x == v ) == z[v]

# A variant v van only be preceded by one other variant w, or none at all
for v in V_T:
    pricing += lpSum(y[w, v] for (w, x) in A if x == v) == z[v]

# One variant should be connected to the split item, for both the lef and right side of the split
pricing += lpSum(y[split, v] for v in V_T) == 1
pricing += lpSum(y[v, split] for v in V_T) == 1

# The size of the variants in a bin should not exceed the size of the bin
def d(v, w):
    if v == split:
        r_v = 0
    elif v < n:
        r_v = T[v].get_y()
    else:
        r_v = T[v - n].get_x()

    if w == split:
        l_w = 0
    elif w < n:
        l_w = T[w].get_x()
    else:
        l_w = T[w - n].get_y()

    return max(r_v, l_w)

pricing += lpSum(T[i].get_c() * (z[i] + z[i + n]) for i in range(n)) + lpSum(d(v, w) * y[(v, w)] for (v, w) in A) <= W

# Subtour elimination
for (v, w) in A:
    if v != split and w != split:
        pricing += p[w] >= p[v] + 1 - n * (1 - y[(v, w)])

pricing.solve(GUROBI(msg=False))

pricing_value = value(pricing.objective)

if pricing_value > 1 + 1e-6:
    print("An improving pattern exists")
else:
    print("No improving pattern exists")

"""
Lines 2 onwards (one line for each piece type): number_of_pieces, total_length,
projected_length_11,2, projected_length_21,2, angle_11,3, angle_21,3, shape_indicator1,4 .
1. Figure 1 indicates the meaning of these variables
2. All lengths in mm
3. Angles in degrees
4. Note that the shape is not relevant to the solution process
"""