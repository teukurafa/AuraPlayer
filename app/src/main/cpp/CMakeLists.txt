cmake_minimum_required(VERSION 3.22.1)

project("auraplayer")

# Tambahkan source file JNI kita
add_library(
    auraplayer
    SHARED
    native-lib.cpp
    # Nanti kita akan menambahkan file JamesDSP/ViPER di sini
)

# Library Android yang dibutuhkan
find_library(log-lib log)
find_library(android-lib android)

target_link_libraries(
    auraplayer
    ${log-lib}
    ${android-lib}
    # Nanti kita tambahkan library JamesDSP di sini
)
