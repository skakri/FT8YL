cmake_minimum_required(VERSION 3.22)
project(ft8yl_callsigns C)

add_library(ft8yl_callsigns SHARED callsigns.c)
target_compile_options(ft8yl_callsigns PRIVATE -Wall -Wextra -Werror)
target_link_libraries(ft8yl_callsigns PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libft8tw.so")
