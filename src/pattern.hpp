#pragma once
#include "trapezoid.hpp"
#include <algorithm>
#include <stdexcept>
#include <vector>

struct pattern {
  std::vector<trapezoid> trapezoids;
  double binWidth;

  pattern(double binWidth) : binWidth(binWidth) {}

  void add(const trapezoid &t) {
    // checks if trapezoid does not exceed length of bin.
    if (t.getC() + t.getX() + t.getY() > binWidth)
      throw std::invalid_argument(
          "length of the trapezoid exceeds the bin width");
    trapezoids.push_back(t);
  }

  int calculateWaste() {
    double waste = binWidth;

    // Check if vector not empty
    if (trapezoids.empty())
      return waste;

    // Remove left slope length and base length of first trapezoid.
    waste -= trapezoids[0].getC();
    waste -= trapezoids[0].getX();

    // Remove width current trapezoids and maximum length between previous
    // and current slope
    for (int i = 1; i < trapezoids.size(); i++) {
      waste -= trapezoids[i].getC();
      waste -= std::max(trapezoids[i - 1].getY(), trapezoids[i].getX());
    }

    if (waste < 0)
      throw std::runtime_error("waste is negative");

    return waste;
  }
};
