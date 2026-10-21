#pragma once

struct trapezoid {
  double X;
  double Y;
  double C;

  bool isFlipped = false;

  trapezoid() : X(0.0), Y(0.0), C(0.0) {};

  trapezoid(double X, double Y, double C) : X(X), Y(Y), C(C) {};

  double getX() const {
    if (isFlipped)
      return Y;
    return X;
  };

  double getY() const {
    if (isFlipped)
      return X;
    return Y;
  }

  double getC() const { return C; }
};
