cmake_minimum_required(VERSION 3.22.1)
project("auraplayer")

add_library(
    auraplayer
    SHARED
    native-lib.cpp
    Biquad.cpp
    DspEngine.cpp
)

find_library(log-lib log)

target_link_libraries(
    auraplayer
    ${log-lib}
)
