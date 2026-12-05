cmake_minimum_required(VERSION 3.22)
project(scriptbench C)
set(CMAKE_C_STANDARD 11)
add_library(scriptbench SHARED bridge.c quickjs/quickjs.c quickjs/libregexp.c
    quickjs/libunicode.c quickjs/cutils.c quickjs/dtoa.c)
target_compile_definitions(scriptbench PRIVATE _GNU_SOURCE CONFIG_VERSION="2026-06-04")
target_compile_options(scriptbench PRIVATE -fvisibility=hidden)
target_link_options(scriptbench PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(scriptbench m)
