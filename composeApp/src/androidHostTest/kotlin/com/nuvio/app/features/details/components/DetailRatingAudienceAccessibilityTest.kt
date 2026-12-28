package com.nuvio.app.features.details.components

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_AUDIENCE
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DetailRatingAudienceAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp")
    fun audienceIconUsesCurrentEnglishCompositionResources() {
        verify("Audience Score")
    }

    @Test
    @Config(qualifiers = "es-rES-w390dp-h844dp")
    fun audienceIconUsesCurrentSpanishCompositionResources() {
        verify("Puntuación del público")
    }

    private fun verify(description: String) {
        compose.setContent {
            MaterialTheme {
                RatingsRow(listOf(MetaExternalRating(PROVIDER_AUDIENCE, 84.0)))
            }
        }
        compose.onNodeWithContentDescription(description).assertIsDisplayed()
        compose.onNodeWithText("84%").assertIsDisplayed()
    }
}
