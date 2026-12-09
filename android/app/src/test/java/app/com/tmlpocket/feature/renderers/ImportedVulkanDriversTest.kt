package app.com.tmlpocket.feature.renderers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportedVulkanDriversTest {
    @Test
    fun libraryPatternAllowsHidlAtVersionedCompanionNames() {
        assertTrue(ImportedVulkanDrivers.libraryPattern.matches("libvulkan_freedreno.so"))
        assertTrue(ImportedVulkanDrivers.libraryPattern.matches("vulkan.adreno.so"))
        assertTrue(ImportedVulkanDrivers.libraryPattern.matches("vk_dor.qti.hardware.display.mapper@2.0.so"))
        assertTrue(ImportedVulkanDrivers.libraryPattern.matches("android.hardware.graphics.mapper@4.0.so.1"))
    }

    @Test
    fun libraryPatternRejectsInvalidOrTraversalNames() {
        assertFalse(ImportedVulkanDrivers.libraryPattern.matches("../libvulkan.so"))
        assertFalse(ImportedVulkanDrivers.libraryPattern.matches("sub/libvulkan.so"))
        assertFalse(ImportedVulkanDrivers.libraryPattern.matches(".hidden.so"))
        assertFalse(ImportedVulkanDrivers.libraryPattern.matches("meta.json"))
    }
}
