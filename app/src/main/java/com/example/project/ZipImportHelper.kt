package com.example.project

import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

object ZipImportHelper {
    private const val MAX_ENTRIES = 1200
    private const val MAX_UNCOMPRESSED_BYTES = 50L * 1024L * 1024L // 50 MB limit

    data class ExtractResult(
        val extractedFileCount: Int,
        val totalBytes: Long
    )

    fun extractZipSafely(inputStream: InputStream, destinationDir: File): ExtractResult {
        if (!destinationDir.exists()) {
            destinationDir.mkdirs()
        }

        val stagingDir = File(destinationDir.parentFile, "${destinationDir.name}_staging_${System.currentTimeMillis()}")
        stagingDir.mkdirs()

        var entryCount = 0
        var totalBytes = 0L

        try {
            val canonicalStaging = stagingDir.canonicalFile
            ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entryCount++
                    if (entryCount > MAX_ENTRIES) {
                        throw IllegalArgumentException("ZIP archive exceeds maximum allowed file count ($MAX_ENTRIES).")
                    }

                    val normalizedName = entry.name.replace('\\', '/').trimStart('/')
                    if (normalizedName.isEmpty() || normalizedName.startsWith("__MACOSX/")) {
                        zis.closeEntry()
                        continue
                    }

                    val outFile = File(canonicalStaging, normalizedName).canonicalFile
                    if (!outFile.path.startsWith(canonicalStaging.path + File.separator)) {
                        throw SecurityException("Blocked unsafe ZIP path traversal entry: ${entry.name}")
                    }

                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val read = zis.read(buffer)
                                if (read <= 0) break
                                totalBytes += read
                                if (totalBytes > MAX_UNCOMPRESSED_BYTES) {
                                    throw IllegalArgumentException("ZIP archive exceeds maximum uncompressed size (50 MB).")
                                }
                                fos.write(buffer, 0, read)
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }

            if (entryCount == 0) {
                throw IllegalArgumentException("The selected ZIP archive is empty or not a valid ZIP file.")
            }

            // If ZIP wrapped everything inside a single top-level directory (and index.html is inside it), unwrap cleanly
            val topChildren = stagingDir.listFiles()?.filter { it.name != "__MACOSX" } ?: emptyList()
            val sourceRoot = if (
                topChildren.size == 1 &&
                topChildren.first().isDirectory &&
                !File(stagingDir, "index.html").exists() &&
                !File(stagingDir, "server.js").exists()
            ) {
                topChildren.first()
            } else {
                stagingDir
            }

            copyRecursively(sourceRoot, destinationDir)
            val fileCount = destinationDir.walkTopDown().count { it.isFile }
            return ExtractResult(extractedFileCount = fileCount, totalBytes = totalBytes)
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    private fun copyRecursively(src: File, dst: File) {
        if (!dst.exists()) dst.mkdirs()
        src.listFiles()?.forEach { child ->
            val target = File(dst, child.name)
            if (child.isDirectory) {
                copyRecursively(child, target)
            } else {
                target.parentFile?.mkdirs()
                child.copyTo(target, overwrite = true)
            }
        }
    }
}
