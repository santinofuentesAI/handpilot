cmake_minimum_required(VERSION 3.22.1)
project(mobilebot_engines LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

option(MOBILEBOT_WITH_LLAMA_CPP "Link upstream llama.cpp target" OFF)
if(EXISTS "${CMAKE_CURRENT_SOURCE_DIR}/third_party/stable-diffusion.cpp/CMakeLists.txt")
    option(MOBILEBOT_WITH_SD_CPP "Link upstream stable-diffusion.cpp target" ON)
else()
    option(MOBILEBOT_WITH_SD_CPP "Link upstream stable-diffusion.cpp target" OFF)
endif()
option(MOBILEBOT_WITH_SHERPA_ONNX "Link upstream sherpa-onnx C-API" OFF)
option(MOBILEBOT_BUILD_TESTS "Build host C++ unit tests" OFF)

add_library(mobilebot_core STATIC
    src/engine_core.cpp
)
target_include_directories(mobilebot_core PUBLIC src)

if(MOBILEBOT_WITH_SD_CPP)
    set(SD_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
    set(SD_WEBP OFF CACHE BOOL "" FORCE)
    set(SD_WEBM OFF CACHE BOOL "" FORCE)
    set(SD_BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
    set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
    set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
    set(CMAKE_POSITION_INDEPENDENT_CODE ON)
    add_subdirectory(third_party/stable-diffusion.cpp EXCLUDE_FROM_ALL)
    target_link_libraries(mobilebot_core PUBLIC stable-diffusion)
    target_compile_definitions(mobilebot_core PUBLIC MOBILEBOT_WITH_SD_CPP=1)
endif()

if(ANDROID)
    # Baseline ARMv8.0-A compatibility across all arm64-v8a Android devices (no dotprod SIGILL on budget SoCs)
    if(${ANDROID_ABI} STREQUAL "arm64-v8a")
        target_compile_options(mobilebot_core PRIVATE -O3 -ffast-math)
    endif()

    add_library(mobilebot_engines SHARED
        src/jni_bridge.cpp
    )
    target_link_libraries(mobilebot_engines PRIVATE mobilebot_core log android)
    # Hide static stable-diffusion/ggml symbols and enforce 16 KB ELF LOAD alignment
    # required for Android 15+ (API 35) 16 KB page-size devices
    target_link_options(mobilebot_engines PRIVATE -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
endif()

if(MOBILEBOT_BUILD_TESTS AND NOT ANDROID)
    enable_testing()
    add_executable(engine_core_test tests/engine_core_test.cpp)
    target_link_libraries(engine_core_test PRIVATE mobilebot_core)
    add_test(NAME engine_core_test COMMAND engine_core_test)
endif()
