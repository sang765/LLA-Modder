cmake_minimum_required(VERSION 3.22)
project(procname LANGUAGES C)

add_library(procname SHARED procname.c)
target_link_options(procname PRIVATE -Wl,-z,max-page-size=16384)
