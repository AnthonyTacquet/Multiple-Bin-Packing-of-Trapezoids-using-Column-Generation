from pulp import *

from pattern import Pattern
from trapezoid import Trapezoid

# The reduced master problem is a minimization problem
prob = LpProblem("RMP", LpMinimize)

# Important, start id from 0, important for the constraints and such
trap_0 = Trapezoid(0, 6, 2, 3, 0)
trap_1 = Trapezoid(1, 4, 1, 1, 1)

pat_0 = Pattern([trap_0])
pat_1 = Pattern([trap_1])

test_patterns = [
    pat_0,
    pat_1,
]

# Add the variables, one variable per pattern
# Continuous and later use branch and bound then maybe
lam = []
for k, pat in enumerate(test_patterns):
    lam.append(prob.add_variable(f"lam_{k}", lowBound=0))

# Add constraints
def a(i, pattern):
    # 1 if the trapezoid with index i is in this pattern, else 0
    # pat.items is a list of trapezoids
    trapezoids = pattern.items
    return 1 if any(trap.id == i for trap in trapezoids) else 0

i = 0
prob += lpSum(a(i, pat) * lam[k] for k, pat in enumerate(test_patterns)) >= 1, f"cover_{i}"

# Objective
# Minimize the amount of patterns
prob += lpSum(lam)

# Solve
prob.solve(GUROBI(msg=False))
print(prob.status)
print(value(prob.objective))
for k in range(len(lam)):
    print(lam[k].name, lam[k].value())


"""
Lines 2 onwards (one line for each piece type): number_of_pieces, total_length,
projected_length_11,2, projected_length_21,2, angle_11,3, angle_21,3, shape_indicator1,4 .
1. Figure 1 indicates the meaning of these variables
2. All lengths in mm
3. Angles in degrees
4. Note that the shape is not relevant to the solution process
"""