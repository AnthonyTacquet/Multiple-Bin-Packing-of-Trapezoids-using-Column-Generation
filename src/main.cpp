#include <iostream>

#include "reader.hpp"
#include "trapezoid.hpp"

void generateStartPatterns() {}

void calculateDualPrices() {}

int main() {
    reader reader;
    reader.readFile("../resources/test1.csv");

    const std::vector<trapezoid>& trapezoids = reader.getTrapezoids();

    for (trapezoid t : trapezoids) {
        std::cout << t << std::endl;
    }

    generateStartPatterns();
    calculateDualPrices();
    return 0;
}