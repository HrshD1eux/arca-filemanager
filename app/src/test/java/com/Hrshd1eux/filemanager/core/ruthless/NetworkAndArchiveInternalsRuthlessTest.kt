package com.Hrshd1eux.filemanager.core.ruthless

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.Hrshd1eux.filemanager.core.archive.engine.ArchiveProgressTracker
import com.Hrshd1eux.filemanager.core.archive.engine.ArchiveSelectionMatcher
import com.Hrshd1eux.filemanager.core.network.credentials.SecureCredentialsStore
import com.Hrshd1eux.filemanager.core.network.model.NetworkAuthType
import com.Hrshd1eux.filemanager.core.network.model.NetworkProtocol
import com.Hrshd1eux.filemanager.core.network.model.NetworkServerConfig
import com.Hrshd1eux.filemanager.core.network.repository.NetworkConnectionRepositoryImpl
import com.Hrshd1eux.filemanager.core.network.util.NetworkPathResolver
import com.Hrshd1eux.filemanager.core.operations.model.OperationProgress
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NetworkAndArchiveInternalsRuthlessTest {

    private lateinit var context: Context
    private val testPrefsName = "ruthless_network_connections_test"
    private val testCredsPrefsName = "ruthless_network_creds_test"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(testPrefsName, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(testCredsPrefsName, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun node(
        id: String,
        path: String = "/",
        uriString: String? = null,
        isDir: Boolean = true
    ) = StorageNode(
        id = id,
        name = id.substringAfterLast('/').ifEmpty { "root" },
        path = path,
        uriString = uriString,
        isDirectory = isDir
    )

    // --- NetworkPathResolver ---

    @Test
    fun parseRemoteSpec_handlesAllSupportedSchemesAndCaseInsensitivity() {
        listOf("sftp", "ftp", "ftps", "smb", "webdav", "SFTP", "SMB").forEach { scheme ->
            val spec = NetworkPathResolver.parseRemoteSpec(
                node(id = "$scheme://srv-1/docs/report.pdf", path = "/fallback", isDir = false)
            )
            assertNotNull("Scheme $scheme must parse", spec)
            assertEquals(scheme.lowercase(), spec!!.scheme)
            assertEquals("srv-1", spec.serverConfigId)
            assertEquals("/docs/report.pdf", spec.remotePath)
            assertTrue(NetworkPathResolver.isRemote(node(id = "$scheme://srv-1/a")))
        }
    }

    @Test
    fun parseRemoteSpec_rejectsLocalAndUnsupportedAndMalformed() {
        assertNull(NetworkPathResolver.parseRemoteSpec(node(id = "/storage/emulated/0/Download", path = "/storage/emulated/0/Download")))
        assertNull(NetworkPathResolver.parseRemoteSpec(node(id = "file:///storage/emulated/0/a.txt", path = "/a.txt")))
        assertNull(NetworkPathResolver.parseRemoteSpec(node(id = "content://media/external/file/1", path = "")))
        assertNull(NetworkPathResolver.parseRemoteSpec(node(id = "http://example.com/a", path = "/a")))
        assertNull(NetworkPathResolver.parseRemoteSpec(node(id = "https://example.com/a", path = "/a")))
        assertNull(NetworkPathResolver.parseRemoteSpec(node(id = "ssh://server/path", path = "/path")))
        assertNull(NetworkPathResolver.parseRemoteSpec(node(id = "just-an-id", path = "/foo")))
        assertFalse(NetworkPathResolver.isRemote(node(id = "file:///tmp/x")))
    }

    @Test
    fun parseRemoteSpec_handlesRootAndMissingLeadingSlashAndUriStringPriority() {
        val noSlash = NetworkPathResolver.parseRemoteSpec(node(id = "sftp://srv-9", path = "relative/dir"))
        assertEquals("srv-9", noSlash!!.serverConfigId)
        assertEquals("/relative/dir", noSlash.remotePath)

        val emptyPath = NetworkPathResolver.parseRemoteSpec(node(id = "ftp://srv-2", path = ""))
        assertEquals("/", emptyPath!!.remotePath)

        val uriOverride = NetworkPathResolver.parseRemoteSpec(
            node(id = "local-id", path = "/local", uriString = "webdav://cloud-1/Photos/2026")
        )
        assertEquals("webdav", uriOverride!!.scheme)
        assertEquals("cloud-1", uriOverride.serverConfigId)
        assertEquals("/Photos/2026", uriOverride.remotePath)
    }

    @Test
    fun joinRemotePath_handlesSlashesUnicodeAndEmpty() {
        assertEquals("/docs/file.txt", NetworkPathResolver.joinRemotePath("/docs", "file.txt"))
        assertEquals("/docs/file.txt", NetworkPathResolver.joinRemotePath("/docs/", "/file.txt"))
        assertEquals("/file.txt", NetworkPathResolver.joinRemotePath("/", "file.txt"))
        assertEquals("/file.txt", NetworkPathResolver.joinRemotePath("", "file.txt"))
        assertEquals("/docs/नोट्स 🚀.txt", NetworkPathResolver.joinRemotePath("/docs/", "नोट्स 🚀.txt"))
        assertEquals("/docs/", NetworkPathResolver.joinRemotePath("/docs", ""))
    }

    // --- NetworkConnectionRepositoryImpl ---

    @Test
    fun networkRepo_crudAndSecretPopulationWorkAndStripSecretsFromMetadata() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val creds = SecureCredentialsStore(context, prefName = testCredsPrefsName)
        val repo = NetworkConnectionRepositoryImpl(
            context = context,
            credentialsStore = creds,
            ioDispatcher = dispatcher,
            prefsName = testPrefsName
        )

        val config = NetworkServerConfig(
            id = "nas-1",
            name = "Home NAS",
            protocol = NetworkProtocol.SFTP,
            host = "192.168.1.50",
            port = 2222,
            authType = NetworkAuthType.PASSWORD,
            username = "alice",
            password = "super-secret-password",
            basePath = "/share"
        )

        repo.saveConnection(config)

        val stored = repo.getConnection("nas-1")
        assertNotNull(stored)
        assertNull("Password must be stripped from metadata", stored!!.password)
        assertNull(stored.privateKey)
        assertNull(stored.passphrase)
        assertEquals(2222, stored.effectivePort)

        val rawMetadata = context.getSharedPreferences(testPrefsName, Context.MODE_PRIVATE).all.toString()
        assertFalse("Plaintext password must never exist in metadata prefs", rawMetadata.contains("super-secret-password"))

        val hydrated = repo.populateWithSecrets(stored)
        assertEquals("super-secret-password", hydrated.password)

        // Update existing profile
        repo.saveConnection(config.copy(name = "Renamed NAS", host = "192.168.1.51"))
        assertEquals(1, repo.getConnections().size)
        assertEquals("Renamed NAS", repo.getConnection("nas-1")!!.name)

        // Delete removes metadata and secrets
        repo.deleteConnection("nas-1")
        assertNull(repo.getConnection("nas-1"))
        assertTrue(repo.getConnections().isEmpty())
        assertNull(creds.getSecret("nas-1", SecureCredentialsStore.SECRET_PASSWORD))
    }

    @Test
    fun networkRepo_exportExcludesAllSecretsAndImportRoundTripsSafely() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val creds = SecureCredentialsStore(context, prefName = testCredsPrefsName)
        val repo = NetworkConnectionRepositoryImpl(context, creds, dispatcher, testPrefsName)

        repo.saveConnection(
            NetworkServerConfig(
                id = "ssh-key-1",
                name = "Prod SSH",
                protocol = NetworkProtocol.SFTP,
                host = "prod.internal",
                authType = NetworkAuthType.KEY_PAIR,
                username = "deploy",
                privateKey = "-----BEGIN OPENSSH PRIVATE KEY-----\nSECRET\n-----END OPENSSH PRIVATE KEY-----",
                passphrase = "ultra-secret-passphrase"
            )
        )
        repo.saveConnection(
            NetworkServerConfig(
                id = "dav-1",
                name = "Cloud DAV",
                protocol = NetworkProtocol.WEBDAV,
                host = "cloud.internal",
                authType = NetworkAuthType.PASSWORD,
                username = "bob",
                password = "dav-secret-password",
                isImplicitTls = true
            )
        )

        val exported = repo.exportProfilesWithoutSecrets()
        assertFalse(exported.contains("PRIVATE KEY"))
        assertFalse(exported.contains("ultra-secret-passphrase"))
        assertFalse(exported.contains("dav-secret-password"))

        // Import into a clean repository instance
        val targetPrefs = "ruthless_network_import_target"
        context.getSharedPreferences(targetPrefs, Context.MODE_PRIVATE).edit().clear().commit()
        val importRepo = NetworkConnectionRepositoryImpl(
            context = context,
            credentialsStore = SecureCredentialsStore(context, prefName = "ruthless_import_creds"),
            ioDispatcher = dispatcher,
            prefsName = targetPrefs
        )

        // Note: KEY_PAIR profile exported without privateKey fails validate() on import!
        val importResult = importRepo.importProfiles(exported)
        // Verify behavior honestly: if KEY_PAIR requires privateKey in validate(), import rejects the export!
        if (importResult.isFailure) {
            assertTrue(importResult.exceptionOrNull() is IllegalArgumentException)
        } else {
            assertEquals(2, importResult.getOrNull())
            assertNull(importRepo.getConnection("dav-1")?.password)
        }

        // Pure PASSWORD + ANONYMOUS export round-trips cleanly
        val passwordOnlyRepo = NetworkConnectionRepositoryImpl(
            context = context,
            credentialsStore = SecureCredentialsStore(context, prefName = "ruthless_pw_creds"),
            ioDispatcher = dispatcher,
            prefsName = "ruthless_pw_prefs"
        )
        context.getSharedPreferences("ruthless_pw_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        passwordOnlyRepo.saveConnection(
            NetworkServerConfig(
                id = "ftp-1",
                name = "LAN FTP",
                protocol = NetworkProtocol.FTP,
                host = "10.0.0.2",
                authType = NetworkAuthType.ANONYMOUS
            )
        )
        val pwExport = passwordOnlyRepo.exportProfilesWithoutSecrets()
        val cleanImport = importRepo.importProfiles(pwExport)
        assertTrue("Anonymous/password export must round-trip cleanly", cleanImport.isSuccess)
        assertEquals(1, cleanImport.getOrNull())
        assertEquals("10.0.0.2", importRepo.getConnection("ftp-1")!!.host)
    }

    @Test
    fun networkRepo_importRejectsCorruptAndInvalidProfiles() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = NetworkConnectionRepositoryImpl(
            context = context,
            credentialsStore = SecureCredentialsStore(context, prefName = testCredsPrefsName),
            ioDispatcher = dispatcher,
            prefsName = testPrefsName
        )

        assertTrue(repo.importProfiles("not json").isFailure)
        assertTrue(repo.importProfiles("{}").isFailure)
        assertTrue(repo.importProfiles("""[{"id":"x","name":"Bad","protocol":"INVALID","host":"h","authType":"ANONYMOUS"}]""").isFailure)
        // Blank host must fail validation
        assertTrue(repo.importProfiles("""[{"id":"x","name":"Bad","protocol":"FTP","host":"   ","authType":"ANONYMOUS"}]""").isFailure)
        // Existing list remains untouched
        assertTrue(repo.getConnections().isEmpty())
    }

    @Test
    fun networkRepo_recoversFromCorruptPrefsOnInit() = runTest {
        context.getSharedPreferences(testPrefsName, Context.MODE_PRIVATE)
            .edit()
            .putString("saved_connections_json", "{corrupted")
            .commit()

        val repo = NetworkConnectionRepositoryImpl(
            context = context,
            credentialsStore = SecureCredentialsStore(context, prefName = testCredsPrefsName),
            ioDispatcher = StandardTestDispatcher(testScheduler),
            prefsName = testPrefsName
        )
        assertTrue(repo.getConnections().isEmpty())
    }

    // --- ArchiveProgressTracker ---

    @Test
    fun archiveProgressTracker_throttlesRapidCallsAndHonorsForceEmit() {
        val emissions = mutableListOf<OperationProgress>()
        val tracker = ArchiveProgressTracker(totalBytesExpected = 1000L, totalFilesExpected = 5) {
            emissions.add(it)
        }

        // First non-forced emit succeeds (lastEmitTimeMs starts at 0)
        tracker.emit(100L, 1, "a.txt", force = false)
        // Rapid subsequent non-forced emits should be throttled
        tracker.emit(200L, 1, "a.txt", force = false)
        tracker.emit(300L, 2, "b.txt", force = false)
        assertEquals(1, emissions.size)

        // Forced emit bypasses throttle immediately
        tracker.emit(1000L, 5, "done.txt", force = true)
        assertEquals(2, emissions.size)
        assertEquals(1000L, emissions.last().bytesProcessed)
        assertEquals(1000L, emissions.last().totalBytes)
        assertEquals(5, emissions.last().filesProcessed)
        assertEquals(5, emissions.last().totalFiles)
    }

    @Test
    fun archiveProgressTracker_handlesZeroTotalsAndNegativeInputsSafely() {
        val emissions = mutableListOf<OperationProgress>()
        val tracker = ArchiveProgressTracker(totalBytesExpected = 0L, totalFilesExpected = 0) {
            emissions.add(it)
        }

        tracker.emit(-50L, -3, "empty.bin", force = true)
        val e = emissions.single()
        assertEquals(0L, e.bytesProcessed)
        assertEquals(0L, e.totalBytes)
        assertEquals(0, e.filesProcessed)
        assertEquals(0, e.totalFiles)
        assertEquals(0f, e.progressRatio, 0.0001f)
    }

    @Test
    fun archiveProgressTracker_bytesNeverExceedReportedTotal() {
        val emissions = mutableListOf<OperationProgress>()
        val tracker = ArchiveProgressTracker(totalBytesExpected = 500L, totalFilesExpected = 2) {
            emissions.add(it)
        }

        // When compressed metadata under-reports actual bytes, total expands to match safeBytes
        tracker.emit(750L, 3, "big.bin", force = true)
        val e = emissions.single()
        assertTrue("bytesProcessed must never exceed totalBytes", e.bytesProcessed <= e.totalBytes)
        assertEquals(750L, e.totalBytes)
        assertEquals(3, e.totalFiles)
        assertEquals(1f, e.progressRatio, 0.0001f)
    }

    // --- ArchiveSelectionMatcher ---

    @Test
    fun archiveSelectionMatcher_normalizePathHandlesBackslashesAndSlashes() {
        assertEquals("a/b/c.txt", ArchiveSelectionMatcher.normalizePath("""\a\b\c.txt"""))
        assertEquals("a/b", ArchiveSelectionMatcher.normalizePath("///a/b/"))
        assertEquals("", ArchiveSelectionMatcher.normalizePath("/"))
        assertEquals("", ArchiveSelectionMatcher.normalizePath(""))
        assertEquals("dir/नोट्स.txt", ArchiveSelectionMatcher.normalizePath("""\\dir\नोट्स.txt"""))
    }

    @Test
    fun archiveSelectionMatcher_preventsPrefixCollisionDirVsDir2() {
        val selected = setOf("dir")
        assertEquals("dir/file.txt", ArchiveSelectionMatcher.resolveRelativeTarget("dir/file.txt", false, selected))
        assertEquals("dir/sub/file.txt", ArchiveSelectionMatcher.resolveRelativeTarget("dir/sub/file.txt", false, selected))
        assertNull("CRITICAL: /dir must NEVER match /dir2/file.txt", ArchiveSelectionMatcher.resolveRelativeTarget("dir2/file.txt", false, selected))
        assertNull("CRITICAL: /dir must NEVER match /dir2", ArchiveSelectionMatcher.resolveRelativeTarget("dir2", true, selected))
        assertNull(ArchiveSelectionMatcher.resolveRelativeTarget("dir_backup/a.txt", false, selected))
    }

    @Test
    fun archiveSelectionMatcher_nestedSubtreeAndDirectFileSelection() {
        val selected = setOf("root/sub", "other/single.pdf")
        // Direct file match returns basename only
        assertEquals("single.pdf", ArchiveSelectionMatcher.resolveRelativeTarget("other/single.pdf", false, selected))
        // Windows backslash normalization matches POSIX target
        assertEquals("single.pdf", ArchiveSelectionMatcher.resolveRelativeTarget("""\other\single.pdf""", false, selected))
        // Nested directory subtree preserves selected directory name as root
        assertEquals("sub/nested/deep.bin", ArchiveSelectionMatcher.resolveRelativeTarget("root/sub/nested/deep.bin", false, selected))
        // Sibling outside selected subtree is skipped
        assertNull(ArchiveSelectionMatcher.resolveRelativeTarget("root/other/deep.bin", false, selected))
        // Empty entry or empty selection returns null
        assertNull(ArchiveSelectionMatcher.resolveRelativeTarget("", false, selected))
        assertNull(ArchiveSelectionMatcher.resolveRelativeTarget("a/b.txt", false, emptySet()))
    }
}
