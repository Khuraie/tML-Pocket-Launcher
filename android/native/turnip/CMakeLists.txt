# The Vulkan driver is optional and lives entirely in the ARM64 game process.
set(BUILD_SHARED_LIBS OFF)
FetchContent_Declare(adrenotools
    GIT_REPOSITORY https://github.com/bylaws/libadrenotools.git
    GIT_TAG 8fae8ce254dfc1344527e05301e43f37dea2df80)
FetchContent_MakeAvailable(adrenotools)

add_library(tml_turnip SHARED turnip.cpp)
target_link_libraries(tml_turnip PRIVATE adrenotools SDL3-shared android log dl)
add_dependencies(tml_turnip main_hook hook_impl)
