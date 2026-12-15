cmake_minimum_required(VERSION 3.22.1)
project(mobilebot_sa3 LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(SA3_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../native-engines/third_party/sa3.cpp")

set(SA3_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(SA3_BUILD_SAT OFF CACHE BOOL "" FORCE)
set(SA3_STATIC ON CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

add_subdirectory("${SA3_DIR}" sa3_build EXCLUDE_FROM_ALL)

add_library(mobilebot_sa3 SHARED
    sa3_jni.cpp
)
target_include_directories(mobilebot_sa3 PRIVATE "${SA3_DIR}/src")
target_link_libraries(mobilebot_sa3 PRIVATE sa3_shared sa3 log android)
target_link_options(mobilebot_sa3 PRIVATE -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
