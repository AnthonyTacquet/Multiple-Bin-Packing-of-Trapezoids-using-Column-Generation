cmake_minimum_required(VERSION 4.3)
project(Multiple_Bin_Packing_of_Trapezoids_using_Column_Generation)

set(CMAKE_CXX_STANDARD 14)

include_directories(src/data)
include_directories(src/logic)

add_executable(Multiple_Bin_Packing_of_Trapezoids_using_Column_Generation
        src/data/reader.hpp
        src/logic/branch-and-price.cpp
        src/logic/branch-and-price.hpp
        src/logic/pattern.cpp
        src/logic/pattern.hpp
        src/logic/trapezoid.cpp
        src/logic/trapezoid.hpp
        src/main.cpp
        src/data/reader.cpp)
