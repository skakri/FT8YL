cmake_minimum_required(VERSION 3.22)
project(ft8yl_native C)

# FT8/FT4 codec, a source replacement for FT8TW's prebuilt libft8tw.so.
set(FT8_LIB ${CMAKE_CURRENT_SOURCE_DIR}/ft8_lib)
add_library(ft8tw SHARED
    ft8tw/ft8tw.c
    ft8tw/signal.c
    ft8tw/slot.c
    ${FT8_LIB}/common/monitor.c
    ${FT8_LIB}/fft/kiss_fft.c
    ${FT8_LIB}/fft/kiss_fftr.c
    ${FT8_LIB}/ft8/constants.c
    ${FT8_LIB}/ft8/crc.c
    ${FT8_LIB}/ft8/decode.c
    ${FT8_LIB}/ft8/encode.c
    ${FT8_LIB}/ft8/ldpc.c
    ${FT8_LIB}/ft8/message.c
    ${FT8_LIB}/ft8/text.c)
target_include_directories(ft8tw PRIVATE ${FT8_LIB})
# The original library was built with -O3 -ffast-math; decoder output depends on it.
target_compile_options(ft8tw PRIVATE -O3 -ffast-math)
target_link_libraries(ft8tw PRIVATE log m)

add_library(ft8yl_callsigns SHARED callsigns.c)
target_compile_options(ft8yl_callsigns PRIVATE -Wall -Wextra -Werror)
target_link_libraries(ft8yl_callsigns PRIVATE ft8tw)
