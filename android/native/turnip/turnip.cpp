#include <jni.h>

extern "C" {
bool rs_turnip_prepare(
    const char* native_dir,
    const char* driver_dir,
    const char* tmp_lib_dir,
    const char* library_name,
    bool require_qualcomm);
bool rs_turnip_set_turbo(bool enabled);
void rs_turnip_clear_hint(void);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_app_com_tmlpocket_feature_renderers_TurnipDriver_prepare(
    JNIEnv* env,
    jobject,
    jstring nativeDir,
    jstring driverDir,
    jstring tmpLibDir,
    jstring libraryName,
    jboolean requireQualcomm) {
    if (nativeDir == nullptr || driverDir == nullptr || tmpLibDir == nullptr || libraryName == nullptr) {
        return JNI_FALSE;
    }
    const char* libs = env->GetStringUTFChars(nativeDir, nullptr);
    if (libs == nullptr) {
        return JNI_FALSE;
    }
    const char* staged = env->GetStringUTFChars(driverDir, nullptr);
    if (staged == nullptr) {
        env->ReleaseStringUTFChars(nativeDir, libs);
        return JNI_FALSE;
    }
    const char* tmpDir = env->GetStringUTFChars(tmpLibDir, nullptr);
    if (tmpDir == nullptr) {
        env->ReleaseStringUTFChars(driverDir, staged);
        env->ReleaseStringUTFChars(nativeDir, libs);
        return JNI_FALSE;
    }
    const char* soname = env->GetStringUTFChars(libraryName, nullptr);
    if (soname == nullptr) {
        env->ReleaseStringUTFChars(tmpLibDir, tmpDir);
        env->ReleaseStringUTFChars(driverDir, staged);
        env->ReleaseStringUTFChars(nativeDir, libs);
        return JNI_FALSE;
    }
    const bool ok = rs_turnip_prepare(libs, staged, tmpDir, soname, requireQualcomm != JNI_FALSE);
    env->ReleaseStringUTFChars(libraryName, soname);
    env->ReleaseStringUTFChars(tmpLibDir, tmpDir);
    env->ReleaseStringUTFChars(driverDir, staged);
    env->ReleaseStringUTFChars(nativeDir, libs);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_app_com_tmlpocket_feature_renderers_TurnipDriver_setTurbo(JNIEnv*, jobject, jboolean enabled) {
    return rs_turnip_set_turbo(enabled != JNI_FALSE) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_app_com_tmlpocket_feature_renderers_TurnipDriver_clearHint(JNIEnv*, jobject) {
    rs_turnip_clear_hint();
}
