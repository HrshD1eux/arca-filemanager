package com.Hrshd1eux.filemanager.core.navigation

import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.reflect.KClass

/**
 * Reflection-driven Navigation Audit Suite.
 * Unlike the old hardcoded 21-route list (which silently missed FtpServer, ArcaDrop,
 * Favorites, Recent, and Network), this test reflects over Screen::class.sealedSubclasses
 * so every current AND future route is automatically verified.
 */
class ReleaseNavigationAuditTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun sampleInstanceFor(kClass: KClass<out Screen>): Screen = when (kClass) {
        Screen.Home::class -> Screen.Home
        Screen.Settings::class -> Screen.Settings
        Screen.About::class -> Screen.About
        Screen.PrivacyStatement::class -> Screen.PrivacyStatement
        Screen.Browser::class -> Screen.Browser(
            initialPath = "/storage/emulated/0/Test [Special] & #1 %20/नमस्ते",
            title = "Downloads"
        )
        Screen.Category::class -> Screen.Category(categoryName = "IMAGES", rootPath = "/storage/emulated/0")
        Screen.Search::class -> Screen.Search(rootPath = "/sdcard", categoryName = "DOCUMENTS")
        Screen.LargeFiles::class -> Screen.LargeFiles(rootPath = "/storage/emulated/0")
        Screen.DuplicateFinder::class -> Screen.DuplicateFinder(rootPath = null)
        Screen.StorageAnalyzer::class -> Screen.StorageAnalyzer
        Screen.InstalledApps::class -> Screen.InstalledApps
        Screen.ArchiveViewer::class -> Screen.ArchiveViewer(archivePath = "/sdcard/test [1].tar.gz", title = "test [1].tar.gz")
        Screen.Preview::class -> Screen.Preview(initialPath = "/sdcard/notes #1.md", categoryName = "DOCS", directoryPath = "/sdcard")
        Screen.ImageViewer::class -> Screen.ImageViewer(initialPath = "/sdcard/photo %20.jpg", categoryName = null, directoryPath = "/sdcard")
        Screen.VideoViewer::class -> Screen.VideoViewer(initialPath = "/sdcard/clip.mp4", categoryName = "VIDEOS", directoryPath = "/sdcard")
        Screen.Vault::class -> Screen.Vault
        Screen.SecurityCenter::class -> Screen.SecurityCenter
        Screen.NetworkDiagnostics::class -> Screen.NetworkDiagnostics
        Screen.Backup::class -> Screen.Backup
        Screen.Trash::class -> Screen.Trash
        Screen.FtpServer::class -> Screen.FtpServer
        Screen.ArcaDrop::class -> Screen.ArcaDrop(receiveDir = "/sdcard/Download/ARCA", autoStart = true)
        Screen.Favorites::class -> Screen.Favorites
        Screen.Recent::class -> Screen.Recent
        Screen.Network::class -> Screen.Network
        Screen.NetworkBrowser::class -> Screen.NetworkBrowser(connectionId = "conn_sftp_123", initialPath = "/home/user", title = "My SFTP")
        else -> throw AssertionError("UNREGISTERED Screen route detected: ${kClass.qualifiedName}. Add it to ReleaseNavigationAuditTest and ArcaNavHost!")
    }

    @Test
    fun screenHierarchy_discoversAllSealedRoutesAndEnsuresUniqueNames() {
        val subclasses = Screen::class.sealedSubclasses
        assertTrue("Expected at least 26 Screen routes, found ${subclasses.size}", subclasses.size >= 26)
        val names = subclasses.mapNotNull { it.simpleName }
        assertEquals("Every Screen route must have a unique simpleName", subclasses.size, names.toSet().size)
        // Ensure every route has a registered sample
        subclasses.forEach { sampleInstanceFor(it) }
    }

    @OptIn(InternalSerializationApi::class)
    @Test
    fun allDiscoveredRoutes_roundTripSerializeWithSpecialCharactersAndDefaults() {
        for (kClass in Screen::class.sealedSubclasses) {
            val instance = sampleInstanceFor(kClass)
            @Suppress("UNCHECKED_CAST")
            val serializer = kClass.serializer() as KSerializer<Screen>
            val encoded = json.encodeToString(serializer, instance)
            assertTrue("Encoded JSON must not be blank for ${kClass.simpleName}", encoded.isNotBlank())
            val decoded = json.decodeFromString(serializer, encoded)
            assertEquals("Round-trip serialization failed for ${kClass.simpleName}", instance, decoded)
        }
    }

    @Test
    fun allDiscoveredRoutes_areActuallyRegisteredInArcaNavHost() {
        val navHostFile = listOf(
            File("app/src/main/java/com/Hrshd1eux/filemanager/core/navigation/ArcaNavHost.kt"),
            File("src/main/java/com/Hrshd1eux/filemanager/core/navigation/ArcaNavHost.kt")
        ).firstOrNull { it.exists() } ?: error("ArcaNavHost.kt not found")

        val navHostCode = navHostFile.readText()
        val missingRegistrations = Screen::class.sealedSubclasses
            .mapNotNull { it.simpleName }
            .filter { routeName -> !navHostCode.contains("composable<Screen.$routeName>") }

        assertTrue(
            "Screen routes declared in Screen.kt but NOT registered in ArcaNavHost: $missingRegistrations",
            missingRegistrations.isEmpty()
        )
    }

    @Test
    fun defaultArguments_resolveSafelyWithoutNullOrBlankTitleBugs() {
        val browserDefault = Screen.Browser()
        assertNull(browserDefault.initialPath)
        assertEquals("Internal Storage", browserDefault.title)

        val searchDefault = Screen.Search()
        assertNull(searchDefault.rootPath)
        assertNull(searchDefault.categoryName)

        val dropDefault = Screen.ArcaDrop()
        assertNull(dropDefault.receiveDir)
        assertFalse(dropDefault.autoStart)

        val netBrowserDefault = Screen.NetworkBrowser(connectionId = "id_1")
        assertEquals("id_1", netBrowserDefault.connectionId)
        assertNull(netBrowserDefault.initialPath)
        assertEquals("Remote Server", netBrowserDefault.title)
        assertNotNull(Screen.ArchiveViewer(archivePath = "/a.zip").title)
    }
}
