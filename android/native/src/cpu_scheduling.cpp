#include "cpu_scheduling.hpp"

#include <sched.h>
#include <sys/resource.h>
#include <unistd.h>

#include <array>
#include <cerrno>
#include <climits>
#include <cstdio>
#include <cstdlib>
#include <cstring>

#include "logger.hpp"

namespace {

// Compare a single hardware metric across all cores the calling thread may use.
bool read_core_scores(const cpu_set_t& allowed, const char* attribute, std::array<int, CPU_SETSIZE>& scores) {
    for (int cpu = 0; cpu < CPU_SETSIZE; ++cpu) {
        if (!CPU_ISSET(cpu, &allowed)) continue;
        char path[128];
        std::snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/%s", cpu, attribute);
        FILE* file = std::fopen(path, "r");
        if (!file) return false;
        const bool valid = std::fscanf(file, "%d", &scores[cpu]) == 1 && scores[cpu] > 0;
        std::fclose(file);
        if (!valid) return false;
    }
    return true;
}

}

void mobile_launcher::configure_game_thread_scheduling() {
    const char* profile = std::getenv("TML_PERFORMANCE_PROFILE");
    const char* legacy_mode = std::getenv("TML_CPU_SCHEDULING");
    const bool pin_performance =
        (profile && (std::strcmp(profile, "high") == 0 || std::strcmp(profile, "max") == 0)) ||
        (!profile && legacy_mode && std::strcmp(legacy_mode, "performance") == 0);
    if (!pin_performance) return;
    const bool boost_max = profile && std::strcmp(profile, "max") == 0;
    const int target_nice = boost_max ? -4 : -2;
    if (setpriority(PRIO_PROCESS, 0, target_nice) == 0) {
        __android_log_print(ANDROID_LOG_INFO, "tMLPocketCoreClr", "CPU scheduling: game thread %d priority boosted (nice=%d)", gettid(), target_nice);
    } else if (boost_max) {
        __android_log_print(ANDROID_LOG_INFO, "tMLPocketCoreClr", "CPU scheduling: game thread priority boost unavailable (%s)", std::strerror(errno));
    }

    cpu_set_t allowed;
    CPU_ZERO(&allowed);
    if (sched_getaffinity(0, sizeof(allowed), &allowed) != 0) {
        log_warn("CPU scheduling: cannot read game thread affinity; keeping system scheduling");
        return;
    }

    std::array<int, CPU_SETSIZE> scores{};
    if (!read_core_scores(allowed, "cpu_capacity", scores) &&
        !read_core_scores(allowed, "cpufreq/cpuinfo_max_freq", scores)) {
        log_info("CPU scheduling: no complete core topology; keeping system scheduling");
        return;
    }
    int lowest = INT_MAX;
    int highest = 0;
    for (int cpu = 0; cpu < CPU_SETSIZE; ++cpu) {
        if (!CPU_ISSET(cpu, &allowed)) continue;
        if (scores[cpu] < lowest) lowest = scores[cpu];
        if (scores[cpu] > highest) highest = scores[cpu];
    }
    // All-big SoCs (e.g. Snapdragon 8 Elite, Dimensity 9300/9400) have no slow LITTLE cluster;
    // pinning above lowest would trap the game thread on just 1-2 prime cores and worsen heat/throttling.
    if (highest > 0 && static_cast<long long>(lowest) * 100LL >= static_cast<long long>(highest) * 55LL) {
        log_info("CPU scheduling: all-big topology detected; keeping system scheduling");
        return;
    }
    // Include both big and prime cores on three-cluster devices.
    cpu_set_t performance;
    CPU_ZERO(&performance);
    for (int cpu = 0; cpu < CPU_SETSIZE; ++cpu) {
        if (CPU_ISSET(cpu, &allowed) && scores[cpu] > lowest) CPU_SET(cpu, &performance);
    }
    const int count = CPU_COUNT(&performance);
    if (count == 0) {
        log_info("CPU scheduling: allowed cores have equal capacity; keeping system scheduling");
        return;
    }
    if (sched_setaffinity(0, sizeof(performance), &performance) != 0) {
        __android_log_print(ANDROID_LOG_WARN, "tMLPocketCoreClr", "CPU scheduling: game thread affinity failed: %s", std::strerror(errno));
        return;
    }
    __android_log_print(ANDROID_LOG_INFO, "tMLPocketCoreClr", "CPU scheduling: game thread %d restricted to %d performance cores", gettid(), count);
}
