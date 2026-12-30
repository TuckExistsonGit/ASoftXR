# SPDX-License-Identifier: MIT
# OpenXR + EGL/GLES3 host library for VisionVrActivity (Meta Quest 3 / 3S).
cmake_minimum_required(VERSION 3.22)

find_package(OpenXR REQUIRED CONFIG)

add_library(asoftxr SHARED
    xr_host.c
    ${CMAKE_CURRENT_SOURCE_DIR}/../xhd.c
    ${CMAKE_CURRENT_SOURCE_DIR}/../hwbuf.c
)
target_include_directories(asoftxr PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/..
)
target_compile_options(asoftxr PRIVATE -O2 -Wall -Wextra)
target_link_libraries(asoftxr
    OpenXR::openxr_loader
    android
    nativewindow
    log
    EGL
    GLESv3
    m
)
