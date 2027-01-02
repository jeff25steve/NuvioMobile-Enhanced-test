package com.nuvio.app.core.build

import com.nuvio.app.core.network.SupabaseConfig
import com.nuvio.app.core.diagnostics.SentryConfig
import com.nuvio.app.features.tmdb.TmdbConfig
import com.nuvio.app.features.trakt.TraktConfig
import com.nuvio.app.features.simkl.SimklConfig
import com.nuvio.app.features.mdblist.MdbListConfig
import com.nuvio.app.features.player.skip.IntroDbConfig
import com.nuvio.app.features.details.ImdbEpisodeRatingsConfig
import com.nuvio.app.features.debrid.PremiumizeConfig
import com.nuvio.app.features.settings.CommunityConfig
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertTrue

class RuntimeConfigAbiHostTest {
    @Test
    fun syntheticHostExecutesAllTwentyExactRuntimeGettersWithoutCompileOnlyStub() {
        // Never evaluate real account configuration as a test assertion value.
        assumeTrue(System.getProperty("nuvio.test.runtimeConfigPhase") == "host-synthetic")
        val actual = listOf(
            SupabaseConfig.URL, SupabaseConfig.ANON_KEY, SupabaseConfig.FALLBACK_URL,
            SentryConfig.DSN, TmdbConfig.API_KEY,
            TraktConfig.CLIENT_ID, TraktConfig.REDIRECT_URI,
            SimklConfig.CLIENT_ID, SimklConfig.REDIRECT_URI, SimklConfig.APP_NAME,
            MdbListConfig.CLIENT_ID, IntroDbConfig.URL,
            ImdbEpisodeRatingsConfig.IMDB_RATINGS_API_BASE_URL,
            ImdbEpisodeRatingsConfig.IMDB_TAPFRAME_API_BASE_URL,
            ImdbEpisodeRatingsConfig.OMDB_API_KEY, PremiumizeConfig.CLIENT_ID,
            CommunityConfig.CONTRIBUTIONS_URL, CommunityConfig.SUPPORTERS_WALL_URL,
            CommunityConfig.DONATIONS_BASE_URL, CommunityConfig.DONATIONS_DONATE_URL,
        )
        val expected = listOf(
            "https://host-validation.example.invalid", "synthetic-host-publishable-key", "",
            "", "synthetic-host-bundled-key", "", "nuvio://auth/trakt", "", "nuvio://auth/simkl", "nuvio",
            "", "", "", "", "", "",
            "https://host-validation.example.invalid/contributors",
            "https://host-validation.example.invalid/supporters", "", "",
        )
        assertTrue(actual.size == 20 && actual == expected, "Synthetic runtime ABI getter values differ")
    }
}
