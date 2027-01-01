package com.nuvio.app.features.streams

import com.nuvio.app.features.details.MetadataAccessOwner
import com.nuvio.app.features.profiles.ProfileSettingsOwnership
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.Job
import com.nuvio.app.features.player.SourceSearchOwnership
import com.nuvio.app.features.plugins.PluginSettingsSearchRevision

class StreamSearchAuthorityTest {
    private val profiles = ProfileSettingsOwnership(1)
    private var account = "account-a"
    private var row = "row-a"
    private var resolver: Any? = Any()

    init {
        check(profiles.finishSelection(profiles.beginSelection(1) {}))
    }

    private fun capture(): StreamSearchAuthority {
        val lease = checkNotNull(profiles.capture(1))
        val expectedAccount = account
        val expectedRow = row
        val expectedResolver = resolver
        val metadataOwner = MetadataAccessOwner(Triple(lease, expectedAccount, expectedRow)) { action ->
            profiles.runIfCurrent(lease) {
                if (account != expectedAccount || row != expectedRow) false
                else { action(); true }
            } == true
        }
        return StreamSearchAuthority(lease.profileId, metadataOwner, expectedResolver, emptyFlow()) { action ->
            if (resolver !== expectedResolver) false else { action(); true }
        }
    }

    private val addon = Any()
    private val plugin = Any()
    private val usenet = Any()
    private val config = StreamSearchSourceConfiguration(listOf(addon), listOf("server:opaque"), 1,
        listOf(StreamSearchPluginGroupIdentity(false, listOf(plugin))), usenet)
    private fun query(parent: String = "show-a", parentType: String = "series") =
        streamSearchMediaKey("series", "shared-video", 1, 2, parent, parentType)

    @Test
    fun equivalentSameOwnerConsumerPlansReuseOneExactKey() {
        val primary = assertNotNull(capture().keyFor(query(), config))
        val prefetch = assertNotNull(capture().keyFor(query(), config.copy(addonTokens = listOf(addon))))
        assertEquals(primary, prefetch)
        assertEquals(1, setOf(primary, prefetch).size)
    }

    @Test
    fun sameIndexReplacementCannotReuseOrAdmitOldAsyncPlan() {
        val old = capture()
        val key = assertNotNull(old.keyFor(query(), config))
        val replacement = profiles.beginSelection(1) {}
        account = "account-b"
        row = "row-b"
        check(profiles.finishSelection(replacement))
        assertFalse(old.isCurrent())
        assertNull(old.keyFor(query(), config))
        val next = assertNotNull(capture().keyFor(query(), config))
        assertNotEquals(key, next)
    }

    @Test
    fun typedParentIsPartOfExactMediaIdentityEvenWhenVideoIdIsReused() {
        val owner = capture()
        val key = assertNotNull(owner.keyFor(query(), config))
        assertNotEquals(key, owner.keyFor(query("show-b"), config))
        assertNotEquals(key, owner.keyFor(query(parentType = "movie"), config))
        assertEquals(key, owner.keyFor(query(parentType = "TV"), config))
    }

    @Test
    fun credentialAndSourceTokensAreExactNotHashOnly() {
        class CollidingToken { override fun hashCode(): Int = 7 }
        val a = CollidingToken()
        val b = CollidingToken()
        resolver = a
        val old = capture()
        val first = assertNotNull(old.keyFor(query(), config))
        assertEquals(a.hashCode(), b.hashCode())
        resolver = b
        assertNull(old.keyFor(query(), config))
        val next = assertNotNull(capture().keyFor(query(), config))
        assertNotEquals(first, next)
        val owner = capture()
        assertNotEquals(next, owner.keyFor(query(), config.copy(addonTokens = listOf(Any()))))
        assertNotEquals(next, owner.keyFor(query(), config.copy(serverRevision = 2)))
        assertNotEquals(next, owner.keyFor(query(), config.copy(pluginGroups = listOf(StreamSearchPluginGroupIdentity(true, listOf(plugin))))))
        assertNotEquals(next, owner.keyFor(query(), config.copy(usenetToken = Any())))
        assertFalse(next.toString().contains("shared-video"))
        assertFalse(next.toString().contains("account"))
    }
    @Test
    fun localCacheCannotSkipSearchAfterOwnerSourceOrTypedParentChanges() {
        val key = LocalStreamRequestKey(capture().key, query(), false, configuration = config)
        assertEquals(key, LocalStreamRequestKey(capture().key, query(), false, configuration = config.copy()))
        assertNotEquals(key, key.copy(media = query("show-b")))
        assertNotEquals(key, key.copy(configuration = config.copy(serverRevision = 2)))
        assertNotEquals(key, key.copy(pluginGrouping = true))
        resolver = Any()
        assertNotEquals(key, LocalStreamRequestKey(capture().key, query(), false, configuration = config))
    }

