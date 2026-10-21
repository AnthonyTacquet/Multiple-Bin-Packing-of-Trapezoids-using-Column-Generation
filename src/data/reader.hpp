#pragma once
#include "../logic/trapezoid.hpp"
#include <string>
#include <vector>

struct reader {
  std::vector<trapezoid> trapezoids;

  void readFile(std::string filename);

  std::vector<trapezoid> getTrapezoids();
};
