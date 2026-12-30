cmake_minimum_required(VERSION 3.22)
project(asoft_render C)

add_library(render SHARED render.c)
target_compile_options(render PRIVATE -O2 -Wall)
target_link_libraries(render android log EGL GLESv3)

# the setup from Apple's native help (Unpack.java): Apple's LZFSE decoder (lzfse/, BSD-3-Clause) for AEA
# segments and IM4P payloads, and hole punching behind a decrypt
add_library(unpack SHARED unpack.c lzfse/lzfse_decode.c lzfse/lzfse_decode_base.c lzfse/lzfse_fse.c lzfse/lzvn_decode_base.c)
target_compile_options(unpack PRIVATE -O3 -Wall -Wno-unused-variable -Wno-unused-function)

# iOS 27's screen (HostedScreen.java, the hosted XNU mode): xnuhost's display.sock on a Surface, with the ring of
# own AHardwareBuffers (xhscreen.c). xhd.c / xhd.h are OneiOS's runtime/display/src as they are (SPDX: MIT);
# xhscreen.c is adapted from the same folder's jni.c. Looks up the newer ASurfaceControl calls at run time.
# foldview.c is the Duo's live fold view (HostedFoldView.java, fold.sock); hwbuf.c the buffers both hand to xnuhost.
# goggles.c draws visionOS's frame for phone goggles, on the GPU.
# camera/ is the app's half of iOS's camera (HostedCamera.java): camlink.c on OneiOS's frame ring.
add_library(xhscreen SHARED xhscreen.c goggles.c xhd.c hwbuf.c foldview.c camera/ring.c camera/camlink.c)
target_compile_options(xhscreen PRIVATE -O2 -Wall -Wextra)
set_source_files_properties(camera/ring.c PROPERTIES COMPILE_OPTIONS "-include;${CMAKE_CURRENT_SOURCE_DIR}/camera/memfd.h")
target_link_libraries(xhscreen android nativewindow log EGL GLESv3)

# the phone's camera behind visionOS (VisionCameraView.java)
add_library(visioncam SHARED visioncam.c)
target_compile_options(visioncam PRIVATE -O2 -Wall -Wextra)
target_link_libraries(visioncam android nativewindow log EGL GLESv3)

# OpenXR host library for VisionVrActivity (Meta Quest 3 / 3S)
add_subdirectory(xr)

# the boot video's AV1 decoder (BootVideo.java): dav1d as a static library from tools/build-dav1d.sh (git-ignored, bootvideo/dav1d/arm64-v8a),
# so this library is built only where that was run. Nothing in the app uses it yet.
set(BV_DAV1D ${CMAKE_CURRENT_SOURCE_DIR}/bootvideo/dav1d/${ANDROID_ABI})
if(EXISTS ${BV_DAV1D}/libdav1d.a)
    add_library(bootvideo SHARED bootvideo/bootvideo_core.c bootvideo/bootvideo_jni.c)
    target_include_directories(bootvideo PRIVATE ${BV_DAV1D}/include)
    target_compile_options(bootvideo PRIVATE -O3 -Wall)
    target_link_libraries(bootvideo ${BV_DAV1D}/libdav1d.a jnigraphics log)
    target_link_options(bootvideo PRIVATE -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
endif()