    @Test
    fun uiRequestTokenRetainsTypedParentAndUnambiguousFields() {
        assertNotEquals(streamSearchRequestToken(query("show-a"), false), streamSearchRequestToken(query("show-b"), false))
        assertEquals(streamSearchRequestToken(query(parentType = "series"), false),
            streamSearchRequestToken(query(parentType = "TV"), false))
        assertNotEquals(streamSearchRequestToken(query(), false), streamSearchRequestToken(query(), true))
        val first = streamSearchMediaKey("series", "a::b", 1, 2, "c")
        val second = streamSearchMediaKey("series", "a", 1, 2, "b::c")
        assertNotEquals(streamSearchRequestToken(first, false), streamSearchRequestToken(second, false))
    }

    @Test
    fun queuedOldPlanCannotMutateEitherReplacementRequestLane() {
        val stale = capture()
        val lanes = listOf(SourceSearchOwnership(), SourceSearchOwnership())
        val old = profiles.beginSelection(1) {}
        account = "account-b"
        row = "row-b"
        check(profiles.finishSelection(old))
        val current = capture()
        for (lane in lanes) {
            val currentJob = Job()
            var state = "current"
            val generation = assertNotNull(lane.runIfCurrent(current, { true }) { lane.begin() })
            assertNull(lane.runIfCurrent(stale, { true }) {
                lane.begin()
                state = "stale"
                currentJob.cancel()
                true
            })
            assertNull(lane.runIfCurrent(current, { false }) {
                lane.begin()
                state = "obsolete configuration"
                currentJob.cancel()
                true
            })
            assertEquals("current", state)
            assertFalse(currentJob.isCancelled)
            assertTrue(lane.owns(generation))
            currentJob.cancel()
        }
    }

    @Test
    fun pluginSettingsOpaqueRevisionChangesOnlyAfterActualChangedSave() {
        val revisions = PluginSettingsSearchRevision()
        var saved: String? = "synthetic-private-old"
        var writes = 0
        fun save(payload: String) = revisions.saveIfChanged({ saved }, payload) { writes++; saved = payload }
        val original = revisions.current
        save("synthetic-private-old")
        assertTrue(revisions.current === original)
        assertEquals(0, writes)
        save("synthetic-private-new")
        val edited = revisions.current
        assertFalse(edited === original)
        assertEquals(1, writes)
        save("synthetic-private-new")
        assertTrue(revisions.current === edited)
        assertEquals(1, writes)
        revisions.saveIfChanged({ saved }, "failed") { writes++ } // unsuccessful store
        assertTrue(revisions.current === edited)
        assertNotEquals(config.copy(pluginSettingsToken = original), config.copy(pluginSettingsToken = edited))
    }

    @Test
    fun queuedLaunchActionsCannotUseRetiredEntryOrSameIndexReplacement() {
        val lease = assertNotNull(profiles.capture(1))
        val expectedAccount = account
        val expectedRow = row
        val metadataOwner = MetadataAccessOwner(Triple(lease, expectedAccount, expectedRow)) { action ->
            profiles.runIfCurrent(lease) {
                if (account != expectedAccount || row != expectedRow) false
                else { action(); true }
            } == true
        }
        var entry = Any()
        val original = entry
        val route = StreamRouteLaunchAuthority(metadataOwner) { entry === original }
        assertTrue(route.isCurrent())
        entry = Any()
        assertFalse(route.isCurrent())
        entry = original
        val disposed = StreamRouteLaunchAuthority(metadataOwner) { entry === original }
        disposed.retire()
        assertFalse(disposed.isCurrent())
        val queued = StreamRouteLaunchAuthority(metadataOwner) { entry === original }
        val replacement = profiles.beginSelection(1) {}
        account = "account-b"
        row = "row-b"
        check(profiles.finishSelection(replacement))
        assertFalse(queued.isCurrent())
    }

    @Test
    fun sameTitleForceRefreshCannotAdmitPreviousPreparedAutomaticSource() {
        val owner = capture()
        val key = LocalStreamRequestKey(owner.key, query(), false, configuration = config)
        val token = Any()
        val sameTitleToken = "same-ui-title"
        val stream = StreamItem(url = "https://example.test/stream", addonName = "Server", addonId = "server:test")
        val state = StreamsUiState(requestToken = sameTitleToken, autoPlayStream = stream)
        val witness = StreamSearchAttempt(token, key, owner, sameTitleToken, stream)
        assertTrue(witness.matches(token, key, owner, state))
        assertFalse(witness.matches(Any(), key, owner, state.copy()))
        assertFalse(witness.matches(token, key.copy(), owner, state))
        assertFalse(witness.matches(token, key, capture(), state))
        assertFalse(witness.matches(token, key, owner, state.copy(autoPlayStream = stream.copy(url = "https://example.test/other"))))
    }
}
