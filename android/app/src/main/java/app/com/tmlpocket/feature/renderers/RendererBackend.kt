package app.com.tmlpocket.feature.renderers

enum class RendererBackend(
    val id: String,
    val requiredLibraries: Set<String>,
) {
    GL4ES("gl4es", setOf("libGL_gl4es.so", "libEGL_gl4es.so")),
    ANGLE("angle", setOf("libGLESv2_angle.so", "libEGL_angle.so")),
    MOBILEGL("mobilegl", setOf("libMobileGL.so")),
    MOBILEGLUES("mobileglues", setOf("libmobileglues.so")),
    // Android resolves these dependencies by SONAME after loading their absolute paths.
    DXVK("dxvk", linkedSetOf(
        "libvkd3d-shader.so", "libvkd3d.so", "libvkd3d-utils.so",
        "libdxvk_dxgi.so", "libdxvk_d3d11.so",
    ));

    companion object {
        fun fromId(value: String): RendererBackend? = entries.firstOrNull { it.id == value }
    }
}
