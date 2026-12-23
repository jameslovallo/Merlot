cmake_minimum_required(VERSION 3.22.1)

project(merlot_xserver C)

set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O2 -Wno-unused-function -Wimplicit-function-declaration")

include_directories(include)

add_library(winlator SHARED
            src/drawable.c
            src/gpu_helper.c
            src/sysvshared_memory.c
            src/xconnector_epoll.c
            src/xinput_stream.c
            src/xoutput_stream.c
            src/arrays.c
            src/ring_buffer.c
            src/wine_registry_editor.c
            src/jni_registration.c)

target_link_libraries(winlator
                      log
                      android
                      jnigraphics
                      EGL
                      GLESv2
                      GLESv3)

# Loaded by Wine's winex11.so (libandroid-sysvshm.so); see src/android_sysvshm.c.
add_library(android_sysvshm SHARED src/android_sysvshm.c)
target_link_options(android_sysvshm PRIVATE -Wl,-z,max-page-size=16384)

target_link_options(winlator PRIVATE -Wl,-z,max-page-size=16384)
