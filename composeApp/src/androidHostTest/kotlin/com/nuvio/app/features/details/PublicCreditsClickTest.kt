package com.nuvio.app.features.details

import android.app.Application
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.features.details.components.DetailCastSection
import com.nuvio.app.features.details.components.DetailProductionSection
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PublicCreditsClickTest {
    @get:Rule val compose = createComposeRule()

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Test fun creditCardsDispatchWithoutTmdbIds() {
        val actor = MetaPerson("Aaron Paul", mazeId = 15)
        val meta = MetaDetails("tt0903747", "series", "Breaking Bad", cast = listOf(actor),
            productionCompanies = listOf(MetaCompany("Sony Pictures Television")),
            networks = listOf(MetaCompany("AMC")))
        val clicks = mutableListOf<String>()
        compose.setContent {
            Column {
                DetailCastSection(meta.cast, showHeader = false, onCastClick = { person, _ -> clicks.add(person.name) })
                DetailProductionSection(meta, showHeader = false, onCompanyClick = { company, kind ->
                    clicks.add("$kind:${company.name}")
                })
            }
        }
        compose.onNodeWithText(actor.name).performClick()
        compose.onNodeWithText("Sony Pictures Television").performClick()
        compose.onNodeWithText("AMC").performClick()
        compose.runOnIdle {
            assertEquals(listOf(actor.name, "company:Sony Pictures Television", "network:AMC"), clicks)
        }
    }
}
