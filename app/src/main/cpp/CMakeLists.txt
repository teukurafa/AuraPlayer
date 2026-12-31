cmake_minimum_required(VERSION 3.22.1)
project("aura_audio_engine")

include(FetchContent)

find_package(oboe REQUIRED CONFIG)

# Unduh & kompilasi RNNoise secara otomatis (static library ringan)
FetchContent_Declare(
    rnnoise_project
    GIT_REPOSITORY https://github.com/tupleapp/rnnoise.git
    GIT_TAG        b191758
    GIT_SHALLOW    TRUE
)
FetchContent_MakeAvailable(rnnoise_project)

add_library(
    aura_audio_engine
    SHARED
    OboeAudioEngine.cpp
)

find_library(log-lib log)

target_link_libraries(
    aura_audio_engine
    rnnoise
    oboe::oboe
    ${log-lib}
)
