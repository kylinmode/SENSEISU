cmake_minimum_required(VERSION 3.22)
project(ssu_host C)

add_library(ssu_host SHARED host.c)
target_compile_options(ssu_host PRIVATE -O2 -fvisibility=hidden -Wno-unused-parameter)
target_link_libraries(ssu_host log dl)
