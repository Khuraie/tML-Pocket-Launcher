#include <adrenotools/driver.h>
#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>
#include <SDL3/SDL_hints.h>
#define VK_NO_PROTOTYPES
#include <vulkan/vulkan.h>
#include <cstring>
#include <string>
#include <vector>

namespace {
constexpr char tag[] = "tMLPocketTurnip";
PFN_vkGetInstanceProcAddr turnipProc = nullptr;
// SDL opens this module as its Vulkan loader. Keep the verified loader alive
// for every instance and surface created during the game process lifetime.
void* turnipLoader = nullptr;

bool checkDevice(PFN_vkGetInstanceProcAddr proc) {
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
                if (gpu.vendorID == 0x5143 && strstr(gpu.deviceName, "Turnip")) found = true;
            }
        }
    }
    destroy(instance, nullptr);
    return found;
}
}

extern "C" __attribute__((visibility("default"))) VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL
vkGetInstanceProcAddr(VkInstance instance, const char* name) {
    return turnipProc ? turnipProc(instance, name) : nullptr;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_app_com_tmlpocket_feature_renderers_TurnipDriver_prepare(JNIEnv* env, jobject, jstring nativeDir, jstring driverDir) {
    const char* libs = env->GetStringUTFChars(nativeDir, nullptr);
    if (!libs) return false;
    const std::string libDirectory(libs);
    env->ReleaseStringUTFChars(nativeDir, libs);
    const char* staged = env->GetStringUTFChars(driverDir, nullptr);
    if (!staged) return false;
    const std::string driverDirectory(staged);
    env->ReleaseStringUTFChars(driverDir, staged);
    if (!turnipLoader) {
        void* handle = adrenotools_open_libvulkan(RTLD_NOW | RTLD_LOCAL, ADRENOTOOLS_DRIVER_CUSTOM,
            driverDirectory.c_str(), libDirectory.c_str(), driverDirectory.c_str(),
            "libvulkan_freedreno.so", nullptr, nullptr);
        if (!handle) return false;
        auto proc = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(handle, "vkGetInstanceProcAddr"));
        if (!proc || !checkDevice(proc)) {
            dlclose(handle);
            return false;
        }
        turnipLoader = handle;
        turnipProc = proc;
    }
    return SDL_SetHintWithPriority(SDL_HINT_VULKAN_LIBRARY,
        (libDirectory + "/libtml_turnip.so").c_str(), SDL_HINT_OVERRIDE);
}
