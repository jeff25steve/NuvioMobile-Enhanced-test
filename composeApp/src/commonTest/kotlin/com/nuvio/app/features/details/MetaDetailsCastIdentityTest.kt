package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MetaDetailsCastIdentityTest {
    private fun details(fields: String) = MetaDetailsParser.parse(
        """{"meta":{"id":"fixture","type":"movie","name":"Fixture",$fields}}""",
    )

    @Test
    fun distinctTypedCastIdentitiesWithSameNameRemainSeparateAndClickable() {
        val result = details(
            """ "app_extras":{"cast":[
                    {"name":"Alex","tmdbId":101},
                    {"name":"Different actor","tmdbId":303,"character":"Other"},
                    {"name":" alex ","tmdbId":202,"character":"Second","photo":"https://example.test/202.jpg"}
                ]},
                "cast":[{"name":"Alex","character":"Unproven","photo":"https://example.test/ambiguous.jpg"}],
                "links":[{"name":"Alex","category":"Cast","url":"stremio://search?search=Alex"}],
                "credits":{"cast":[
                    {"name":"alex","tmdb_id":101,"character":"First","photo":"https://example.test/101.jpg"},
                    {"name":"Alex","tmdbId":202,"character":"Later","photo":"https://example.test/later.jpg"}
                ]}""",
        )

        assertEquals(listOf(101, 303, 202), result.cast.map { it.tmdbId })
        assertEquals(listOf("Alex", "Different actor", "alex"), result.cast.map { it.name })
        assertEquals(listOf("First", "Other", "Second"), result.cast.map { it.role })
        assertEquals(listOf("https://example.test/101.jpg", null, "https://example.test/202.jpg"),
            result.cast.map { it.photo })
    }

    @Test
    fun untypedCreditCannotFillEitherAmbiguousTypedPerson() {
        val result = details(
            """ "app_extras":{"cast":[
                    {"name":"Alex","character":"Unproven","photo":"https://example.test/unknown.jpg"},
                    {"name":"Alex","tmdbId":101},
                    {"name":"Alex","tmdbId":202}
                ]}""",
        )
        assertEquals(listOf(101, 202), result.cast.map { it.tmdbId })
        assertEquals(2, result.cast.size)
        result.cast.forEach { person ->
            assertNull(person.role)
            assertNull(person.photo)
        }
    }

    @Test
    fun uniqueTypedIdentityStillFillsMissingFieldsFromExistingNameOnlyCredit() {
        val result = details(
            """ "app_extras":{"cast":[{"name":"Alex","character":"First"}]},
                "cast":["Alex"],
                "credits":{"cast":[{"name":"alex","tmdbId":101,"photo":"https://example.test/101.jpg"}]}""",
        )
        assertEquals(listOf(MetaPerson("Alex", role = "First", photo = "https://example.test/101.jpg", tmdbId = 101)),
            result.cast)
    }
}
