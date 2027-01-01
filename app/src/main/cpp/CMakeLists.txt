cmake_minimum_required(VERSION 3.22.1)
project(openwhispr_tinyasr LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

set(TINYASR_INCLUDE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/tinyasr/include")
set(TINYASR_JNI_LIB "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libtinyasr.so")
set(HAS_TINYASR 0)

if(EXISTS "${TINYASR_JNI_LIB}")
    message(STATUS "[OpenWhispr] Found prebuilt TinyASR C-API library: ${TINYASR_JNI_LIB}")
    set(HAS_TINYASR 1)
else()
    message(STATUS "[OpenWhispr] Prebuilt libtinyasr.so not bundled yet; building JNI bridge with dynamic dlopen/dlsym hook.")
endif()

add_library(openwhispr_tinyasr SHARED
    tinyasr_jni.cpp
)

target_include_directories(openwhispr_tinyasr PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

if(EXISTS "${TINYASR_INCLUDE_DIR}")
    message(STATUS "[OpenWhispr] Adding TinyASR headers: ${TINYASR_INCLUDE_DIR}")
    target_include_directories(openwhispr_tinyasr PRIVATE "${TINYASR_INCLUDE_DIR}")
endif()

target_compile_definitions(openwhispr_tinyasr PRIVATE
    OPENWHISPR_HAS_TINYASR=${HAS_TINYASR}
    NDEBUG
)

target_compile_options(openwhispr_tinyasr PRIVATE
    -O3
    -ffast-math
    -fno-math-errno
    -fvisibility=default
    -Wall
    -Wextra
    -Wno-unused-parameter
    -Wno-unused-function
)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_compile_options(openwhispr_tinyasr PRIVATE -march=armv8-a+fp+simd)
endif()

find_library(LOG_LIB log)
find_library(ANDROID_LIB android)

target_link_libraries(openwhispr_tinyasr
    ${LOG_LIB}
    ${ANDROID_LIB}
    m
    dl
)
