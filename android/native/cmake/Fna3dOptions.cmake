set(BUILD_SDL3 ON CACHE BOOL "" FORCE)
set(TRACING_SUPPORT OFF CACHE BOOL "" FORCE)
set(BUILD_DXVK_NATIVE OFF CACHE BOOL "" FORCE)

set(SDL3_INCLUDE_DIRS "${SDL3_SOURCE_DIR}/include")
set(SDL3_LIBRARIES SDL3-shared)

set(CMAKE_SKIP_INSTALL_RULES ON)
add_subdirectory("${LIBS_DIR}/FNA3D" "${CMAKE_BINARY_DIR}/external/FNA3D")
# Apply Android changes to build-tree copies so separate ABIs and build types
# can configure concurrently against the same pinned FNA3D checkout.
set(fna_overlay "${CMAKE_CURRENT_BINARY_DIR}/fna3d-android")
set(fna_patch "${CMAKE_CURRENT_LIST_DIR}/fna3d-android-vulkan.patch")
set(fna_perf_patch "${CMAKE_CURRENT_LIST_DIR}/fna3d-android-vulkan-perf.patch")
set(fna_texture_patch "${CMAKE_CURRENT_LIST_DIR}/fna3d-vulkan-texture-lifetime.patch")
set(gles_patch "${CMAKE_CURRENT_LIST_DIR}/fna3d-android-gles.patch")
set(astc_patch "${CMAKE_CURRENT_LIST_DIR}/fna3d-astc.patch")
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${fna_patch}" "${fna_perf_patch}" "${fna_texture_patch}" "${gles_patch}" "${astc_patch}")
get_target_property(fna_sources FNA3D SOURCES)
foreach(source src/FNA3D.c src/FNA3D_Driver_SDL.c src/FNA3D_Driver_OpenGL.c)
    configure_file("${LIBS_DIR}/FNA3D/${source}" "${fna_overlay}/${source}" COPYONLY)
    list(REMOVE_ITEM fna_sources "${source}")
    list(APPEND fna_sources "${fna_overlay}/${source}")
endforeach()
set(mojo_source MojoShader/mojoshader_opengl.c)
configure_file("${LIBS_DIR}/FNA3D/${mojo_source}" "${fna_overlay}/${mojo_source}" COPYONLY)
get_target_property(mojo_sources mojoshader SOURCES)
list(REMOVE_ITEM mojo_sources "${mojo_source}")
list(APPEND mojo_sources "${fna_overlay}/${mojo_source}")
# GLSL ES requires an explicit precision for sampler3D (Stellamod ps_s3 crash).
set(mojo_profile_source MojoShader/profiles/mojoshader_profile_glsl.c)
configure_file("${LIBS_DIR}/FNA3D/${mojo_profile_source}" "${fna_overlay}/${mojo_profile_source}" COPYONLY)
file(READ "${fna_overlay}/${mojo_profile_source}" mojo_profile_text)
set(gles3_anchor "#define texture2DRectLod textureLod\\");\\n        // highp float for all shaders\\n        output_line(ctx, \\"precision highp float;\\");\\n        output_line(ctx, \\"precision mediump int;\\");")
set(gles3_replacement "${gles3_anchor}\\n        output_line(ctx, \\"precision highp sampler3D;\\");")
string(REPLACE "${gles3_anchor}" "${gles3_replacement}" mojo_profile_text "${mojo_profile_text}")
file(WRITE "${fna_overlay}/${mojo_profile_source}" "${mojo_profile_text}")
list(REMOVE_ITEM mojo_sources "${mojo_profile_source}")
list(APPEND mojo_sources "${fna_overlay}/${mojo_profile_source}")
set_property(TARGET mojoshader PROPERTY SOURCES "${mojo_sources}")
execute_process(
    COMMAND "${GIT_EXECUTABLE}" --git-dir=.unused-git-dir apply --ignore-space-change "${fna_patch}" "${gles_patch}" "${astc_patch}"
    WORKING_DIRECTORY "${fna_overlay}"
    COMMAND_ERROR_IS_FATAL ANY
)
execute_process(
    COMMAND "${GIT_EXECUTABLE}" --git-dir=.unused-git-dir apply --ignore-space-change "${fna_perf_patch}"
    WORKING_DIRECTORY "${fna_overlay}"
    COMMAND_ERROR_IS_FATAL ANY
)
set_property(TARGET FNA3D PROPERTY SOURCES "${fna_sources}")
execute_process(
    COMMAND "${GIT_EXECUTABLE}" --git-dir=.unused-git-dir apply --ignore-space-change "${fna_texture_patch}"
    WORKING_DIRECTORY "${fna_overlay}"
    COMMAND_ERROR_IS_FATAL ANY
)

FetchContent_Declare(arm_astcenc
    URL https://codeload.github.com/ARM-software/astc-encoder/tar.gz/0affb51aaf0e0de3a8b038fa32487d59754a1eed
    URL_HASH SHA256=2dab18a2d89609d45b83b0395b5b0865358edcf65dba440ff7ebb2c74909a682
    DOWNLOAD_EXTRACT_TIMESTAMP TRUE
)
set(ASTCENC_CLI OFF CACHE BOOL "" FORCE)
set(ASTCENC_ISA_NEON ON CACHE BOOL "" FORCE)
FetchContent_MakeAvailable(arm_astcenc)
target_compile_options(astcenc-neon-static PRIVATE "$<$<CONFIG:Debug>:-O2>")
add_library(tml_astc_texture STATIC "${CMAKE_CURRENT_LIST_DIR}/astc_texture.cpp")
target_include_directories(tml_astc_texture PUBLIC "${CMAKE_CURRENT_LIST_DIR}")
target_link_libraries(tml_astc_texture PRIVATE astcenc-neon-static z)
target_link_libraries(FNA3D PRIVATE tml_astc_texture)
if(BUILD_SDL3)
    target_compile_definitions(FNA3D PRIVATE SDL_setenv=SDL_setenv_unsafe)
endif()
set(CMAKE_SKIP_INSTALL_RULES OFF)
