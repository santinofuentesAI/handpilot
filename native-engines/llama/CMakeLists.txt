cmake_minimum_required(VERSION 3.22.1)
project(mobilebot_llama LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(LLAMA_ALL_WARNINGS OFF CACHE BOOL "" FORCE)

set(MOBILEBOT_LLAMA_LIB_NAME "mobilebot_llama" CACHE STRING "Output shared library name")

add_subdirectory(../third_party/llama.cpp ${CMAKE_CURRENT_BINARY_DIR}/llama_build EXCLUDE_FROM_ALL)

add_library(${MOBILEBOT_LLAMA_LIB_NAME} SHARED
    src/llama_jni.cpp
)

if(ANDROID)
    target_compile_options(${MOBILEBOT_LLAMA_LIB_NAME} PRIVATE -O3)
endif()

target_link_libraries(${MOBILEBOT_LLAMA_LIB_NAME} PRIVATE llama log android)

# Hide all static llama/ggml symbols so libmobilebot_llama*.so NEVER collides with
# stable-diffusion.cpp's ggml symbols inside libmobilebot_engines.so, and enforce
# 16 KB ELF LOAD alignment for Android 15+ (API 35) 16 KB page-size devices.
target_link_options(${MOBILEBOT_LLAMA_LIB_NAME} PRIVATE -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
