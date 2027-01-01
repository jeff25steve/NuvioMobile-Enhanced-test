package com.nuvio.build

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitOption
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes

/**
 * Reset only the configured generated build/cargo/jniLibs subtree.
 *
 * Reject static symlinks in the generated path and remove nested symlink entries
 * without following their targets. The configured Gradle build directory is trusted;
 * this is not protection against a hostile concurrent filesystem replacement.
 */
fun resetRustAndroidJniOutput(outputDir: File) {
    val output = outputDir.toPath().toAbsolutePath().normalize()
    val cargo = output.parent ?: error("Missing Rust JNI output parent.")
    val build = cargo.parent ?: error("Missing Rust JNI build directory.")
    check(output.fileName?.toString() == "jniLibs" && cargo.fileName?.toString() == "cargo") {
        "Unexpected Rust JNI output directory."
    }
    for (path in listOf(build, cargo, output)) {
        check(!Files.isSymbolicLink(path)) { "Unexpected symlink in generated Rust JNI output path." }
        check(!Files.exists(path, LinkOption.NOFOLLOW_LINKS) || Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            "Unexpected non-directory in generated Rust JNI output path."
        }
    }
    if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) {
        // The native output has only ABI directories and their libraries. Bound
        // stale cleanup and never follow a directory symlink.
        var entries = 0
        fun admitEntry() = check(++entries <= 1024) { "Rust JNI stale output exceeds cleanup bound." }
        Files.walkFileTree(output, emptySet<FileVisitOption>(), 8, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                admitEntry()
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                admitEntry()
                check(!attrs.isDirectory) { "Rust JNI stale output exceeds cleanup depth." }
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }
    Files.createDirectories(output)
    check(Files.isDirectory(output, LinkOption.NOFOLLOW_LINKS)) { "Could not create Rust JNI output directory." }
}

/**
 * Validate only the generated Android Rust JNI payload, before Gradle can cache it.
 *
 * The current Cargo workspace produces one cdylib per requested ABI. This checks
 * its exact output layout and ELF architecture, not cryptographic or runtime validity.
 */
fun validateRustAndroidJniOutputs(outputDir: File, expectedAbis: List<String>) {
    val elfFormats = mapOf(
        "arm64-v8a" to Triple(2, 183, 64L),
        "armeabi-v7a" to Triple(1, 40, 52L),
        "x86" to Triple(1, 3, 52L),
        "x86_64" to Triple(2, 62, 64L),
    )
    val abiSet = expectedAbis.toSet()
    check(abiSet.isNotEmpty() && abiSet.size == expectedAbis.size && abiSet.all(elfFormats::containsKey)) {
        "Invalid Rust Android ABI selection."
    }
    val output = outputDir.toPath()
    fun children(directory: Path): Set<String> {
        check(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            "Missing or non-directory Rust JNI output."
        }
        return Files.newDirectoryStream(directory).use { entries ->
            entries.map { it.fileName.toString() }.toSet()
        }
    }
    check(children(output) == abiSet) { "Rust JNI output ABI set does not match the request." }
    for (abi in expectedAbis) {
        val abiDir = output.resolve(abi)
        val libraryName = "libaiostreams_native.so"
        check(children(abiDir) == setOf(libraryName)) { "Unexpected Rust JNI output for $abi." }
        val library = abiDir.resolve(libraryName)
        val (elfClass, machine, minSize) = elfFormats.getValue(abi)
        check(Files.isRegularFile(library, LinkOption.NOFOLLOW_LINKS)) { "Missing regular Rust JNI library for $abi." }
        val header = Files.newByteChannel(library, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS).use { channel ->
            check(channel.size() >= minSize) { "Truncated Rust JNI ELF for $abi." }
            val buffer = java.nio.ByteBuffer.allocate(24)
            while (buffer.hasRemaining()) {
                check(channel.read(buffer) > 0) { "Truncated Rust JNI ELF header for $abi." }
            }
            buffer.array()
        }
        fun byte(index: Int): Int = header[index].toInt() and 0xff
        fun u16(index: Int): Int = byte(index) or (byte(index + 1) shl 8)
        check(
            byte(0) == 0x7f && byte(1) == 0x45 && byte(2) == 0x4c && byte(3) == 0x46 &&
                byte(4) == elfClass && byte(5) == 1 && byte(6) == 1 &&
                u16(16) == 3 && u16(18) == machine &&
                byte(20) == 1 && byte(21) == 0 && byte(22) == 0 && byte(23) == 0
        ) { "Unexpected Rust JNI ELF architecture or format for $abi." }
    }
}
