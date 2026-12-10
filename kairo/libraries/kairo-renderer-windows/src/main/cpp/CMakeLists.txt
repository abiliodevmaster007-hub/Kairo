cmake_minimum_required(VERSION 3.20)
project(kairo_render_win LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

find_package(JNI REQUIRED)

add_library(kairo_render_win SHARED
    kairo_win_engine.hpp
    kairo_win_engine.cpp
)

target_compile_definitions(kairo_render_win PRIVATE
    NOMINMAX
    WIN32_LEAN_AND_MEAN
    UNICODE
    _UNICODE
)

if (MSVC)
    target_compile_options(kairo_render_win PRIVATE /W4 /EHsc /utf-8)
else()
    target_compile_options(kairo_render_win PRIVATE -Wall -Wextra)
endif()

target_link_libraries(kairo_render_win PRIVATE
    JNI::JNI
    d2d1
    dwrite
    dxgi
    d3d11
    windowscodecs
    imm32
    user32
    gdi32
    dwmapi
    ole32
)

set_target_properties(kairo_render_win PROPERTIES
    PREFIX ""
    OUTPUT_NAME "kairo_render_win"
)

add_executable(KairoLauncher WIN32
    kairo_launcher.cpp
)

target_compile_definitions(KairoLauncher PRIVATE
    NOMINMAX
    WIN32_LEAN_AND_MEAN
    UNICODE
    _UNICODE
)

if (MSVC)
    target_compile_options(KairoLauncher PRIVATE /W4 /EHsc /utf-8)
else()
    target_compile_options(KairoLauncher PRIVATE -Wall -Wextra)
endif()

target_link_libraries(KairoLauncher PRIVATE
    user32
)

set_target_properties(KairoLauncher PROPERTIES
    OUTPUT_NAME "KairoLauncher"
)
