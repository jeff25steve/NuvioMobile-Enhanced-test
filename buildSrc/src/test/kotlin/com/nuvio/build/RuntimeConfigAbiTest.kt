package com.nuvio.build

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URLClassLoader
import java.nio.file.Files
import java.lang.reflect.InvocationTargetException
import java.util.Properties
import java.util.zip.ZipFile

class RuntimeConfigAbiTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun exactLegacyDefaultsAndPrecedence() {
        val expected = mapOf(
            "TRAKT_REDIRECT_URI" to "nuvio://auth/trakt",
            "SIMKL_REDIRECT_URI" to "nuvio://auth/simkl",
            "SIMKL_APP_NAME" to "nuvio",
            "SUPPORTERS_WALL_URL" to "https://nuvio.tv/api/supporters/wall",
        )
        val defaults = resolveRuntimeConfig(Properties()) { null }.mapKeys { it.key.key }
        assertEquals(setOf(
            "NUVIO_SUPABASE_URL", "NUVIO_SUPABASE_ANON_KEY", "NUVIO_SUPABASE_FALLBACK_URL",
            "SENTRY_DSN", "TMDB_API_KEY", "TRAKT_CLIENT_ID", "TRAKT_REDIRECT_URI",
            "SIMKL_CLIENT_ID", "SIMKL_REDIRECT_URI", "SIMKL_APP_NAME", "MDBLIST_CLIENT_ID",
            "INTRODB_API_URL", "IMDB_RATINGS_API_BASE_URL", "IMDB_TAPFRAME_API_BASE_URL",
            "OMDB_API_KEY", "PREMIUMIZE_CLIENT_ID", "CONTRIBUTIONS_URL", "SUPPORTERS_WALL_URL",
            "DONATIONS_BASE_URL", "DONATIONS_DONATE_URL",
        ), defaults.keys)
        defaults.forEach { (key, value) -> assertEquals(expected[key] ?: "", value) }

