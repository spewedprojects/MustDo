cmake_minimum_required(VERSION 3.22.1)
project(whisper_jni C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Static build + hidden symbol visibility prevents ELF symbol clashes with libllama_jni.so
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_CURL OFF CACHE BOOL "" FORCE)
set(WHISPER_SDL2 OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS OFF CACHE BOOL "" FORCE)

set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
set(GGML_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_CPU_AARCH64 ON CACHE BOOL "" FORCE)
set(GGML_CPU_REPACK ON CACHE BOOL "" FORCE)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
    add_compile_options(-O3 -DNDEBUG -fvisibility=hidden -fvisibility-inlines-hidden)
else()
    add_compile_options(-O3 -DNDEBUG -fvisibility=hidden -fvisibility-inlines-hidden)
endif()

set(LOCAL_WHISPER_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/whisper.cpp")

if(EXISTS "${LOCAL_WHISPER_DIR}/CMakeLists.txt")
    message(STATUS "Using local whisper.cpp at ${LOCAL_WHISPER_DIR}")
    set(WHISPER_SRC_DIR "${LOCAL_WHISPER_DIR}")
    add_subdirectory("${WHISPER_SRC_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/whisper_build" EXCLUDE_FROM_ALL)
else()
    include(FetchContent)
    FetchContent_Declare(
        whisper_cpp
        GIT_REPOSITORY https://github.com/ggml-org/whisper.cpp.git
        GIT_TAG v1.7.6
        GIT_SHALLOW TRUE
    )
    FetchContent_MakeAvailable(whisper_cpp)
    set(WHISPER_SRC_DIR "${whisper_cpp_SOURCE_DIR}")
endif()

add_library(whisper_jni SHARED whisper_jni.cpp)

target_include_directories(whisper_jni PRIVATE
    "${WHISPER_SRC_DIR}/include"
    "${WHISPER_SRC_DIR}/ggml/include"
)

find_library(LOG_LIB log)

target_link_libraries(whisper_jni PRIVATE
    whisper
    ggml
    ${LOG_LIB}
)

# 16 KB page alignment for Android 15+ devices
target_link_options(whisper_jni PRIVATE
    "-Wl,-z,max-page-size=16384"
    "-Wl,--exclude-libs,ALL"
)
