package app.com.tmlpocket.feature.launcher

import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StorageUsageBreakdownTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun writeSized(parent: File, relative: String, size: Int): File =
        File(parent, relative).apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(size))
        }

    @Test
    fun measuresAllCategoriesAcrossInstancesWithoutOverlap() {
        val filesDir = temp.newFolder("files")
        val cacheDir = temp.newFolder("cache")
        val noBackupDir = temp.newFolder("no-backup")
        val packageRoot = File(filesDir, "game-packages")

        // Terraria editions + PE texture cache = 2000
        writeSized(packageRoot, "games/terraria-steam/Content/item.xnb", 1000)
        writeSized(packageRoot, "games/terraria-android/Content/font.xnb", 400)
        writeSized(noBackupDir, "pe-textures/hash1/textures.bin", 600)

        // tModLoader versions = 1200
        writeSized(packageRoot, "games/tmodloader/tModLoader.dll", 500)
        writeSized(packageRoot, "games/tmodloader-uuid-1/tModLoader.dll", 700)

        // Mods & Resource Packs across 2 instances = 1800
        writeSized(filesDir, "userdata/Mods/calamity.tmod", 900)
        writeSized(filesDir, "userdata/ResourcePacks/pack.zip", 300)
        writeSized(filesDir, "userdata/ResourcePacks.inactive/old.zip", 150)
        writeSized(filesDir, "instances/inst-1/userdata/Mods/thorium.tmod", 450)

        // Saves & Backups across 2 instances = 2000
        writeSized(filesDir, "userdata/Players/hero.plr", 200)
        writeSized(filesDir, "userdata/Worlds/world.wld", 800)
        writeSized(filesDir, "userdata/ConfigBackups/2026/config.json", 50)
        writeSized(filesDir, "instances/inst-1/userdata/Worlds/alt.wld", 350)
        writeSized(filesDir, "backups/default/snapshot.zip", 600)

        // Runtimes & Plugins = 4000
        writeSized(filesDir, "runtime/libcoreclr.so", 1100)
        writeSized(filesDir, "runtime-arm64-net11/dotnet", 1300)
        writeSized(filesDir, "launcher/MobileLauncher.Host.dll", 250)
        writeSized(filesDir, "renderers/dxvk.so", 350)
        writeSized(filesDir, "renderer-packages/pkg.apk", 400)
        writeSized(filesDir, "mod-development/ref.dll", 100)
        writeSized(filesDir, "control-layout-packs/pack.json", 75)
        writeSized(noBackupDir, "vulkan-drivers/turnip.so", 425)

        // ASTC texture caches = 500
        writeSized(cacheDir, "astc-6x6-v1/a.astc", 320)
        writeSized(cacheDir, "astc-6x6-legacy-v1/b.astc", 180)

        // Shader & pipeline caches = 650
        writeSized(cacheDir, "turnip-shader-cache/mesa/s.bin", 260)
        writeSized(cacheDir, "dxvk-state-cache/d.bin", 140)
        writeSized(cacheDir, "vk_pipeline_cache.bin", 200)
        writeSized(cacheDir, "vk_pipeline_cache.bin.tmp", 50)

        // Download & update APK temp caches = 1100
        writeSized(cacheDir, "package-1.import", 120)
        writeSized(cacheDir, "tml-2.zip", 180)
        writeSized(cacheDir, "workshop-3.bin", 100)
        writeSized(filesDir, "downloads/tml-v2026.zip", 220)
        writeSized(filesDir, "downloads/release-1.zip", 80)
        writeSized(cacheDir, "launcher-updates/update-a.apk", 150)
        writeSized(cacheDir, "apk-updates/update-b.apk", 250)

        // Unrelated or directory-typed entries must not be counted in download cache
        writeSized(cacheDir, "unrelated.tmp", 9999)
        writeSized(cacheDir, "package-dir/nested.bin", 9999)
        writeSized(filesDir, "downloads/other.tmp", 9999)

        val breakdown = StorageUsageBreakdown.measure(
            filesDir = filesDir,
            cacheDir = cacheDir,
            noBackupFilesDir = noBackupDir,
            packageRoot = packageRoot,
            dataRoot = filesDir,
        )

        assertEquals(2000L, breakdown.terrariaBytes)
        assertEquals(1200L, breakdown.tmodloaderBytes)
        assertEquals(1800L, breakdown.modsBytes)
        assertEquals(2000L, breakdown.savesAndBackupsBytes)
        assertEquals(4000L, breakdown.runtimesAndPluginsBytes)
        assertEquals(500L, breakdown.astcCacheBytes)
        assertEquals(650L, breakdown.shaderCacheBytes)
        assertEquals(1100L, breakdown.downloadCacheBytes)
        assertEquals(2, breakdown.instanceCount)
        assertEquals(13_250L, breakdown.totalBytes)
    }

    @Test
    fun measuresSharedDataRootSeparatelyFromPrivateFiles() {
        val filesDir = temp.newFolder("private-files")
        val sharedRoot = temp.newFolder("shared-storage")
        val cacheDir = temp.newFolder("cache")
        val noBackupDir = temp.newFolder("no-backup")
        val packageRoot = File(filesDir, "game-packages")

        writeSized(packageRoot, "games/terraria/Content/img.xnb", 512)
        writeSized(filesDir, "userdata/Mods/stale-private.tmod", 9999)
        writeSized(sharedRoot, "userdata/Mods/active-shared.tmod", 256)
        writeSized(sharedRoot, "userdata/Worlds/main.wld", 384)
        writeSized(sharedRoot, "backups/default/save.zip", 128)

        val breakdown = StorageUsageBreakdown.measure(
            filesDir = filesDir,
            cacheDir = cacheDir,
            noBackupFilesDir = noBackupDir,
            packageRoot = packageRoot,
            dataRoot = sharedRoot,
        )

        assertEquals(512L, breakdown.terrariaBytes)
        assertEquals(256L, breakdown.modsBytes)
        assertEquals(512L, breakdown.savesAndBackupsBytes)
        assertEquals(1, breakdown.instanceCount)
        assertEquals(1280L, breakdown.totalBytes)
    }

    @Test
    fun missingDirectoriesReturnZeroBreakdown() {
        val missingRoot = File(temp.root, "does-not-exist")
        val breakdown = StorageUsageBreakdown.measure(
            filesDir = File(missingRoot, "files"),
            cacheDir = File(missingRoot, "cache"),
            noBackupFilesDir = File(missingRoot, "no-backup"),
            packageRoot = File(missingRoot, "game-packages"),
            dataRoot = File(missingRoot, "shared"),
        )

        assertEquals(StorageUsageBreakdown(), breakdown)
        assertEquals(0L, breakdown.totalBytes)
    }

    @Test
    fun symbolicLinksAreNeverFollowed() {
        val filesDir = temp.newFolder("sym-files")
        val cacheDir = temp.newFolder("sym-cache")
        val noBackupDir = temp.newFolder("sym-no-backup")
        val packageRoot = File(filesDir, "game-packages")
        val externalDir = temp.newFolder("external")
        val externalFile = writeSized(externalDir, "huge.bin", 4096)

        val modsDir = File(filesDir, "userdata/Mods").apply { mkdirs() }
        writeSized(modsDir, "real.tmod", 100)
        val gamesDir = File(packageRoot, "games").apply { mkdirs() }
        val updateDir = File(cacheDir, "launcher-updates").apply { mkdirs() }

        val linksCreated = runCatching {
            Files.createSymbolicLink(File(modsDir, "linked.tmod").toPath(), externalFile.toPath())
            Files.createSymbolicLink(File(modsDir, "loop").toPath(), modsDir.toPath())
            Files.createSymbolicLink(File(gamesDir, "terraria-linked").toPath(), externalDir.toPath())
            Files.createSymbolicLink(File(cacheDir, "package-linked.zip").toPath(), externalFile.toPath())
            Files.createSymbolicLink(File(updateDir, "linked.apk").toPath(), externalFile.toPath())
        }.isSuccess
        assumeTrue("Symbolic links not supported in this test environment", linksCreated)

        val breakdown = StorageUsageBreakdown.measure(
            filesDir = filesDir,
            cacheDir = cacheDir,
            noBackupFilesDir = noBackupDir,
            packageRoot = packageRoot,
            dataRoot = filesDir,
        )

        assertEquals(0L, breakdown.terrariaBytes)
        assertEquals(100L, breakdown.modsBytes)
        assertEquals(0L, breakdown.downloadCacheBytes)
        assertEquals(100L, breakdown.totalBytes)
    }

    @Test
    fun jsonRoundTripAndNegativeClamping() {
        val original = StorageUsageBreakdown(
            terrariaBytes = 100L,
            tmodloaderBytes = 200L,
            modsBytes = 300L,
            savesAndBackupsBytes = 400L,
            runtimesAndPluginsBytes = 500L,
            astcCacheBytes = 600L,
            shaderCacheBytes = 700L,
            downloadCacheBytes = 800L,
            instanceCount = 3,
        )
        val json = original.toJson()
        assertEquals(3600L, json.getLong("totalBytes"))
        assertEquals(original, StorageUsageBreakdown.fromJson(json))
        assertNull(StorageUsageBreakdown.fromJson(null))

        val clamped = StorageUsageBreakdown.fromJson(
            JSONObject()
                .put("terrariaBytes", -50L)
                .put("modsBytes", 250L)
                .put("instanceCount", -2),
        )
        assertEquals(StorageUsageBreakdown(modsBytes = 250L), clamped)
    }

    @Test
    fun formatsBytesAndPercentageShares() {
        assertEquals("—", StorageUsageBreakdown.formatBytes(-1L))
        assertEquals("0 B", StorageUsageBreakdown.formatBytes(0L))
        assertEquals("512 B", StorageUsageBreakdown.formatBytes(512L))
        assertEquals("1.5 KB", StorageUsageBreakdown.formatBytes(1536L))
        assertEquals("2.5 MB", StorageUsageBreakdown.formatBytes(2_621_440L))
        assertEquals("1.50 GB", StorageUsageBreakdown.formatBytes(1_610_612_736L))

        assertEquals("0 B", StorageUsageBreakdown.formatSizeWithShare(0L, 1000L))
        assertEquals("5 B · <1%", StorageUsageBreakdown.formatSizeWithShare(5L, 1000L))
        assertEquals("10 B · 1%", StorageUsageBreakdown.formatSizeWithShare(10L, 1000L))
        assertEquals("350 B · 35%", StorageUsageBreakdown.formatSizeWithShare(350L, 1000L))
        assertEquals("1000 B · 100%", StorageUsageBreakdown.formatSizeWithShare(1000L, 1000L))
        assertEquals("100 B", StorageUsageBreakdown.formatSizeWithShare(100L, 0L))
    }
}