        val trimmed = setOf(
            "NUVIO_SUPABASE_URL", "NUVIO_SUPABASE_ANON_KEY", "NUVIO_SUPABASE_FALLBACK_URL",
            "SENTRY_DSN", "TMDB_API_KEY",
        )
        val props = Properties().apply {
            runtimeFields.forEach { setProperty(it.key, "  local-${it.key}  ") }
        }
        val queried = mutableListOf<String>()
        val withLocal = resolveRuntimeConfig(props) { key ->
            queried += key
            "  env-$key  "
        }
        assertTrue(queried.isEmpty())
        withLocal.forEach { (field, value) ->
            val literal = "  local-${field.key}  "
            assertEquals(if (field.key in trimmed) literal.trim() else literal, value)
        }
        runtimeFields.forEach { props.setProperty(it.key, "  ") }
        val withBlank = resolveRuntimeConfig(props) { key ->
            queried += key
            "  env-$key  "
        }
        assertEquals(trimmed, queried.toSet())
        withBlank.forEach { (field, value) ->
            assertEquals(if (field.key in trimmed) "env-${field.key}" else "  ", value)
        }
        val allEnvironment = resolveRuntimeConfig(Properties()) { "  supplied  " }
        allEnvironment.forEach { (field, value) ->
            assertEquals(if (field.key in trimmed) "supplied" else expected[field.key] ?: "", value)
        }
    }

    @Test
    fun phaseAdmissionRejectsRuntimeProducerAndSyntheticPackaging() {
        admitRuntimePhase("local", "host", false)
        admitRuntimePhase("host-synthetic", "host", true)
        admitRuntimePhase("private", "package", true)
        admitRuntimePhase("private", "ios", true)
        for (role in listOf("host", "package", "ios")) {
            assertThrows(IllegalStateException::class.java) {
                admitRuntimePhase("producer", role, false)
            }
            assertThrows(IllegalStateException::class.java) {
                admitRuntimePhase("local", role, true)
            }
        }
        for (role in listOf("package", "ios")) {
            assertThrows(IllegalStateException::class.java) {
                admitRuntimePhase("host-synthetic", role, true)
            }
        }
    }

    @Test
    fun isolatedPhaseRequestAndCacheAdmissionFailClosed() {
        assertThrows(IllegalStateException::class.java) { selectRuntimeConfigPhase(null, true) }
        assertThrows(IllegalStateException::class.java) { selectRuntimeConfigPhase("local", true) }
        assertThrows(IllegalStateException::class.java) { selectRuntimeConfigPhase("unknown", false) }
        assertEquals("local", selectRuntimeConfigPhase(null, false))
        for (phase in listOf("private", "private-selector", "producer", "public-native-prime", "public-native-arm64")) {
            assertThrows(IllegalStateException::class.java) { validateRuntimeCacheMode(phase, true, false, false) }
            assertThrows(IllegalStateException::class.java) { validateRuntimeCacheMode(phase, false, true, false) }
            validateRuntimeCacheMode(phase, false, false, false)
        }
        for (phase in listOf("private", "private-selector")) {
            assertThrows(IllegalStateException::class.java) { validateRuntimeCacheMode(phase, false, false, true) }
        }
        for (phase in listOf("producer", "public-native-prime", "public-native-arm64")) {
            validateRuntimeCacheMode(phase, false, false, true)
            for (role in listOf("host", "package", "ios")) {
                assertThrows(IllegalStateException::class.java) { admitRuntimePhase(phase, role, false) }
            }
        }
        for (distribution in listOf("full", "playstore")) validateProducerDistributions(distribution, "appstore")
        assertThrows(IllegalArgumentException::class.java) { validateProducerDistributions(null, "appstore") }
        assertThrows(IllegalArgumentException::class.java) { validateProducerDistributions("full", "full") }
        validateRuntimeBuildRequest("producer", false, listOf(":composeApp:compileAndroidMain"))
        assertThrows(IllegalStateException::class.java) { validateRuntimeBuildRequest("producer", false, listOf(":composeApp:compileAndroidMain", ":androidApp:assembleFullRelease")) }
        assertThrows(IllegalStateException::class.java) { validateRuntimeBuildRequest("producer", false, listOf("compileAndroidMain")) }
        assertThrows(IllegalStateException::class.java) { validateRuntimeBuildRequest("private-selector", false, listOf("assemble")) }
        for (phase in listOf("public-native-prime", "public-native-arm64")) {
            validateRuntimeBuildRequest(phase, false, listOf(":androidApp:buildRust"))
            assertThrows(IllegalStateException::class.java) { validateRuntimeBuildRequest(phase, false, listOf("buildRust")) }
            validatePublicNativeDistributions(phase, "full", "appstore")
            assertThrows(IllegalArgumentException::class.java) { validatePublicNativeDistributions(phase, "playstore", "appstore") }
        }
        assertEquals(listOf("arm64-v8a"), selectNativeRustAbis("public-native-arm64", false))
        assertEquals(4, selectNativeRustAbis("public-native-prime", true).size)
    }

    @Test
    fun publicProducerRejectsEnvironmentNamesAndPrivateFilesWithoutReadingValues() {
        val root = temporary.newFolder()
        val missing = root.resolve("missing.properties")
        assertTrue(readRuntimeBuildProperties("producer", missing, true, { error("must not read any environment value") }) { emptySet() }.isEmpty())
        for (name in listOf("TMDB_API_KEY", "NUVIO_LOCAL_PROPERTIES_BASE64", "NUVIO_RELEASE_STORE_PASSWORD",
            "SENTRY_AUTH_TOKEN", "ORG_GRADLE_PROJECT_secret", "NUVIO_ANDROID_DISTRIBUTION", "GITHUB_TOKEN")) {
            assertThrows(IllegalStateException::class.java) {
                readRuntimeBuildProperties("producer", missing, true, { error("must not read any environment value") }) { setOf(name) }
            }
        }
        val real = root.resolve("real.properties").apply { writeText("TMDB_API_KEY=synthetic-negative-control") }
        val link = root.resolve("link.properties")
        Files.createSymbolicLink(link.toPath(), real.toPath())
        for (file in listOf(real, link, root)) {
            assertThrows(IllegalStateException::class.java) {
                readRuntimeBuildProperties("producer", file, true, { error("must not read any environment value") }) { emptySet() }
            }
        }
        assertThrows(IllegalStateException::class.java) {
            readRuntimeBuildProperties("private", link, true, { null }) { emptySet() }
        }
    }

    @Test
    fun privateSelectorAdmitsOnlyExactRequestAndEmitsOnlyNormalizedLabels() {
        assertEquals("private-selector", selectRuntimeConfigPhase("private-selector", true))
        for (githubActions in listOf(false, true)) {
            validateRuntimeBuildRequest(
                "private-selector", githubActions, listOf(":composeApp:writeLegacyBenchmarkHostDistributions"),
            )
            for (tasks in listOf(
                listOf(":composeApp:testAndroidHostTest"),
                listOf(":androidApp:assembleFullRelease"),
                listOf(":composeApp:writeLegacyBenchmarkHostDistributions", ":composeApp:compileAndroidMain"),
                emptyList(),
            )) {
                assertThrows(IllegalStateException::class.java) {
                    validateRuntimeBuildRequest("private-selector", githubActions, tasks)
                }
            }
            for (role in listOf("host", "package", "ios")) {
                assertThrows(IllegalStateException::class.java) {
                    admitRuntimePhase("private-selector", role, githubActions)
                }
            }
        }
        assertEquals("android=full\nios=appstore\n", legacyHostDistributionReceipt("full", "appstore"))
        assertEquals("android=playstore\nios=full\n", legacyHostDistributionReceipt("playstore", "full"))
        assertThrows(IllegalStateException::class.java) { legacyHostDistributionReceipt("Full", "appstore") }
        val invalid = assertThrows(IllegalStateException::class.java) {
            legacyHostDistributionReceipt("playstore", "synthetic-should-not-appear")
        }
        assertEquals("Invalid selected legacy host distribution", invalid.message)
    }

    @Test
    fun privateAndPublicProducerCacheModesFailClosed() {
        for (phase in listOf("private", "private-selector", "producer", "public-native-prime", "public-native-arm64")) {
            for (requested in listOf(null, false)) {
                validateRuntimeCacheMode(phase, requested, false, false)
            }
            for ((requested, active) in listOf(true to false, false to true, null to true, true to true)) {
                val failure = assertThrows(IllegalStateException::class.java) {
                    validateRuntimeCacheMode(phase, requested, active, false)
                }
                assertEquals("Isolated runtime phase requires configuration cache disabled", failure.message)
            }
        }
        for (phase in listOf("private", "private-selector")) {
            val failure = assertThrows(IllegalStateException::class.java) {
                validateRuntimeCacheMode(phase, false, false, true)
            }
            assertEquals("Private runtime phase requires build cache disabled", failure.message)
        }
        for (phase in listOf("producer", "public-native-prime", "public-native-arm64")) {
            validateRuntimeCacheMode(phase, false, false, true)
        }
        for (phase in listOf("local", "host-synthetic")) {
            validateRuntimeCacheMode(phase, true, true, true)
        }
    }

    @Test
    fun publicNativePrimeCannotRequestOrGenerateRuntimeRoles() {
        for (githubActions in listOf(false, true)) {
            assertEquals("public-native-prime", selectRuntimeConfigPhase("public-native-prime", githubActions))
            validateRuntimeBuildRequest("public-native-prime", githubActions, listOf(":androidApp:buildRust"))
            for (tasks in listOf(
                emptyList(),
                listOf("buildRust"),
                listOf(":androidApp:assembleFullRelease"),
                listOf(":androidApp:buildRust", ":composeApp:compileAndroidMain"),
                listOf(":composeApp:testAndroidHostTest"),
            )) {
                assertThrows(IllegalStateException::class.java) {
                    validateRuntimeBuildRequest("public-native-prime", githubActions, tasks)
                }
            }
            for (role in listOf("host", "package", "ios")) {
                assertThrows(IllegalStateException::class.java) {
                    admitRuntimePhase("public-native-prime", role, githubActions)
                }
            }
        }
        val file = temporary.newFile()
        file.writeText("KEY=\\uNOPE")
        val noRead: (String) -> String? = { throw AssertionError("environment value accessed") }
        val failure = assertThrows(IllegalStateException::class.java) {
            readRuntimeBuildProperties("public-native-prime", file, true, noRead) { setOf("TMDB_API_KEY") }
        }
        assertEquals("Forbidden public native-prime environment input", failure.message)
    }

    @Test
    fun publicNativeArm64RequiresExactTaskAndCannotGenerateRuntimeRoles() {
        val phase = "public-native-arm64"
        for (githubActions in listOf(false, true)) {
            assertEquals(phase, selectRuntimeConfigPhase(phase, githubActions))
            validateRuntimeBuildRequest(phase, githubActions, listOf(":androidApp:buildRust"))
            for (tasks in listOf(
                emptyList(),
                listOf("buildRust"),
                listOf(":androidApp:assembleFullBenchmarkRelease"),
                listOf(":androidApp:buildRust", ":androidApp:buildRust"),
                listOf(":androidApp:buildRust", ":composeApp:compileAndroidMain"),
                listOf(":composeApp:testAndroidHostTest"),
            )) {
                val failure = assertThrows(IllegalStateException::class.java) {
                    validateRuntimeBuildRequest(phase, githubActions, tasks)
                }
                assertEquals("Public native ARM64 requires the exact native build request", failure.message)
            }
            for (role in listOf("host", "package", "ios")) {
                val failure = assertThrows(IllegalStateException::class.java) {
                    admitRuntimePhase(phase, role, githubActions)
                }
                assertEquals("Runtime backend generation is forbidden in public native-ARM64 phase", failure.message)
            }
        }
        val file = temporary.newFile()
        file.writeText("KEY=\\uNOPE")
        val noRead: (String) -> String? = { throw AssertionError("environment value accessed") }
        val failure = assertThrows(IllegalStateException::class.java) {
            readRuntimeBuildProperties(phase, file, true, noRead) { setOf("TMDB_API_KEY") }
        }
        assertEquals("Forbidden public native-ARM64 environment input", failure.message)
    }

    @Test
    fun publicNativeArm64SelectsSameAbiInputWithoutChangingOrdinaryAbiSelection() {
        val four = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        val arm64 = listOf("arm64-v8a")
        for (phase in listOf("local", "private", "private-selector", "host-synthetic", "producer")) {
            assertFalse(isPublicNativeRuntimePhase(phase))
            assertEquals(four, selectNativeRustAbis(phase, false))
            assertEquals(arm64, selectNativeRustAbis(phase, true))
        }
        assertEquals(four, selectNativeRustAbis("public-native-prime", false))
        assertEquals(four, selectNativeRustAbis("public-native-prime", true))
        assertEquals(arm64, selectNativeRustAbis("public-native-arm64", false))
        assertEquals(arm64, selectNativeRustAbis("public-native-arm64", true))
        assertEquals(
            selectNativeRustAbis("private", true),
            selectNativeRustAbis("public-native-arm64", false),
        )
        for (phase in listOf("public-native-prime", "public-native-arm64")) {
            assertTrue(isPublicNativeRuntimePhase(phase))
            validatePublicNativeDistributions(phase, "full", "appstore")
            for ((android, ios) in listOf(
                null to "appstore", "full" to null, "playstore" to "appstore",
                "full" to "full", "Full" to "appstore", "full" to "appstore ",
            )) {
                val failure = assertThrows(IllegalArgumentException::class.java) {
                    validatePublicNativeDistributions(phase, android, ios)
                }
                assertEquals(
                    if (phase == "public-native-prime")
                        "Public native prime requires explicit Full and App Store distributions"
                    else "Public native ARM64 requires explicit Full and App Store distributions",
                    failure.message,
                )
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            validatePublicNativeDistributions("private", "full", "appstore")
        }
    }

    @Test
    fun syntheticHostRejectsRealOrUnexpectedInputs() {
        val props = Properties().apply {
            setProperty("NUVIO_ANDROID_DISTRIBUTION", "playstore")
            setProperty("NUVIO_IOS_DISTRIBUTION", "appstore")
            setProperty("NUVIO_SUPABASE_URL", "https://host-validation.example.invalid")
            setProperty("NUVIO_SUPABASE_ANON_KEY", "synthetic-host-publishable-key")
            setProperty("TMDB_API_KEY", "synthetic-host-bundled-key")
            setProperty("CONTRIBUTIONS_URL", "https://host-validation.example.invalid/contributors")
            setProperty("SUPPORTERS_WALL_URL", "https://host-validation.example.invalid/supporters")
        }
        validateSyntheticHost(props) { null }
        val file = temporary.newFile()
        file.outputStream().use { props.store(it, null) }
        for (phase in listOf("public-native-prime", "public-native-arm64")) {
            assertEquals(props, readRuntimeBuildProperties(phase, file, true, { null }) { emptySet() })
        }
        assertThrows(IllegalStateException::class.java) {
            validateSyntheticHost(props) { if (it == "SENTRY_DSN") "" else null }
        }
        props.setProperty("TMDB_API_KEY", "synthetic-negative-control")
        assertThrows(IllegalStateException::class.java) { validateSyntheticHost(props) { null } }
        file.outputStream().use { props.store(it, null) }
        for (phase in listOf("public-native-prime", "public-native-arm64")) {
            assertThrows(IllegalStateException::class.java) {
                readRuntimeBuildProperties(phase, file, true, { null }) { emptySet() }
            }
        }
        props.setProperty("TMDB_API_KEY", "synthetic-host-bundled-key")
        props.setProperty("unexpected-key", "synthetic-negative-control")
        assertThrows(IllegalStateException::class.java) { validateSyntheticHost(props) { null } }
    }

    @Test
    fun privateIosPublicationRejectsSymlinkAndKeepsOutsideFilesUntouched() {
        val root = temporary.newFolder()
        val outside = temporary.newFolder()
        val outsideFile = outside.resolve("Config.kt").apply { writeText("outside-sentinel") }
        val output = root.resolve("generated").apply { mkdir() }
        val expected = mapOf("com/nuvio/Config.kt" to "synthetic-generated")
        val nested = output.resolve("com").apply { mkdir() }
        val link = nested.resolve("nuvio").toPath()
        Files.createSymbolicLink(link, outside.toPath())
        assertThrows(IllegalStateException::class.java) {
            writePrivateIosRuntimeConfigs(root, output, expected)
        }
        assertEquals("outside-sentinel", outsideFile.readText())
        Files.delete(link)
        val parent = nested.resolve("nuvio").apply { mkdir() }
        val leafLink = parent.resolve("Config.kt").toPath()
        Files.createSymbolicLink(leafLink, outsideFile.toPath())
        assertThrows(IllegalStateException::class.java) {
            writePrivateIosRuntimeConfigs(root, output, expected)
        }
        assertEquals("outside-sentinel", outsideFile.readText())
        Files.delete(leafLink)
        val extra = output.resolve("unexpected").toPath()
        Files.createSymbolicLink(extra, outside.toPath())
        assertThrows(IllegalStateException::class.java) {
            writePrivateIosRuntimeConfigs(root, output, expected)
        }
        assertFalse(parent.resolve("Config.kt").exists())
        Files.delete(extra)
        assertThrows(IllegalStateException::class.java) {
            writePrivateIosRuntimeConfigs(root, output, mapOf("../outside.kt" to "synthetic"))
        }
        writePrivateIosRuntimeConfigs(root, output, expected)
        assertEquals("synthetic-generated", parent.resolve("Config.kt").readText())
        writePrivateIosRuntimeConfigs(root, output, mapOf("com/nuvio/Config.kt" to "synthetic-rotated"))
        assertEquals("synthetic-rotated", parent.resolve("Config.kt").readText())
        assertEquals("outside-sentinel", outsideFile.readText())
    }

    @Test
    fun privateBackendRejectsOutputAndTempSymlinksBeforeCompilation() {
        val root = temporary.newFolder()
        val outside = temporary.newFolder()
        val outsideFile = outside.resolve("backend.jar").apply { writeText("outside-sentinel") }
        val temp = root.resolve("temporary").apply { mkdir() }
        val output = root.resolve("generated").apply { mkdir() }
        val values = runtimeFields.associateWith { "synthetic" }
        val source = runtimeBackendSource(values)
        val leaf = output.resolve("backend.jar").toPath()
        Files.createSymbolicLink(leaf, outsideFile.toPath())
        assertThrows(IllegalStateException::class.java) {
            writeJavaAbiJar(source, RUNTIME_BACKEND_CLASS, leaf.toFile(), temp, root)
        }
        assertEquals("outside-sentinel", outsideFile.readText())
        Files.delete(leaf)
        val alias = root.resolve("alias").toPath()
        Files.createSymbolicLink(alias, outside.toPath())
        assertThrows(IllegalStateException::class.java) {
            writeJavaAbiJar(source, RUNTIME_BACKEND_CLASS, alias.resolve("backend.jar").toFile(), temp, root)
        }
        assertThrows(IllegalStateException::class.java) {
            writeJavaAbiJar(source, RUNTIME_BACKEND_CLASS, leaf.toFile(), alias.toFile(), root)
        }
        assertEquals("outside-sentinel", outsideFile.readText())
        assertFalse(Files.exists(leaf))
        writeJavaAbiJar(source, RUNTIME_BACKEND_CLASS, leaf.toFile(), temp, root)
        ZipFile(leaf.toFile()).use { zip ->
            assertEquals(listOf(RUNTIME_BACKEND_CLASS), zip.entries().toList().map { it.name })
        }
        assertTrue(temp.listFiles()!!.isEmpty())
    }

    @Test
    fun privateTasksRejectInvalidDestinationsBeforeValueSupplier() {
        val root = temporary.newFolder()
        val outside = temporary.newFolder()
        val archive = root.resolve("archive.jar")
        val temp = root.resolve("temp").apply { mkdir() }
        var reads = 0
        val forbiddenRead: () -> Map<RuntimeField, String> = {
            reads++
            throw AssertionError("Private value supplier invoked on invalid output")
        }
        assertTrue(archive.mkdir())
        assertThrows(IllegalStateException::class.java) {
            generatePrivateRuntimeBackend(root, archive, temp, forbiddenRead)
        }
        assertTrue(archive.delete())
        val invalidTemp = root.resolve("invalid-temp").apply { writeText("not-a-directory") }
        assertThrows(IllegalStateException::class.java) {
            generatePrivateRuntimeBackend(root, archive, invalidTemp, forbiddenRead)
        }
        val link = root.resolve("archive-link.jar").toPath()
        val outsideFile = outside.resolve("archive.jar").apply { writeText("outside-sentinel") }
        Files.createSymbolicLink(link, outsideFile.toPath())
        assertThrows(IllegalStateException::class.java) {
            generatePrivateRuntimeBackend(root, link.toFile(), temp, forbiddenRead)
        }
        val ios = root.resolve("ios").apply { mkdir() }
        val unexpected = ios.resolve("unexpected").toPath()
        Files.createSymbolicLink(unexpected, outside.toPath())
        assertThrows(IllegalStateException::class.java) {
            generatePrivateIosRuntimeConfigs(root, ios, forbiddenRead)
        }
        Files.delete(unexpected)
        val leaf = ios.resolve("com/nuvio/app/core/network/SupabaseConfig.kt")
        assertTrue(leaf.mkdirs())
        assertThrows(IllegalStateException::class.java) {
            generatePrivateIosRuntimeConfigs(root, ios, forbiddenRead)
        }
        assertEquals(0, reads)
        assertEquals("outside-sentinel", outsideFile.readText())
        assertFalse(archive.exists())
        assertTrue(temp.listFiles()!!.isEmpty())
        assertTrue(leaf.delete())
        val validRead: () -> Map<RuntimeField, String> = {
            reads++
            runtimeFields.associateWith { "synthetic-${it.key}" }
        }
        generatePrivateRuntimeBackend(root, archive, temp, validRead)
        assertEquals(1, reads)
        ZipFile(archive).use { zip ->
            assertEquals(listOf(RUNTIME_BACKEND_CLASS), zip.entries().toList().map { it.name })
        }
        generatePrivateIosRuntimeConfigs(root, ios, validRead)
        assertEquals(2, reads)
        assertEquals(10, ios.walkTopDown().count { it.isFile })
        assertTrue(leaf.readText().contains("synthetic-NUVIO_SUPABASE_URL"))
        assertEquals("outside-sentinel", outsideFile.readText())
        assertTrue(temp.listFiles()!!.isEmpty())
    }

    @Test
    fun stableStubAndRuntimeExposeAllTwentyExactValues() {
        val root = temporary.newFolder()
        fun jar(label: String, values: Map<RuntimeField, String>?) = root.resolve("$label.jar").also {
            writeJavaAbiJar(runtimeBackendSource(values), RUNTIME_BACKEND_CLASS, it, root)
            ZipFile(it).use { zip ->
                assertEquals(listOf(RUNTIME_BACKEND_CLASS), zip.entries().toList().map { entry -> entry.name })
            }
        }
        val values = runtimeFields.associateWith { "synthetic-${it.key}-é-😀-\\-\"-\n\r\t\u0000" }
        val stub = jar("stub", null)
        val implementation = jar("runtime", values)
        assertArrayEquals(stub.readBytes(), jar("stub-again", null).readBytes())
        assertArrayEquals(implementation.readBytes(), jar("runtime-again", values).readBytes())
        assertFalse(stub.readBytes().contentEquals(implementation.readBytes()))
        fun read(file: java.io.File, check: (Class<*>) -> Unit) {
            URLClassLoader(arrayOf(file.toURI().toURL()), null).use { loader ->
                val type = loader.loadClass("com.nuvio.app.core.build.abi.RuntimeConfigBackend")
                assertEquals(runtimeFields.map { it.method }.toSet(), type.declaredMethods.map { it.name }.toSet())
                assertTrue(java.lang.reflect.Modifier.isFinal(type.modifiers))
                assertTrue(type.declaredFields.isEmpty())
                assertTrue(java.lang.reflect.Modifier.isPrivate(type.declaredConstructors.single().modifiers))
                assertTrue(type.declaredMethods.all { method ->
                    java.lang.reflect.Modifier.isPublic(method.modifiers) &&
                        java.lang.reflect.Modifier.isStatic(method.modifiers) &&
                        method.parameterCount == 0 && method.returnType == String::class.java
                })
                check(type)
            }
        }
        read(stub) { type ->
            runtimeFields.forEach { field ->
                val method = type.getMethod(field.method)
                assertEquals(String::class.java, method.returnType)
                assertTrue(assertThrows(InvocationTargetException::class.java) {
                    method.invoke(null)
                }.cause is AssertionError)
            }
        }
        read(implementation) { type ->
            runtimeFields.forEach { field ->
                assertEquals(values.getValue(field), type.getMethod(field.method).invoke(null))
            }
        }
    }
}
