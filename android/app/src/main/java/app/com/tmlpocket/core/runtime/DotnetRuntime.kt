package app.com.tmlpocket.core.runtime

import android.os.Process

enum class DotnetRuntime(val major: String, val version: String, val assets: String) {
    NET10("10", "10.0.4", "runtime"),
    NET11_ARM64("11", "11.0.0", "runtime-arm64-net11"),
    NET11_ARM32("11", "11.0.0", "runtime-arm32");

    val archive get() = "$assets/dotnet.tar.xz"
    val cryptoLibrary get() = "shared/Microsoft.NETCore.App/$version/libSystem.Security.Cryptography.Native.Android.so"

    companion object {
        val supported = if (Process.is64Bit()) listOf(NET10, NET11_ARM64) else listOf(NET11_ARM32)
        fun forLaunch(major: String, optionalRuntimeInstalled: () -> Boolean): DotnetRuntime {
            val preferred = select(major)
            return if (preferred == NET11_ARM64 && !optionalRuntimeInstalled()) NET10 else preferred
        }

        fun select(major: String) = supported.firstOrNull { it.major == major } ?: supported.first()
    }
}
