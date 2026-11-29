cmake_minimum_required(VERSION 3.22.1)
project(dissolve_engine LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

find_package(oboe REQUIRED CONFIG)
find_library(log-lib log)

add_library(
    dissolve_engine
    SHARED
    native_bridge.cpp
)

target_include_directories(
    dissolve_engine
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

target_compile_options(
    dissolve_engine
    PRIVATE
    -Wall
    -Wextra
    -Werror=return-type
)

target_link_libraries(
    dissolve_engine
    PRIVATE
    oboe::oboe
    ${log-lib}
)
