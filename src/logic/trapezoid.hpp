#pragma once
#include <ostream>

struct trapezoid {
  double X;
  double Y;
  double C;

  bool isFlipped = false;

  trapezoid();

  trapezoid(double X, double Y, double C);

  double getX() const;

  double getY() const;

  double getC() const;
};

std::ostream& operator <<(std::ostream& stream, const trapezoid& trapezoid);