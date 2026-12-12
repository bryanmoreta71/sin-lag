cmake_minimum_required(VERSION 3.22.1)
project(sinlag CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_FLAGS_RELEASE "${CMAKE_CXX_FLAGS_RELEASE} -O3")

add_library(sinlag SHARED engine.cpp)
target_compile_options(sinlag PRIVATE -O3 -Wall -fvisibility=hidden)
target_link_libraries(sinlag log)
