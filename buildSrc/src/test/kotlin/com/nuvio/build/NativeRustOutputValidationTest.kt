package com.nuvio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativeRustOutputValidationTest {
    @get:Rule val temporary = TemporaryFolder()

    private data class Abi(val name: String, val elfClass: Int, val machine: Int, val headerSize: Int)
    private val abis = listOf(
        Abi("arm64-v8a", 2, 183, 64),
        Abi("armeabi-v7a", 1, 40, 52),
        Abi("x86", 1, 3, 52),
        Abi("x86_64", 2, 62, 64),
    )
    private val names = abis.map { it.name }
    private val library = "libaiostreams_native.so"

    private fun elf(abi: Abi): ByteArray = ByteArray(abi.headerSize).also { bytes ->
        bytes[0] = 0x7f
        bytes[1] = 'E'.code.toByte()
        bytes[2] = 'L'.code.toByte()
        bytes[3] = 'F'.code.toByte()
        bytes[4] = abi.elfClass.toByte()
        bytes[5] = 1 // little endian
        bytes[6] = 1 // EI_VERSION
        bytes[16] = 3 // ET_DYN (little-endian uint16)
        bytes[18] = (abi.machine and 0xff).toByte()
        bytes[19] = (abi.machine ushr 8).toByte()
        bytes[20] = 1 // e_version (little-endian uint32)
        bytes[if (abi.elfClass == 2) 52 else 40] = abi.headerSize.toByte()
    }

    private fun output(selected: List<Abi> = abis): File = temporary.newFolder().also { root ->
        for (abi in selected) {
            val dir = root.resolve(abi.name)
            check(dir.mkdir())
            dir.resolve(library).writeBytes(elf(abi))
        }
    }

    private fun assertRejected(root: File, expected: List<String> = names) {
        assertThrows(IllegalStateException::class.java) {
            validateRustAndroidJniOutputs(root, expected)
        }
    }

    @Test fun exactFourAbisAndArm64OnlyAreAccepted() {
        val all = output()
        validateRustAndroidJniOutputs(all, names)
        validateRustAndroidJniOutputs(all, names.reversed())
        validateRustAndroidJniOutputs(output(listOf(abis.first())), listOf(names.first()))
    }

    @Test fun requestedAbiListMustBeNonemptySupportedAndUnique() {
        val root = output()
        assertRejected(root, emptyList())
        assertRejected(root, names + names.first())
        assertRejected(root, names + "riscv64")
        assertRejected(root, listOf("../arm64-v8a"))
    }

    @Test fun staleOrMissingAbiDirectoryCannotBeCached() {
        val root = output()
        assertRejected(root, listOf(names.first()))
        check(root.resolve(names.last()).deleteRecursively())
        assertRejected(root)
        check(root.resolve("unexpected-abi").mkdir())
        assertRejected(root)
    }

    @Test fun rootMustBeDirectoryAndContainOnlyRequestedAbiDirectories() {
        val nonexistent = temporary.newFolder().resolve("absent")
        assertRejected(nonexistent)
        assertRejected(temporary.newFile())
        val root = output()
        root.resolve("not-an-abi.txt").writeText("unexpected")
        assertRejected(root)
    }

    @Test fun expectedAbiEntryMustBeDirectoryAndLibraryMustBeRegularFile() {
        val root = output()
        val abiDir = root.resolve(names.first())
        check(abiDir.deleteRecursively())
        abiDir.writeText("not a directory")
        assertRejected(root)
        check(abiDir.delete())
        check(abiDir.mkdir())
        assertRejected(root)
        check(abiDir.resolve(library).mkdir())
        assertRejected(root)
    }

    @Test fun truncatedElfHeadersForEveryAbiAreRejected() {
        for (abi in abis) {
            val root = output()
            val file = root.resolve(abi.name).resolve(library)
            file.writeBytes(ByteArray(0))
            assertRejected(root)
            file.writeBytes(elf(abi).copyOf(abi.headerSize - 1))
            assertRejected(root)
        }
    }

    @Test fun everyElfIdentityFieldMustMatch() {
        val invalid = listOf(
            0 to 0, // magic
            1 to 0, // magic
            2 to 0, // magic
            3 to 0, // magic
            4 to 0, // ELF class
            5 to 2, // big endian instead of Android little endian
            6 to 0, // EI_VERSION
            16 to 2, // ET_EXEC, not ET_DYN
            17 to 1, // high byte of e_type
            18 to 0, // machine low byte
            19 to 1, // high byte of e_machine
            20 to 0, // e_version
            21 to 1, // high byte of e_version
            22 to 1,
            23 to 1,
        )
        for (abi in abis) {
            val root = output()
            val file = root.resolve(abi.name).resolve(library)
            for ((offset, value) in invalid) {
                val bytes = elf(abi)
                bytes[offset] = value.toByte()
                file.writeBytes(bytes)
                assertRejected(root)
            }
        }
    }

    @Test fun completeWellFormedElfFromAnotherAbiCannotMasqueradeAsRequestedAbi() {
        for (abi in abis) for (other in abis.filter { it != abi }) {
            val root = output()
            root.resolve(abi.name).resolve(library).writeBytes(elf(other))
            assertRejected(root)
        }
    }

    @Test fun staleAdditionalLibrariesAndNestedOutputsCannotBeCached() {
        val root = output()
        val abi = abis.first()
        val dir = root.resolve(abi.name)
        val extra = dir.resolve("libunexpected.so")
        extra.writeBytes(elf(abi))
        assertRejected(root)
        check(extra.delete())
        val nested = dir.resolve("nested")
        check(nested.mkdir())
        nested.resolve(library).writeBytes(elf(abi))
        assertRejected(root)
        check(nested.deleteRecursively())
        validateRustAndroidJniOutputs(root, names)
    }

    @Test fun symlinkedRootAbiAndLibraryNeverAdmitted() {
        // Linux is the required host/CI gate; Windows without symlink privileges
        // is not a native qualification surface for this file-system control.
        assumeTrue(!System.getProperty("os.name", "").startsWith("Windows", ignoreCase = true))
        val root = output()
        val linkParent = temporary.newFolder()
        val link = linkParent.resolve("output")
        Files.createSymbolicLink(link.toPath(), root.toPath())
        assertRejected(link)

        val abi = abis.first()
        val actualDir = root.resolve(abi.name)
        val external = temporary.newFolder()
        external.resolve(library).writeBytes(elf(abi))
        check(actualDir.deleteRecursively())
        Files.createSymbolicLink(actualDir.toPath(), external.toPath())
        assertRejected(root)
        Files.delete(actualDir.toPath())
        check(actualDir.mkdir())
        Files.createSymbolicLink(actualDir.resolve(library).toPath(), external.resolve(library).toPath())
        assertRejected(root)
    }
    private fun generatedOutput(base: File = temporary.newFolder()): File =
        base.resolve("build/cargo/jniLibs")

    private fun assertResetRejected(output: File) {
        assertThrows(IllegalStateException::class.java) {
            resetRustAndroidJniOutput(output)
        }
    }

    private fun requireSymlinkSupport() {
        assumeTrue(!System.getProperty("os.name", "").startsWith("Windows", ignoreCase = true))
    }

    @Test fun resetCreatesMissingDirectoryAndRemovesOrdinaryStaleOutput() {
        val root = generatedOutput()
        resetRustAndroidJniOutput(root)
        assertTrue(root.isDirectory)
        assertTrue(root.list()?.isEmpty() == true)
        val stale = root.resolve("old-abi/nested")
        check(stale.mkdirs())
        stale.resolve("old.so").writeText("stale")
        root.resolve("old.txt").writeText("stale")
        resetRustAndroidJniOutput(root)
        assertTrue(root.isDirectory)
        assertTrue(root.list()?.isEmpty() == true)
    }

    @Test fun resetRejectsUnexpectedOutputShapeWithoutDeletingFiles() {
        val base = temporary.newFolder()
        for (root in listOf(base.resolve("build/cargo/not-jniLibs"), base.resolve("build/not-cargo/jniLibs"))) {
            check(root.mkdirs())
            val sentinel = root.resolve("untouched")
            sentinel.writeText("keep")
            assertResetRejected(root)
            assertEquals("keep", sentinel.readText())
        }
    }

    @Test fun resetRejectsNonDirectoryRootAndAncestorsWithoutDeletingFiles() {
        val base = temporary.newFolder()
        val root = generatedOutput(base)
        val build = base.resolve("build")
        val cargo = build.resolve("cargo")
        build.writeText("build sentinel")
        assertResetRejected(root)
        assertEquals("build sentinel", build.readText())
        check(build.delete())
        check(build.mkdir())
        cargo.writeText("cargo sentinel")
        assertResetRejected(root)
        assertEquals("cargo sentinel", cargo.readText())
        check(cargo.delete())
        check(cargo.mkdir())
        root.writeText("root sentinel")
        assertResetRejected(root)
        assertEquals("root sentinel", root.readText())
    }

    @Test fun resetDeletesNestedLinksAsLinksWithoutTouchingExternalTargets() {
        requireSymlinkSupport()
        val root = generatedOutput()
        resetRustAndroidJniOutput(root)
        val external = temporary.newFolder()
        val sentinel = external.resolve("untouched")
        sentinel.writeText("keep")
        val nested = root.resolve("stale-abi")
        check(nested.mkdir())
        nested.resolve("ordinary.txt").writeText("remove")
        Files.createSymbolicLink(nested.resolve("directory-link").toPath(), external.toPath())
        Files.createSymbolicLink(root.resolve("file-link").toPath(), sentinel.toPath())
        Files.createSymbolicLink(root.resolve("dangling-link").toPath(), external.resolve("absent").toPath())
        resetRustAndroidJniOutput(root)
        assertEquals("keep", sentinel.readText())
        assertFalse(external.resolve("absent").exists())
        assertTrue(root.isDirectory)
        assertTrue(root.list()?.isEmpty() == true)
    }

    @Test fun resetRejectsRootSymlinkAndKeepsTargetUntouched() {
        requireSymlinkSupport()
        val root = generatedOutput()
        check(root.parentFile.mkdirs())
        val external = temporary.newFolder()
        val sentinel = external.resolve("untouched")
        sentinel.writeText("keep")
        Files.createSymbolicLink(root.toPath(), external.toPath())
        assertResetRejected(root)
        assertTrue(Files.isSymbolicLink(root.toPath()))
        assertEquals("keep", sentinel.readText())
    }

    @Test fun resetRejectsCargoAndBuildAncestorSymlinksAndKeepsTargetsUntouched() {
        requireSymlinkSupport()
        for (ancestor in listOf("cargo", "build")) {
            val base = temporary.newFolder()
            val root = generatedOutput(base)
            val external = temporary.newFolder()
            val link: File
            val targetRoot: File
            if (ancestor == "cargo") {
                val build = base.resolve("build")
                check(build.mkdir())
                link = build.resolve("cargo")
                targetRoot = external.resolve("jniLibs")
            } else {
                link = base.resolve("build")
                targetRoot = external.resolve("cargo/jniLibs")
            }
            check(targetRoot.mkdirs())
            val sentinel = targetRoot.resolve("untouched")
            sentinel.writeText("keep")
            Files.createSymbolicLink(link.toPath(), external.toPath())
            assertResetRejected(root)
            assertTrue(Files.isSymbolicLink(link.toPath()))
            assertEquals("keep", sentinel.readText())
        }
    }

    @Test fun resetBoundsUnexpectedDepthWithoutCrossingBoundary() {
        val root = generatedOutput()
        resetRustAndroidJniOutput(root)
        var deep = root
        repeat(9) { deep = deep.resolve("nested") }
        check(deep.mkdirs())
        val inner = deep.resolve("untouched-beyond-bound")
        inner.writeText("keep inner")
        val outside = temporary.newFolder().resolve("untouched")
        outside.writeText("keep outside")
        assertResetRejected(root)
        assertEquals("keep inner", inner.readText())
        assertEquals("keep outside", outside.readText())
    }

    @Test fun resetBoundsUnexpectedEntryCountWithoutTouchingOutsideFiles() {
        val root = generatedOutput()
        resetRustAndroidJniOutput(root)
        repeat(1025) { root.resolve("stale-$it").writeText("stale") }
        val outside = temporary.newFolder().resolve("untouched")
        outside.writeText("keep outside")
        assertResetRejected(root)
        assertTrue(root.isDirectory)
        assertTrue(root.list()?.isNotEmpty() == true)
        assertEquals("keep outside", outside.readText())
    }

}
