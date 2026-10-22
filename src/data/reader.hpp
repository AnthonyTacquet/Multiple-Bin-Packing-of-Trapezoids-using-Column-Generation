#pragma once
#include "../logic/trapezoid.hpp"
#include <string>
#include <vector>

struct reader {
  std::vector<trapezoid> trapezoids;

  void readFile(const std::string& filename);

  const std::vector<trapezoid>& getTrapezoids() const;
};
