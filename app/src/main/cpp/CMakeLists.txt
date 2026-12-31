cmake_minimum_required(VERSION 3.22.1)
project("aura_audio_engine")

find_package(oboe REQUIRED CONFIG)

add_library(
    aura_audio_engine
    SHARED
    OboeAudioEngine.cpp
)

find_library(log-lib log)

target_link_libraries(
    aura_audio_engine
    oboe::oboe
    ${log-lib}
)
