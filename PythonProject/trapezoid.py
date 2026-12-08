class Trapezoid:
    def __init__(self, id, type, tot_len, px, py, shape, count):
        self.id = id
        self.type = type
        self.tot_len = tot_len
        self.px = px
        self.py = py
        self.shape = shape # 1 or 2
        self.count = count

    def get_c(self):
        return self.tot_len - self.px - self.py

    def get_x(self):
        return self.px

    def get_y(self):
        return self.py

    def get_tot_len(self):
        return self.tot_len

    def get_count(self):
        return self.count