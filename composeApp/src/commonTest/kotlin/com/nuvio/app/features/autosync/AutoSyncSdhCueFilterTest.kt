package com.nuvio.app.features.autosync

import com.nuvio.app.features.player.SubtitleSyncCue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AutoSyncSdhCueFilterTest {
    @Test
    fun filtersPureSdhCuesButPreservesDialogueAndOriginalObjects() {
        val dialogue = (0 until 20).map { cue("Dialogue line $it", it) }
        val sdh = (0 until 10).map { cue(if (it % 2 == 0) "[door slams]" else "(sighs)", 20 + it) }
        val input = dialogue + sdh

        val filtered = AutoSyncSdhCueFilter.dialogueCues(input)

        assertEquals(dialogue, filtered)
        assertTrue(filtered.indices.all { filtered[it] === dialogue[it] })
    }

    @Test
    fun doesNotFilterWhenTooFewSdhCuesOrTooLittleDialogueRemains() {
        val dialogue = (0 until 20).map { cue("Dialogue $it", it) }
        val nineSdh = dialogue + (0 until 9).map { cue("[door slams]", 20 + it) }
        val nineteenDialogue = (0 until 19).map { cue("Dialogue $it", it) } +
            (0 until 10).map { cue("[door slams]", 19 + it) }

        assertSame(nineSdh, AutoSyncSdhCueFilter.dialogueCues(nineSdh))
        assertSame(nineteenDialogue, AutoSyncSdhCueFilter.dialogueCues(nineteenDialogue))
    }

    @Test
    fun preservesMixedDialogueEvenWhenItContainsSdhAnnotations() {
        assertFalse(AutoSyncSdhCueFilter.isPureSdhCueText("(whispering) Come here."))
        assertFalse(AutoSyncSdhCueFilter.isPureSdhCueText("[sighs] I can't believe it."))
        assertFalse(AutoSyncSdhCueFilter.isPureSdhCueText("[door slams]\nGet down!"))
    }

    @Test
    fun recognizesBracketedParentheticalMusicAndSpeakerDashCues() {
        listOf(
            "[door slams]",
            "(sighs)",
            "- [groans]",
            "— (sighs)",
            "♪ music ♪",
            "♫ ♪",
        ).forEach { assertTrue(AutoSyncSdhCueFilter.isPureSdhCueText(it), it) }
    }

    @Test
    fun leavesSubtitlesWithoutEnoughSdhContentUntouched() {
        val dialogue = (0 until 25).map { cue("Normal dialogue $it", it) }
        assertSame(dialogue, AutoSyncSdhCueFilter.dialogueCues(dialogue))
    }

    private fun cue(text: String, index: Int) = SubtitleSyncCue(
        startTimeMs = index * 1_000L,
        endTimeMs = index * 1_000L + 700L,
        text = text,
    )
}
