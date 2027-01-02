package com.example.looma.core.security

import com.sun.jna.Memory
import com.sun.jna.platform.win32.Crypt32
import com.sun.jna.platform.win32.WinCrypt
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy
import java.net.URI
import java.nio.channels.SeekableByteChannel
import java.nio.file.AccessMode
import java.nio.file.CopyOption
import java.nio.file.DirectoryStream
import java.nio.file.FileStore
import java.nio.file.FileSystem
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.OpenOption
import java.nio.file.Path
import java.nio.file.PathMatcher
import java.nio.file.WatchService
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileAttribute
import java.nio.file.attribute.FileAttributeView
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.attribute.UserPrincipalLookupService
import java.nio.file.spi.FileSystemProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CredentialCipherDesktopTest {
    @Test
    fun encryptAndDecryptRoundTripAcrossPayloads() {
        val payloads = listOf(
            "",
            "sk-live-1234567890",
            """{"openai":"sk-1","anthropic":"sk-ant-2"}""",
            """{"accessKey":"AKIAEXAMPLE","secretKey":"wJalrXUtnFEMI/K7MDENG/bPxRfiCY"}""",
            "中文密钥-🔐-utf8",
        )
        for (payload in payloads) {
            val encoded = CredentialCipher.encrypt(payload, "looma_test_alias")
            assertEquals(payload, CredentialCipher.decrypt(encoded, "looma_test_alias"))
        }
    }

    @Test
    fun mismatchedAliasOrCorruptCiphertextReturnsNull() {
        val secret = "super-secret-token"
        val encoded1 = CredentialCipher.encrypt(secret, "alias_a")
        val encoded2 = CredentialCipher.encrypt(secret, "alias_a")
        assertNotEquals(encoded1, encoded2)

        assertNull(CredentialCipher.decrypt(encoded1, "alias_b"))
        assertNull(CredentialCipher.decrypt("", "alias_a"))
        assertNull(CredentialCipher.decrypt("not-valid-base64!!!", "alias_a"))
        assertNull(CredentialCipher.decrypt(encoded1.dropLast(4) + "AAAA", "alias_a"))
    }

    @Test
    fun windowsDpapiPassesCryptProtectUiForbiddenFlag() {
        var protectFlags: Int? = null
        var unprotectFlags: Int? = null
        val heldBuffers = mutableListOf<Memory>()

        val fakeCrypt32 = Proxy.newProxyInstance(
            Crypt32::class.java.classLoader,
            arrayOf(Crypt32::class.java),
        ) { _, method, args ->
            when (method.name) {
                "CryptProtectData" -> {
                    val dataIn = args[0] as WinCrypt.DATA_BLOB
                    protectFlags = args[5] as Int
                    val dataOut = args[6] as WinCrypt.DATA_BLOB
                    val input = dataIn.getData()
                    val mem = Memory(input.size.toLong()).apply { write(0, input, 0, input.size) }
                    heldBuffers += mem
                    dataOut.cbData = input.size
                    dataOut.pbData = mem
                    true
                }
                "CryptUnprotectData" -> {
                    val dataIn = args[0] as WinCrypt.DATA_BLOB
                    unprotectFlags = args[5] as Int
                    val dataOut = args[6] as WinCrypt.DATA_BLOB
                    val input = dataIn.getData()
                    val mem = Memory(input.size.toLong()).apply { write(0, input, 0, input.size) }
                    heldBuffers += mem
                    dataOut.cbData = input.size
                    dataOut.pbData = mem
                    true
                }
                else -> throw UnsupportedOperationException(method.name)
            }
        } as Crypt32

        val encrypted = CredentialCipher.encryptWindowsDpapi(
            plaintext = "dpapi-secret",
            keyAlias = "alias_dpapi",
            crypt32 = fakeCrypt32,
            freeLocal = {},
        )
        val decrypted = CredentialCipher.decryptWindowsDpapi(
            ciphertext = encrypted,
            keyAlias = "alias_dpapi",
            crypt32 = fakeCrypt32,
            freeLocal = {},
        )

        assertEquals(0x1, CredentialCipher.CRYPTPROTECT_UI_FORBIDDEN)
        assertEquals(CredentialCipher.CRYPTPROTECT_UI_FORBIDDEN, protectFlags)
        assertEquals(CredentialCipher.CRYPTPROTECT_UI_FORBIDDEN, unprotectFlags)
        assertEquals("dpapi-secret", decrypted)
    }

    @Test
    fun fallbackMasterKeyCreatesOwnerOnlyDirectoryAndKeyFile() {
        val root = Files.createTempDirectory("looma-master-key-create").toFile()
        try {
            val appDataDir = File(root, "Looma")
            val key = CredentialCipher.loadOrCreateFallbackMasterKey(appDataDir)
            assertEquals(32, key.size)

            val keyFile = File(appDataDir, ".credential_master_key")
            assertTrue(keyFile.isFile)
            assertArrayEquals(key, keyFile.readBytes())
            assertTrue(appDataDir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })

            if (PosixOwnerOnlyFiles.isPosixFileSystem(appDataDir.toPath())) {
                assertEquals(
                    PosixFilePermissions.fromString("rwx------"),
                    Files.getPosixFilePermissions(appDataDir.toPath()),
                )
                assertEquals(
                    PosixFilePermissions.fromString("rw-------"),
                    Files.getPosixFilePermissions(keyFile.toPath()),
                )
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fallbackMasterKeyTightensPreExistingBroadPermissionsOnLoad() {
        val root = Files.createTempDirectory("looma-master-key-tighten").toFile()
        try {
            val appDataDir = File(root, "Looma").apply { mkdirs() }
            val keyFile = File(appDataDir, ".credential_master_key")
            val preExistingKey = ByteArray(32) { (it + 1).toByte() }
            keyFile.writeBytes(preExistingKey)

            if (PosixOwnerOnlyFiles.isPosixFileSystem(appDataDir.toPath())) {
                Files.setPosixFilePermissions(
                    appDataDir.toPath(),
                    PosixFilePermissions.fromString("rwxr-xr-x"),
                )
                Files.setPosixFilePermissions(
                    keyFile.toPath(),
                    PosixFilePermissions.fromString("rw-r--r--"),
                )
            }

            val loaded = CredentialCipher.loadOrCreateFallbackMasterKey(appDataDir)
            assertArrayEquals(preExistingKey, loaded)

            if (PosixOwnerOnlyFiles.isPosixFileSystem(appDataDir.toPath())) {
                assertEquals(
                    PosixFilePermissions.fromString("rwx------"),
                    Files.getPosixFilePermissions(appDataDir.toPath()),
                )
                assertEquals(
                    PosixFilePermissions.fromString("rw-------"),
                    Files.getPosixFilePermissions(keyFile.toPath()),
                )
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun writeAtomicallyOwnerOnlyCleansUpTempFileOnMoveFailure() {
        val root = Files.createTempDirectory("looma-atomic-cleanup").toFile()
        try {
            val blockingDir = File(root, ".credential_master_key").apply { mkdirs() }
            File(blockingDir, "child").writeText("occupied")

            try {
                PosixOwnerOnlyFiles.writeAtomicallyOwnerOnly(blockingDir, byteArrayOf(1, 2, 3))
                fail("Expected IOException when target is a non-empty directory")
            } catch (_: IOException) {
            }

            assertTrue(root.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun posixOwnerOnlyFilesSupportsNonPosixFileSystem() {
        val root = Files.createTempDirectory("looma-non-posix").toFile()
        try {
            val nonPosixFs = DelegatingFileSystem(
                delegate = FileSystems.getDefault(),
                supportPosix = false,
                failPosixSet = false,
            )
            val targetDir = nonPosixFs.wrap(File(root, "Looma").toPath())
            val targetFile = nonPosixFs.wrap(File(File(root, "Looma"), ".credential_master_key").toPath())

            assertFalse(PosixOwnerOnlyFiles.isPosixFileSystem(targetDir))
            PosixOwnerOnlyFiles.ensureOwnerOnlyDirectory(targetDir)
            val payload = ByteArray(32) { (it * 3).toByte() }
            PosixOwnerOnlyFiles.writeAtomicallyOwnerOnly(targetFile, payload)
            PosixOwnerOnlyFiles.ensureOwnerOnlyFilePermissions(targetFile)

            assertArrayEquals(payload, Files.readAllBytes(File(File(root, "Looma"), ".credential_master_key").toPath()))
            assertTrue(File(root, "Looma").listFiles().orEmpty().none { it.name.endsWith(".tmp") })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun posixOwnerOnlyFilesFailsClosedWhenPosixPermissionUpdateFails() {
        val root = Files.createTempDirectory("looma-posix-fail-closed").toFile()
        try {
            if (!PosixOwnerOnlyFiles.isPosixFileSystem(root.toPath())) return
            val keyFile = File(root, ".credential_master_key")
            keyFile.writeBytes(ByteArray(32) { 7 })
            Files.setPosixFilePermissions(
                keyFile.toPath(),
                PosixFilePermissions.fromString("rw-r--r--"),
            )

            val failingPosixFs = DelegatingFileSystem(
                delegate = FileSystems.getDefault(),
                supportPosix = true,
                failPosixSet = true,
            )
            val wrappedKeyPath = failingPosixFs.wrap(keyFile.toPath())

            assertTrue(PosixOwnerOnlyFiles.isPosixFileSystem(wrappedKeyPath))
            try {
                PosixOwnerOnlyFiles.ensureOwnerOnlyFilePermissions(wrappedKeyPath)
                fail("Expected IOException when POSIX permission update fails")
            } catch (_: IOException) {
            }
        } finally {
            root.deleteRecursively()
        }
    }

    private class DelegatingFileSystem(
        private val delegate: FileSystem,
        private val supportPosix: Boolean,
        private val failPosixSet: Boolean,
    ) : FileSystem() {
        private val delegatingProvider = DelegatingFileSystemProvider(
            delegate = delegate.provider(),
            owner = this,
            supportPosix = supportPosix,
            failPosixSet = failPosixSet,
        )

        fun wrap(path: Path): Path {
            if (path.fileSystem === this) return path
            return Proxy.newProxyInstance(
                WrappedPath::class.java.classLoader,
                arrayOf(Path::class.java, WrappedPath::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "unwrap" -> path
                    "getFileSystem" -> this
                    "equals" -> {
                        val other = args?.firstOrNull()
                        val otherPath = if (other is WrappedPath) other.unwrap() else other
                        path == otherPath
                    }
                    "hashCode" -> path.hashCode()
                    "toString" -> path.toString()
                    else -> {
                        val unwrappedArgs = args?.map { arg ->
                            if (arg is WrappedPath) arg.unwrap() else arg
                        }?.toTypedArray()
                        val result = try {
                            if (unwrappedArgs == null) {
                                method.invoke(path)
                            } else {
                                method.invoke(path, *unwrappedArgs)
                            }
                        } catch (error: java.lang.reflect.InvocationTargetException) {
                            throw error.targetException
                        }
                        if (result is Path) wrap(result) else result
                    }
                }
            } as Path
        }

        fun unwrap(path: Path): Path = if (path is WrappedPath) path.unwrap() else path

        override fun provider(): FileSystemProvider = delegatingProvider
        override fun close() = Unit
        override fun isOpen(): Boolean = delegate.isOpen
        override fun isReadOnly(): Boolean = delegate.isReadOnly
        override fun getSeparator(): String = delegate.separator
        override fun getRootDirectories(): MutableIterable<Path> =
            delegate.rootDirectories.map(::wrap).toMutableList()
        override fun getFileStores(): MutableIterable<FileStore> = delegate.fileStores
        override fun supportedFileAttributeViews(): MutableSet<String> =
            delegate.supportedFileAttributeViews()
                .filter { supportPosix || it != "posix" }
                .toMutableSet()
        override fun getPath(first: String, vararg more: String): Path = wrap(delegate.getPath(first, *more))
        override fun getPathMatcher(syntaxAndPattern: String): PathMatcher = delegate.getPathMatcher(syntaxAndPattern)
        override fun getUserPrincipalLookupService(): UserPrincipalLookupService = delegate.userPrincipalLookupService
        override fun newWatchService(): WatchService = delegate.newWatchService()
    }

    private interface WrappedPath {
        fun unwrap(): Path
    }

    private class DelegatingFileSystemProvider(
        private val delegate: FileSystemProvider,
        private val owner: DelegatingFileSystem,
        private val supportPosix: Boolean,
        private val failPosixSet: Boolean,
    ) : FileSystemProvider() {
        override fun getScheme(): String = delegate.scheme
        override fun newFileSystem(uri: URI, env: MutableMap<String, *>): FileSystem = owner
        override fun getFileSystem(uri: URI): FileSystem = owner
        override fun getPath(uri: URI): Path = owner.wrap(delegate.getPath(uri))
        override fun newByteChannel(
            path: Path,
            options: MutableSet<out OpenOption>,
            vararg attrs: FileAttribute<*>,
        ): SeekableByteChannel = delegate.newByteChannel(owner.unwrap(path), options, *attrs)
        override fun newDirectoryStream(
            dir: Path,
            filter: DirectoryStream.Filter<in Path>,
        ): DirectoryStream<Path> = delegate.newDirectoryStream(owner.unwrap(dir), filter)
        override fun createDirectory(dir: Path, vararg attrs: FileAttribute<*>) =
            delegate.createDirectory(owner.unwrap(dir), *attrs)
        override fun delete(path: Path) = delegate.delete(owner.unwrap(path))
        override fun copy(source: Path, target: Path, vararg options: CopyOption) =
            delegate.copy(owner.unwrap(source), owner.unwrap(target), *options)
        override fun move(source: Path, target: Path, vararg options: CopyOption) =
            delegate.move(owner.unwrap(source), owner.unwrap(target), *options)
        override fun isSameFile(path: Path, path2: Path): Boolean =
            delegate.isSameFile(owner.unwrap(path), owner.unwrap(path2))
        override fun isHidden(path: Path): Boolean = delegate.isHidden(owner.unwrap(path))
        override fun getFileStore(path: Path): FileStore = delegate.getFileStore(owner.unwrap(path))
        override fun checkAccess(path: Path, vararg modes: AccessMode) =
            delegate.checkAccess(owner.unwrap(path), *modes)

        @Suppress("UNCHECKED_CAST")
        override fun <V : FileAttributeView?> getFileAttributeView(
            path: Path,
            type: Class<V>,
            vararg options: LinkOption,
        ): V? {
            if (!supportPosix && type == PosixFileAttributeView::class.java) {
                return null
            }
            val view = delegate.getFileAttributeView(owner.unwrap(path), type, *options) ?: return null
            if (failPosixSet && type == PosixFileAttributeView::class.java) {
                val posixView = view as PosixFileAttributeView
                return Proxy.newProxyInstance(
                    PosixFileAttributeView::class.java.classLoader,
                    arrayOf(PosixFileAttributeView::class.java),
                ) { _, method, args ->
                    if (method.name == "setPermissions") {
                        throw IOException("Simulated POSIX chmod failure")
                    }
                    if (args == null) method.invoke(posixView) else method.invoke(posixView, *args)
                } as V
            }
            return view
        }

        override fun <A : BasicFileAttributes?> readAttributes(
            path: Path,
            type: Class<A>,
            vararg options: LinkOption,
        ): A = delegate.readAttributes(owner.unwrap(path), type, *options)

        override fun readAttributes(
            path: Path,
            attributes: String,
            vararg options: LinkOption,
        ): MutableMap<String, Any> = delegate.readAttributes(owner.unwrap(path), attributes, *options)

        override fun setAttribute(
            path: Path,
            attribute: String,
            value: Any,
            vararg options: LinkOption,
        ) {
            if (failPosixSet && attribute == "posix:permissions") {
                throw IOException("Simulated POSIX chmod failure")
            }
            delegate.setAttribute(owner.unwrap(path), attribute, value, *options)
        }
    }
}
