#include "trapezoid.hpp"

trapezoid::trapezoid() : X(0.0), Y(0.0), C(0.0) {}

trapezoid::trapezoid(double X, double Y, double C) : X(X), Y(Y), C(C) {}

double trapezoid::getX() const {
  if (isFlipped)
    return Y;
  return X;
};

double trapezoid::getY() const {
  if (isFlipped)
    return X;
  return Y;
}

double trapezoid::getC() const { return C; }

std::ostream& operator << (std::ostream &os, const trapezoid &s) {
  return os << "X: " << s.X << "; Y: " << s.Y << "; C: " << s.C;
}
