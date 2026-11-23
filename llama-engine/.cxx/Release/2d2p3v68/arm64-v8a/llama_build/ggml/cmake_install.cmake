# Install script for directory: /home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml

# Set the install prefix
if(NOT DEFINED CMAKE_INSTALL_PREFIX)
  set(CMAKE_INSTALL_PREFIX "/usr/local")
endif()
string(REGEX REPLACE "/$" "" CMAKE_INSTALL_PREFIX "${CMAKE_INSTALL_PREFIX}")

# Set the install configuration name.
if(NOT DEFINED CMAKE_INSTALL_CONFIG_NAME)
  if(BUILD_TYPE)
    string(REGEX REPLACE "^[^A-Za-z0-9_]+" ""
           CMAKE_INSTALL_CONFIG_NAME "${BUILD_TYPE}")
  else()
    set(CMAKE_INSTALL_CONFIG_NAME "Release")
  endif()
  message(STATUS "Install configuration: \"${CMAKE_INSTALL_CONFIG_NAME}\"")
endif()

# Set the component getting installed.
if(NOT CMAKE_INSTALL_COMPONENT)
  if(COMPONENT)
    message(STATUS "Install component: \"${COMPONENT}\"")
    set(CMAKE_INSTALL_COMPONENT "${COMPONENT}")
  else()
    set(CMAKE_INSTALL_COMPONENT)
  endif()
endif()

# Install shared libraries without execute permission?
if(NOT DEFINED CMAKE_INSTALL_SO_NO_EXE)
  set(CMAKE_INSTALL_SO_NO_EXE "0")
endif()

# Is this installation the result of a crosscompile?
if(NOT DEFINED CMAKE_CROSSCOMPILING)
  set(CMAKE_CROSSCOMPILING "TRUE")
endif()

# Set default install directory permissions.
if(NOT DEFINED CMAKE_OBJDUMP)
  set(CMAKE_OBJDUMP "/home/santinofl/Android/Sdk/ndk/27.0.12077973/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-objdump")
endif()

if(NOT CMAKE_INSTALL_LOCAL_ONLY)
  # Include the install script for the subdirectory.
  include("/home/santinofl/.gemini/antigravity/scratch/mobilebot/llama-engine/.cxx/Release/2d2p3v68/arm64-v8a/llama_build/ggml/src/cmake_install.cmake")
endif()

if("x${CMAKE_INSTALL_COMPONENT}x" STREQUAL "xUnspecifiedx" OR NOT CMAKE_INSTALL_COMPONENT)
  file(INSTALL DESTINATION "${CMAKE_INSTALL_PREFIX}/lib" TYPE STATIC_LIBRARY FILES "/home/santinofl/.gemini/antigravity/scratch/mobilebot/llama-engine/.cxx/Release/2d2p3v68/arm64-v8a/llama_build/ggml/src/libggml.a")
endif()

if("x${CMAKE_INSTALL_COMPONENT}x" STREQUAL "xUnspecifiedx" OR NOT CMAKE_INSTALL_COMPONENT)
  file(INSTALL DESTINATION "${CMAKE_INSTALL_PREFIX}/include" TYPE FILE FILES
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-cpu.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-alloc.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-backend.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-blas.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-cann.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-cpp.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-cuda.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-opt.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-metal.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-rpc.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-virtgpu.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-sycl.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-vulkan.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-webgpu.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-zendnn.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/ggml-openvino.h"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/native-engines/third_party/llama.cpp/ggml/include/gguf.h"
    )
endif()

if("x${CMAKE_INSTALL_COMPONENT}x" STREQUAL "xUnspecifiedx" OR NOT CMAKE_INSTALL_COMPONENT)
  file(INSTALL DESTINATION "${CMAKE_INSTALL_PREFIX}/lib" TYPE STATIC_LIBRARY FILES "/home/santinofl/.gemini/antigravity/scratch/mobilebot/llama-engine/.cxx/Release/2d2p3v68/arm64-v8a/llama_build/ggml/src/libggml-base.a")
endif()

if("x${CMAKE_INSTALL_COMPONENT}x" STREQUAL "xUnspecifiedx" OR NOT CMAKE_INSTALL_COMPONENT)
  file(INSTALL DESTINATION "${CMAKE_INSTALL_PREFIX}/lib/cmake/ggml" TYPE FILE FILES
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/llama-engine/.cxx/Release/2d2p3v68/arm64-v8a/llama_build/ggml/ggml-config.cmake"
    "/home/santinofl/.gemini/antigravity/scratch/mobilebot/llama-engine/.cxx/Release/2d2p3v68/arm64-v8a/llama_build/ggml/ggml-config-version.cmake"
    )
endif()

