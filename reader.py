from trapezoid import Trapezoid

class Reader:
    def __init__(self, filename: str):
        self.filename = filename

    def read(self):
        file = open(self.filename, "r")
        max_tot_len = 0

        trapezoids = []
        type = 0
        id = 0
        first = True

        for line in file:
            if first:
                first = False
                continue

            values = line.strip().replace('\t', ' ').split()
            print(values)

            count = int(values[0])
            tot_len = int(values[1])
            px = int(values[2])
            py = int(values[3])
            shape = int(values[6])

            if tot_len > max_tot_len:
                max_tot_len = tot_len

            for i in range(count):
                trapezoids.append(Trapezoid(id, type, tot_len, px, py, shape))
                id += 1

            type += 1

        file.close()
        return trapezoids, max_tot_len