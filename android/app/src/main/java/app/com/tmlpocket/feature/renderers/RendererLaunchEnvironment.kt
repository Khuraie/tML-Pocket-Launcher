package app.com.tmlpocket.feature.renderers

import java.io.File

object RendererLaunchEnvironment {
    fun forRenderer(renderer: StagedRenderer?): Map<String, String> =
        if (renderer == null) emptyMap()
        else buildMap {
            if (renderer.backend == RendererBackend.DXVK) {
                put("DXVK_DXGI_PATH", File(renderer.libraryDirectory, "libdxvk_dxgi.so").absolutePath)
                put("DXVK_D3D11_PATH", File(renderer.libraryDirectory, "libdxvk_d3d11.so").absolutePath)
                put("TML_VULKAN_GLES_FALLBACK", "1")
                put("FNA3D_FORCE_DRIVER", "D3D11")
                return@buildMap
            }
            put("FNA3D_OPENGL_DRIVER", renderer.backend.id)
            put("RALCORE_NATIVEDIR", renderer.libraryDirectory.absolutePath)
            when (renderer.backend) {
                RendererBackend.GL4ES -> {
                    put("FNA3D_OPENGL_LIBRARY", File(renderer.libraryDirectory, "libGL_gl4es.so").absolutePath)
                    // GL4ES exposes desktop GL to FNA3D and selects its GLES backend at library load.
                    put("FNA3D_OPENGL_FORCE_ES3", "0")
                    put("LIBGL_ES", "3")
                    put("FNA3D_MOJOSHADER_PROFILE", "glsl120")
                }
                RendererBackend.MOBILEGL -> {
                    put("FNA3D_OPENGL_LIBRARY", File(renderer.libraryDirectory, "libMobileGL.so").absolutePath)
                    put("FNA3D_OPENGL_FORCE_ES3", "0")
                    put("FNA3D_OPENGL_FORCE_CORE_PROFILE", "1")
                    // DirectGLES needs explicit varyings for texture coordinates.
                    put("FNA3D_MOJOSHADER_PROFILE", "glsles3")
                    put("MOBILEGL_BACKEND_TYPE", "DirectGLES")
                }
                RendererBackend.MOBILEGLUES -> {
                    put("FNA3D_OPENGL_LIBRARY", File(renderer.libraryDirectory, "libmobileglues.so").absolutePath)
                    put("FNA3D_OPENGL_FORCE_ES3", "0")
                    put("FNA3D_MOJOSHADER_PROFILE", "glsles3")
                    val mgDir = File(renderer.libraryDirectory, "mg-data").apply { mkdirs() }
                    put("MG_DIR_PATH", mgDir.absolutePath)
                }
                RendererBackend.ANGLE -> {
                    put("FNA3D_OPENGL_LIBRARY", File(renderer.libraryDirectory, "libGLESv2_angle.so").absolutePath)
                }
                RendererBackend.DXVK -> Unit
            }
        }
}
