package com.Hrshd1eux.filemanager.testing

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Shared adversarial test corpus designed to expose filesystem, encoding, path-traversal,
 * boundary, symlink, crypto-chunk, and malformed-binary bugs across every engine.
 */
object TestPayloads {
    const val CHUNK_64K = 64 * 1024

    val ADVERSARIAL_FILENAMES: List<String> = listOf(
        "plain.txt",
        ".hidden",
        "multi.dot.archive.tar.gz",
        "file with spaces.txt",
        "UPPERCASE.TXT",
        "Special [1] & (2) #3 %20 'q'.txt",
        "unicode_日本語_हिन्दी_தமிழ்_বাংলা_العربية_🚀.txt",
        "a".repeat(180) + ".txt"
    )

    val MALICIOUS_ENTRY_NAMES: List<String> = listOf(
        "../escape.txt",
        "../../etc/passwd",
        "..\\..\\windows\\system32\\cmd.exe",
        "sub/../../escape.txt",
        "/absolute/path.txt",
        "payload.jpg\u0000.sh",
        "bad\u0007control.txt",
        "CON.txt",
        "AUX",
        "NUL.log",
        "PRN",
        "COM1.txt",
        "LPT1.txt"
    )

    val BOUNDARY_SIZES: List<Int> = listOf(
        0,
        1,
        15,
        16,
        CHUNK_64K - 1,
        CHUNK_64K,
        CHUNK_64K + 1,
        CHUNK_64K * 2 + 137
    )

    fun deterministicBytes(size: Int, seed: Byte = 0x5A): ByteArray {
        val out = ByteArray(size)
        for (i in 0 until size) {
            out[i] = ((i * 31 + seed.toInt()) xor (i ushr 3)).toByte()
        }
        return out
    }

    fun populateTortureTree(root: File): TortureTree {
        root.mkdirs()
        val emptyFile = File(root, "zero_bytes.bin").apply { writeBytes(ByteArray(0)) }
        val hiddenFile = File(root, ".secret_dotfile").apply { writeText("hidden content") }
        val unicodeFile = File(root, "रिपोर्ट_🚀_اختبار [1] #2 %20.txt").apply {
            writeText("Unicode payload こんにちは мир", Charsets.UTF_8)
        }
        val spacesFile = File(root, "my important report (final).pdf").apply {
            writeBytes(byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x2D, 0x31, 0x2E, 0x34))
        }
        val fakeImage = File(root, "not_actually_a_png.png").apply {
            writeText("THIS IS CORRUPT GARBAGE NOT A PNG")
        }
        val chunkBoundaryFile = File(root, "chunk_64k_plus_1.bin").apply {
            writeBytes(deterministicBytes(CHUNK_64K + 1))
        }
        val duplicateA = File(root, "dup_a.bin").apply { writeBytes(deterministicBytes(4096, 0x11)) }
        val duplicateB = File(root, "dup_b.bin").apply { writeBytes(deterministicBytes(4096, 0x11)) }
        val sameSizeDiffContent = File(root, "same_size_diff.bin").apply {
            writeBytes(deterministicBytes(4096, 0x22))
        }

        // Deep nesting (25 levels)
        var cursor = File(root, "deep")
        for (i in 1..25) {
            cursor = File(cursor, "lvl_$i")
        }
        cursor.mkdirs()
        val deepLeaf = File(cursor, "leaf.txt").apply { writeText("deep leaf") }

        val emptyDir = File(root, "empty_dir").apply { mkdirs() }

        return TortureTree(
            root = root,
            emptyFile = emptyFile,
            hiddenFile = hiddenFile,
            unicodeFile = unicodeFile,
            spacesFile = spacesFile,
            fakeImage = fakeImage,
            chunkBoundaryFile = chunkBoundaryFile,
            duplicateA = duplicateA,
            duplicateB = duplicateB,
            sameSizeDiffContent = sameSizeDiffContent,
            deepLeaf = deepLeaf,
            emptyDir = emptyDir
        )
    }

    /**
     * Best-effort symlink creation (Windows may deny symlinks without Developer Mode / elevation).
     * Returns null cleanly only when the OS kernel explicitly denies symlink privilege.
     */
    fun tryCreateSymlink(link: File, target: File): Boolean {
        return runCatching {
            Files.createSymbolicLink(link.toPath(), target.toPath())
            true
        }.getOrDefault(false)
    }

    /**
     * Builds a real ZipSlip archive containing a malicious traversal entry.
     */
    fun createZipSlipArchive(targetZip: File, entryName: String = "../evil_escape.txt"): File {
        ZipOutputStream(targetZip.outputStream()).use { zos ->
            val entry = ZipEntry(entryName)
            zos.putNextEntry(entry)
            zos.write("ESCAPED".toByteArray())
            zos.closeEntry()
        }
        return targetZip
    }

    /**
     * Builds a valid minimal ZIP archive with mixed normal/nested/Unicode files.
     */
    fun createStandardZipArchive(targetZip: File): File {
        ZipOutputStream(targetZip.outputStream()).use { zos ->
            listOf(
                "readme.txt" to "Hello ARCA".toByteArray(),
                "nested/dir/data.bin" to deterministicBytes(CHUNK_64K + 5),
                "unicode/नोट्स.txt" to "नमस्ते".toByteArray(Charsets.UTF_8)
            ).forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return targetZip
    }

    data class TortureTree(
        val root: File,
        val emptyFile: File,
        val hiddenFile: File,
        val unicodeFile: File,
        val spacesFile: File,
        val fakeImage: File,
        val chunkBoundaryFile: File,
        val duplicateA: File,
        val duplicateB: File,
        val sameSizeDiffContent: File,
        val deepLeaf: File,
        val emptyDir: File
    )
}
