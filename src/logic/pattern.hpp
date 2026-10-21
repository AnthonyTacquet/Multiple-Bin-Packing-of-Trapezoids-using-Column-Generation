#pragma once
#include "trapezoid.hpp"
#include <vector>

struct pattern {
  std::vector<trapezoid> trapezoids;
  double binWidth;

  pattern(double binWidth);

  void add(const trapezoid &t);

  int calculateWaste();
};
