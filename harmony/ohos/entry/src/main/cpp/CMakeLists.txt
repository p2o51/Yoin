# Sing (yoin/sing/, docs/platforms.md): plays a song with its vocals turned down, live. Loaded at run time, only where
# the system can separate vocals (HarmonyOS 6 with an NPU).
cmake_minimum_required(VERSION 3.16)
project(yoinsing CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(yoinsing SHARED
    sing/decoder.cpp
    sing/napi.cpp
    sing/net_transport.cpp
    sing/player.cpp
    sing/suite_separator.cpp)
target_compile_options(yoinsing PRIVATE -O2 -Wall -Wextra -fvisibility=hidden)
target_link_libraries(yoinsing PRIVATE
    libace_napi.z.so libhilog_ndk.z.so libohaudio.so libqos.so
    libnative_media_codecbase.so libnative_media_core.so libnative_media_acodec.so
    libnative_media_avdemuxer.so libnative_media_avsource.so)
