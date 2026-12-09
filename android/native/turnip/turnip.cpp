#include <adrenotools/driver.h>
#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>
#include <link.h>
#include <sys/stat.h>
#include <SDL3/SDL_hints.h>
#define VK_NO_PROTOTYPES
#include <vulkan/vulkan.h>
#include <fcntl.h>
#include <unistd.h>
#include <cstring>
#include <string>
#include <vector>

namespace {
constexpr char tag[] = "tMLPocketTurnip";
PFN_vkGetInstanceProcAddr turnipProc = nullptr;
// SDL opens this module as its Vulkan loader. Keep the verified loader alive
// for every instance and surface created during the game process lifetime.
void* turnipLoader = nullptr;

bool libraryLoaded(const std::string& path) {
    struct stat wanted{};
    if (stat(path.c_str(), &wanted) != 0) return false;
    return dl_iterate_phdr([](dl_phdr_info* lib, size_t, void* data) {
        const auto& expected = *static_cast<const struct stat*>(data);
        struct stat loaded{};
        return lib->dlpi_name && stat(lib->dlpi_name, &loaded) == 0 &&
            loaded.st_dev == expected.st_dev && loaded.st_ino == expected.st_ino ? 1 : 0;
    }, &wanted) != 0;
}

bool checkDevice(PFN_vkGetInstanceProcAddr proc, const std::string& path, bool requireTurnipName) {
    auto create = reinterpret_cast<PFN_vkCreateInstance>(proc(nullptr, "vkCreateInstance"));
    if (!create) return false;
    VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    app.pApplicationName = "tML Pocket";
    app.apiVersion = VK_API_VERSION_1_1;
    const char* extensions[] = {"VK_KHR_surface", "VK_KHR_android_surface"};
    VkInstanceCreateInfo info{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    info.pApplicationInfo = &app;
    info.enabledExtensionCount = 2;
    info.ppEnabledExtensionNames = extensions;
    VkInstance instance{};
    const VkResult result = create(&info, nullptr, &instance);
    if (result != VK_SUCCESS) {
        __android_log_print(ANDROID_LOG_WARN, tag, "Turnip surface instance unavailable (%d)", result);
        return false;
    }
    auto enumerate = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(proc(instance, "vkEnumeratePhysicalDevices"));
    auto properties = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(proc(instance, "vkGetPhysicalDeviceProperties"));
    auto destroy = reinterpret_cast<PFN_vkDestroyInstance>(proc(instance, "vkDestroyInstance"));
    uint32_t count = 0;
    bool found = false;
    if (enumerate && properties && enumerate(instance, &count, nullptr) == VK_SUCCESS && count) {
        std::vector<VkPhysicalDevice> devices(count);
        if (enumerate(instance, &count, devices.data()) == VK_SUCCESS) {
            for (uint32_t i = 0; i < count; ++i) {
                VkPhysicalDeviceProperties gpu{};
                properties(devices[i], &gpu);
                __android_log_print(ANDROID_LOG_INFO, tag, "Driver reports %s (vendor %#x)", gpu.deviceName, gpu.vendorID);
                // The SDK can return the system driver when a custom driver fails.
                if (gpu.vendorID == 0x5143 && libraryLoaded(path) &&
                    (!requireTurnipName || strstr(gpu.deviceName, "Turnip"))) {
                    found = true;
                }
            }
        }
    }
    destroy(instance, nullptr);
    return found;
}
VKAPI_ATTR VkResult VKAPI_CALL createInstanceWrapper(
    const VkInstanceCreateInfo* pCreateInfo,
    const VkAllocationCallbacks* pAllocator,
    VkInstance* pInstance) {
    auto realCreate = reinterpret_cast<PFN_vkCreateInstance>(
        turnipProc ? turnipProc(nullptr, "vkCreateInstance") : nullptr);
    if (!realCreate) return VK_ERROR_INITIALIZATION_FAILED;
    if (!pCreateInfo) return realCreate(pCreateInfo, pAllocator, pInstance);

    VkInstanceCreateInfo patchedInfo = *pCreateInfo;
    VkApplicationInfo patchedApp{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    if (pCreateInfo->pApplicationInfo) {
        patchedApp = *pCreateInfo->pApplicationInfo;
    }
    // SDL3 GPU requests Vulkan 1.0; Android 17 WSI calls Vulkan 1.1 vkGetPhysicalDeviceImageFormatProperties2
    // without a KHR fallback, which is NULL in a 1.0 instance dispatch table.
    if (patchedApp.apiVersion < VK_API_VERSION_1_1) {
        __android_log_print(ANDROID_LOG_INFO, tag,
            "Upgrading Vulkan instance apiVersion 0x%x -> 1.1 for Android WSI compatibility",
            patchedApp.apiVersion);
        patchedApp.apiVersion = VK_API_VERSION_1_1;
        patchedInfo.pApplicationInfo = &patchedApp;
        return realCreate(&patchedInfo, pAllocator, pInstance);
    }
    return realCreate(pCreateInfo, pAllocator, pInstance);
}
}

extern "C" __attribute__((visibility("default"))) VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL
vkGetInstanceProcAddr(VkInstance instance, const char* name) {
    if (!turnipProc) return nullptr;
    if (!instance && name && std::strcmp(name, "vkCreateInstance") == 0) {
        return reinterpret_cast<PFN_vkVoidFunction>(createInstanceWrapper);
    }
    return turnipProc(instance, name);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_app_com_tmlpocket_feature_renderers_TurnipDriver_prepare(
    JNIEnv* env,
    jobject,
    jstring nativeDir,
    jstring driverDir,
    jstring libraryName,
    jboolean requireTurnipName) {
    const char* libs = env->GetStringUTFChars(nativeDir, nullptr);
    if (!libs) return false;
    const std::string libDirectory(libs);
    env->ReleaseStringUTFChars(nativeDir, libs);
    const char* staged = env->GetStringUTFChars(driverDir, nullptr);
    if (!staged) return false;
    const std::string driverDirectory(staged);
    env->ReleaseStringUTFChars(driverDir, staged);
    const char* sonameRaw = env->GetStringUTFChars(libraryName, nullptr);
    if (!sonameRaw) return false;
    const std::string soname(sonameRaw);
    env->ReleaseStringUTFChars(libraryName, sonameRaw);
    if (soname.empty() || soname.find('/') != std::string::npos || soname.find("..") != std::string::npos) {
        return false;
    }
    if (!turnipLoader) {
        const std::string driverPath = (!driverDirectory.empty() && driverDirectory.back() == '/')
            ? (driverDirectory + soname)
            : (driverDirectory + "/" + soname);
        void* handle = adrenotools_open_libvulkan(RTLD_NOW | RTLD_LOCAL, ADRENOTOOLS_DRIVER_CUSTOM,
            driverDirectory.c_str(), libDirectory.c_str(), driverDirectory.c_str(),
            soname.c_str(), nullptr, nullptr);
        if (!handle) return false;
        auto proc = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(handle, "vkGetInstanceProcAddr"));
        if (!proc || !checkDevice(proc, driverPath, requireTurnipName != JNI_FALSE)) {
            dlclose(handle);
            return false;
        }
        turnipLoader = handle;
        turnipProc = proc;
    }
    return SDL_SetHintWithPriority(SDL_HINT_VULKAN_LIBRARY,
        (libDirectory + "/libtml_turnip.so").c_str(), SDL_HINT_OVERRIDE);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_app_com_tmlpocket_feature_renderers_TurnipDriver_setTurbo(JNIEnv*, jobject, jboolean enabled) {
    const bool enable = enabled != JNI_FALSE;
    const int kgslFd = open("/dev/kgsl-3d0", O_RDWR);
    if (kgslFd < 0) {
        __android_log_print(ANDROID_LOG_INFO, tag, "GPU turbo (%s) skipped: /dev/kgsl-3d0 unavailable", enable ? "on" : "off");
        return JNI_FALSE;
    }
    close(kgslFd);
    adrenotools_set_turbo(enable);
    __android_log_print(ANDROID_LOG_INFO, tag, "GPU turbo set to %s", enable ? "on" : "off");
    return JNI_TRUE;
}
