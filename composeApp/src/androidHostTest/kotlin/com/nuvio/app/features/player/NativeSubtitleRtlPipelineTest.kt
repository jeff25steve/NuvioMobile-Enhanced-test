@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.app.Application
import android.graphics.RectF
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.text.TextOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NativeSubtitleRtlPipelineTest {

    private companion object {
        const val RLE = '\u202B'
        const val RLM = '\u200F'
        const val PDF = '\u202C'

        const val BODY = "- نحن نتحدث بالعربية"

        fun wrapped(value: String): String = "$RLE$RLM$value$PDF"
    }

    private class RecordingTextOutput : TextOutput {
        var lastGroup: CueGroup? = null
            private set

        override fun onCues(cueGroup: CueGroup) {
            lastGroup = cueGroup
        }

        @Deprecated("Uses the deprecated Media3 callback for text outputs.")
        override fun onCues(cues: List<Cue>) {
            lastGroup = CueGroup(cues, 0L)
        }
    }

    @Test
    fun nativeTextOutputRunsRtlFixBeforeSubtitlePainterAndKeepsSpans() {
        val italic = StyleSpan(Typeface.ITALIC)
        val source = SpannableStringBuilder(BODY).apply {
            setSpan(italic, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val session = PlayerSubtitleRtlFix.newSession()
        val recordingOutput = RecordingTextOutput()
        val output = CueNormalizingTextOutput(
            delegate = recordingOutput,
            shouldNormalizeCuePositionProvider = { false },
            shouldStripSdhProvider = { false },
            fixRtlCueText = session::fixCue,
            presentCues = { cues -> cues },
            videoBoundsFractionProvider = { RectF(0f, 0f, 1f, 1f) },
        )

        output.onCues(CueGroup(listOf(Cue.Builder().setText(source).build()), 0L))

        val normalizedText = requireNotNull(recordingOutput.lastGroup).cues.single().text
        assertTrue("native cue should retain its spans", normalizedText is Spanned)
        assertEquals(wrapped(BODY), normalizedText.toString())

        val normalizedSpanned = normalizedText as Spanned
        val normalizedItalic = normalizedSpanned.getSpans(0, normalizedText.length, StyleSpan::class.java).single()
        assertEquals(BODY, normalizedSpanned.subSequence(
            normalizedSpanned.getSpanStart(normalizedItalic),
            normalizedSpanned.getSpanEnd(normalizedItalic),
        ).toString())

        // SubtitlePainter in Media3 1.11.1 calls this exact package-private utility for RTL text.
        val bidiUtils = Class.forName("androidx.media3.ui.BidiUtils")
        val wrapText = bidiUtils.getDeclaredMethod("wrapText", CharSequence::class.java).apply {
            isAccessible = true
        }
        val subtitlePainterText = wrapText.invoke(null, normalizedText) as CharSequence

        assertTrue(subtitlePainterText.toString().contains(wrapped(BODY)))
        assertTrue("Media3 must retain the original styled range", subtitlePainterText is Spanned)
        val media3Spanned = subtitlePainterText as Spanned
        val media3Italic = media3Spanned.getSpans(0, subtitlePainterText.length, StyleSpan::class.java).single()
        val media3Start = media3Spanned.getSpanStart(media3Italic)
        val media3End = media3Spanned.getSpanEnd(media3Italic)
        assertTrue(media3Start >= 0)
        assertTrue(media3End <= subtitlePainterText.length)
        assertEquals(BODY, subtitlePainterText.subSequence(media3Start, media3End).toString())
    }

    @Test
    fun nativeTextOutputPreservesSpansWhenSystemLocaleIsRtl() {
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar"))
            val italic = StyleSpan(Typeface.ITALIC)
            val source = SpannableStringBuilder(BODY).apply {
                setSpan(italic, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val recordingOutput = RecordingTextOutput()
            val output = CueNormalizingTextOutput(
                delegate = recordingOutput,
                shouldNormalizeCuePositionProvider = { false },
                shouldStripSdhProvider = { false },
                fixRtlCueText = PlayerSubtitleRtlFix.newSession()::fixCue,
                presentCues = { cues -> cues },
                videoBoundsFractionProvider = { RectF(0f, 0f, 1f, 1f) },
            )

            output.onCues(CueGroup(listOf(Cue.Builder().setText(source).build()), 0L))

            val normalizedText = requireNotNull(recordingOutput.lastGroup).cues.single().text
            assertTrue("native cue should retain its spans", normalizedText is Spanned)
            val bidiUtils = Class.forName("androidx.media3.ui.BidiUtils")
            val wrapText = bidiUtils.getDeclaredMethod("wrapText", CharSequence::class.java).apply {
                isAccessible = true
            }
            val subtitlePainterText = wrapText.invoke(null, normalizedText) as CharSequence

            assertTrue(subtitlePainterText is Spanned)
            val media3Spanned = subtitlePainterText as Spanned
            val media3Italic = media3Spanned.getSpans(0, subtitlePainterText.length, StyleSpan::class.java).single()
            val start = media3Spanned.getSpanStart(media3Italic)
            val end = media3Spanned.getSpanEnd(media3Italic)
            assertEquals(
                "Media3 1.11.1 must preserve the styled RTL text with an RTL system locale",
                BODY,
                subtitlePainterText.subSequence(start, end).toString(),
            )
        } finally {
            Locale.setDefault(previousLocale)
        }
    }

}
