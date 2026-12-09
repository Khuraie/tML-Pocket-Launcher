#include "converter.h"

#include <cstdio>
#include <jni.h>
#include <lz4.h>
#include <new>

namespace {
std::string path(JNIEnv *env, jstring value)
{
    const char *chars = env->GetStringUTFChars(value, nullptr);
    terraria::require(chars != nullptr, "Unable to read converter path");
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}
}

extern "C" JNIEXPORT jstring JNICALL
Java_app_com_tmlpocket_feature_installation_MobileTerrariaConverter_convertNative(
    JNIEnv *env, jobject, jstring workspace, jstring output, jobject callback, jint mode)
{
    const char *stage = "init";
    try {
        jclass type = env->GetObjectClass(callback);
        jmethodID update = env->GetMethodID(type, "update", "(Ljava/lang/String;II)Z");
        env->DeleteLocalRef(type);
        terraria::require(update != nullptr, "Mobile conversion progress method is missing");
        const auto report = terraria::convert(path(env, workspace), path(env, output),
            [&](const char *stageName, int current, int total) {
                jstring label = env->NewStringUTF(stageName);
                terraria::require(label != nullptr, "Unable to report conversion progress");
                bool active = env->CallBooleanMethod(callback, update, label, current, total);
                env->DeleteLocalRef(label);
                if (env->ExceptionCheck()) throw std::runtime_error("Conversion progress callback failed");
                if (!active) throw std::runtime_error("Mobile Terraria conversion cancelled");
            }, &stage, static_cast<terraria::ConversionMode>(mode));
        return env->NewStringUTF(report.c_str());
    } catch (const std::bad_alloc &) {
        if (!env->ExceptionCheck()) {
            char message[160];
            std::snprintf(message, sizeof(message),
                "Out of memory while converting Terraria PE assets (stage: %s)", stage);
            env->ThrowNew(env->FindClass("java/io/IOException"), message);
        }
        return nullptr;
    } catch (const std::exception &failure) {
        if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/io/IOException"), failure.what());
        return nullptr;
    }
}

extern "C" JNIEXPORT int tml_pe_decode_lz4(const void *source, int sourceLength, void *output, int outputLength)
{
    if (!source || !output || sourceLength <= 0 || outputLength <= 0) return -1;
    return LZ4_decompress_safe(static_cast<const char *>(source), static_cast<char *>(output),
        sourceLength, outputLength);
}
