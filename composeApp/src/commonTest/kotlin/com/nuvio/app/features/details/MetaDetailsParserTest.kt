package com.nuvio.app.features.details

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetaDetailsParserCommonTest {

    @Test
    fun `genre links are a fallback after existing details genre representations`() {
        val links = """[{"category":"Genres","name":"Action","url":"stremio:///discover/action"},
            {"category":"Genres","name":" action ","url":"stremio:///discover/action"},
            {"category":"Genres","name":"Thriller","url":"stremio:///discover/thriller"},
            {"category":"Actors","name":"Actor","url":"stremio:///discover/actor"},
            {"category":"Genres","name":"Ignore","url":false}]"""
        fun parse(fields: String = "") = MetaDetailsParser.parse(
            """{"id":"one","type":"movie","name":"One","links":$links$fields}""",
        ).genres
        assertEquals(listOf("Drama"), parse(""","genres":["Drama"],"genre":"Comedy""""))
        assertEquals(listOf("Comedy", "Fantasy"), parse(""","genres":[],"genre":"Comedy, Fantasy""""))
        assertEquals(listOf("Action", "Thriller"), parse())
    }
    @Test
    fun `episode ratings use the same finite ten-point range for strings and numbers`() {
        val cases = listOf(
            """" 7.5 """" to 7.5,
            "7.5" to 7.5,
            """"10"""" to 10.0,
            "10" to 10.0,
            """"0.1"""" to 0.1,
            "0.1" to 0.1,
            """"11"""" to null,
            "11" to null,
            """"Infinity"""" to null,
            """"1e309"""" to null,
            "1e309" to null,
            """"NaN"""" to null,
            """"0"""" to null,
            "0" to null,
            """"-2"""" to null,
            "-2" to null,
            "true" to null,
            "null" to null,
        )
        val episodes = cases.mapIndexed { index, (rating, _) ->
            """{"id":"ep-$index","title":"Episode $index","season":1,"episode":${index + 1},"rating":$rating}"""
        }.joinToString(",")
        val result = MetaDetailsParser.parse(
            """{"id":"synthetic","type":"series","name":"Synthetic","videos":[$episodes]}""",
        )
        assertEquals(cases.mapIndexed { index, _ -> "ep-$index" }, result.videos.map { it.id })
        assertEquals(cases.map { it.second }, result.videos.map { it.rating })
    }

    @Test
    fun structuredCrewUsesExactJobsAndKeepsExplicitNamesFirst() {
        val result = MetaDetailsParser.parse(
            """{"id":"tt4154796","type":"movie","name":"Avengers: Endgame",
                "director":[{"name":"Anthony Russo"}],"directors":["Joe Russo"],
                "writers":[{"name":"Christopher Markus"}],
                "credits":{"crew":[
                    {"name":"Joe Russo","job":"Director"},
                    {"name":"Stephen McFeely","job":"Screenplay"},
                    {"name":"Assistant","job":"Assistant Director"},
                    {"name":"Other","department":"Writing"},
                    {"name":false,"job":"Writer"},null]}}"""
        )
        assertEquals(listOf("Anthony Russo", "Joe Russo"), result.director)
        assertEquals(listOf("Christopher Markus", "Stephen McFeely"), result.writer)
    }

    @Test
    fun nestedCastFillsMissingRolesAndExplicitIdentifiersOnly() {
        val result = MetaDetailsParser.parse(
            """{"id":"tt5753856","type":"series","name":"Dark",
                "cast":["Louis Hofmann"],"app_extras":{"cast":[{"name":"Lisa Vicari","role":"Martha"}]},
                "credits":{"cast":[
                    {"name":"Louis Hofmann","character":"Jonas","tmdb_id":123},
                    {"name":"Lisa Vicari","id":45,"character":"Other","profile_path":"/unsafe.jpg"},
                    {"name":"Unknown","tmdb_id":-2,"profile_path":"javascript:alert(1)"}]},
                "production_companies":[{"name":"Studio","id":3,"tmdb_id":99}] }"""
        )
        assertEquals(listOf("Lisa Vicari", "Louis Hofmann", "Unknown"), result.cast.map { it.name })
        assertEquals(listOf("Martha", "Jonas", null), result.cast.map { it.role })
        assertEquals(listOf(null, 123, null), result.cast.map { it.tmdbId })
        assertTrue(result.cast.all { it.photo == null })
        assertEquals(99, result.productionCompanies.single().tmdbId)
    }

    @Test
    fun `parse preserves addon cast IDs through duplicate entries`() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id": "tt36586020",
                "type": "movie",
                "name": "Other Mommy",
                "cast": ["Jessica Chastain", "Glenn Close"],
                "app_extras": {
                  "cast": [
                    {"name":"Jessica Chastain","character":"Mom"},
                    {"name":"jessica chastain","tmdbId":83002},
                    {"name":"Glenn Close","tmdbId":"515"},
                    {"name":"No ID","tmdbId":{"unexpected":7}},
                    {"name":"Invalid ID","tmdbId":0}
                  ]
                }
              }
            }
            """.trimIndent(),
        )

        assertEquals(listOf(83002, 515, null, null), result.cast.map { it.tmdbId })
        assertEquals("Jessica Chastain", result.cast.first().name)
        assertEquals("Mom", result.cast.first().role)
    }


    @Test
    fun `an episode's IMDb id and numbering are read in any form without failing the meta`() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id": "kitsu:1",
                "type": "series",
                "name": "Show",
                "videos": [
                  { "id": "kitsu:1:1", "title": "1", "season": 1, "episode": 1, "imdb_id": "tt123", "imdbSeason": 2, "imdbEpisode": 1 },
                  { "id": "kitsu:1:2", "title": "2", "season": 1, "episode": 2, "imdb_id": " tt123 ", "imdbSeason": "2", "imdbEpisode": "2" },
                  { "id": "kitsu:1:3", "title": "3", "season": 1, "episode": 3, "imdb_id": 123, "imdbSeason": {"n": 2}, "imdbEpisode": 2.5 },
                  { "id": "kitsu:1:4", "title": "4", "season": 1, "episode": 4, "imdb_id": "nm123", "imdbSeason": "S2", "imdbEpisode": -1 },
                  { "id": "kitsu:1:5", "title": "5", "season": 1, "episode": 5 }
                ]
              }
            }
            """.trimIndent()
        )

        assertEquals(listOf("tt123", "tt123", null, null, null), result.videos.map { it.imdbId })
        assertEquals(listOf(2, 2, null, null, null), result.videos.map { it.imdbSeason })
        assertEquals(listOf(1, 2, null, null, null), result.videos.map { it.imdbEpisode })
    }

    @Test
    fun `parse rejects null meta object without json object cast crash`() {
        assertFailsWith<IllegalStateException> {
            MetaDetailsParser.parse("""{"meta":null}""")
        }
    }

    @Test
    fun `parse accepts bare meta object response`() {
        val result = MetaDetailsParser.parse(
            """
            {
              "id": "mal:62516",
              "type": "series",
              "name": "The Fragrant Flower Blooms with Dignity"
            }
            """.trimIndent(),
        )

        assertEquals("mal:62516", result.id)
        assertEquals("series", result.type)
        assertEquals("The Fragrant Flower Blooms with Dignity", result.name)
    }

    @Test
    fun `parse preserves explicit video availability`() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id": "mal:52991",
                "type": "series",
                "name": "Show",
                "videos": [
                  {
                    "id": "show:3:1",
                    "title": "Episode 1",
                    "season": 3,
                    "episode": 1,
                    "released": null,
                    "available": false
                  },
                  {
                    "id": "show:1:1",
                    "title": "Episode 1",
                    "season": 1,
                    "episode": 1
                  }
                ]
              }
            }
            """.trimIndent(),
        )

        assertFalse(result.videos[0].available)
        assertTrue(result.videos[1].available)
    }

    @Test
    fun `parse converts addon episode runtimes to minutes`() {
        val runtimes = listOf(
            JsonPrimitive(45) to 45,
            JsonPrimitive("45") to 45,
            JsonPrimitive(" 45 min ") to 45,
            JsonPrimitive("45 minutes") to 45,
            JsonPrimitive("2h 5m") to 125,
            JsonPrimitive("1 hr 30 min") to 90,
            JsonPrimitive("1 hour 30 minutes") to 90,
            JsonPrimitive("2 HOURS") to 120,
            JsonPrimitive("1:30") to 90,
        )

        runtimes.forEach { (runtime, expected) ->
            assertEquals(expected, parseEpisode(runtime).runtime, "Runtime: $runtime")
        }
    }

    @Test
    fun `parse keeps episodes with missing or invalid runtimes`() {
        val runtimes = listOf(
            null,
            JsonNull,
            JsonPrimitive(""),
            JsonPrimitive(" "),
            JsonPrimitive("unknown"),
            JsonPrimitive(true),
            JsonObject(emptyMap()),
            JsonArray(emptyList()),
        )

        runtimes.forEach { runtime ->
            val video = parseEpisode(runtime)

            assertEquals("show:1:1", video.id)
            assertNull(video.runtime, "Runtime: $runtime")
        }
    }

    @Test
    fun `parse reads defaultVideoId from behavior hints`() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id": "show",
                "type": "series",
                "name": "Show",
                "behaviorHints": {
                  "defaultVideoId": "show:1:2"
                }
              }
            }
            """.trimIndent(),
        )

        assertEquals("show:1:2", result.defaultVideoId)
    }

    @Test
    fun `parse reads AIOMetadata season posters from app extras`() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id": "show",
                "type": "series",
                "name": "Show",
                "app_extras": {
                  "seasonPosters": [
                    "https://example.com/season-1.jpg",
                    null,
                    "https://example.com/season-3.jpg"
                  ]
                }
              }
            }
            """.trimIndent(),
        )

        assertEquals(
            mapOf(
                1 to "https://example.com/season-1.jpg",
                3 to "https://example.com/season-3.jpg",
            ),
            result.seasonPosters,
        )
    }

    @Test
    fun `parse maps AIOMetadata specials poster to season zero`() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id": "show",
                "type": "series",
                "name": "Show",
                "app_extras": {
                  "seasonPosters": [
                    "https://example.com/specials.jpg",
                    "https://example.com/season-1.jpg"
                  ]
                },
                "videos": [
                  {
                    "id": "show:0:1",
                    "title": "Special 1",
                    "season": 0,
                    "episode": 1
                  },
                  {
                    "id": "show:1:1",
                    "title": "Episode 1",
                    "season": 1,
                    "episode": 1
                  }
                ]
              }
            }
            """.trimIndent(),
        )

        assertEquals(
            mapOf(
                0 to "https://example.com/specials.jpg",
                1 to "https://example.com/season-1.jpg",
            ),
            result.seasonPosters,
        )
    }

    @Test
    fun `parse keeps season one mapping when specials poster is omitted`() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id": "show",
                "type": "series",
                "name": "Show",
                "app_extras": {
                  "seasonPosters": [
                    "https://example.com/season-1.jpg"
                  ]
                },
                "videos": [
                  {
                    "id": "show:0:1",
                    "title": "Special 1",
                    "season": 0,
                    "episode": 1
                  },
                  {
                    "id": "show:1:1",
                    "title": "Episode 1",
                    "season": 1,
                    "episode": 1
                  }
                ]
              }
            }
            """.trimIndent(),
        )

        assertEquals(
            mapOf(1 to "https://example.com/season-1.jpg"),
            result.seasonPosters,
        )
    }

    @Test
    fun `parse reads localized AIOMetadata certification`() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id": "show",
                "type": "series",
                "name": "Show",
                "app_extras": {
                  "certificationLocal": " 16 ",
                  "certification": "TV-MA"
                }
              }
            }
            """.trimIndent(),
        )

        assertEquals("16", result.ageRating)
    }

    @Test
    fun `parse falls back to AIOMetadata default certification`() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id": "movie",
                "type": "movie",
                "name": "Movie",
                "app_extras": {
                  "certificationLocal": " ",
                  "certification": "PG-13"
                }
              }
            }
            """.trimIndent(),
        )

        assertEquals("PG-13", result.ageRating)
    }

    @Test
    fun `parse falls back to landscape poster when background is missing`() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id": "tt1",
                "type": "movie",
                "name": "Movie",
                "landscapePoster": "https://img/landscape.jpg"
              }
            }
            """.trimIndent(),
        )

        assertEquals("https://img/landscape.jpg", result.background)
    }

    @Test
    fun `parse ignores malformed optional JSON values without throwing`() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id": "tt1",
                "type": "movie",
                "name": "Movie",
                "description": {"unexpected": "object"},
                "genres": ["Drama", null, {"name": "ignored"}, ["nested"], 42, true],
                "cast": [
                  {"name": "Lead Actor", "character": "Lead"},
                  null,
                  {"character": "Missing name"}
                ],
                "videos": [
                  {
                    "id": "show:1:1",
                    "title": "Episode 1",
                    "season": {"number": 1},
                    "episode": ["one"],
                    "available": {"value": false}
                  }
                ]
              }
            }
            """.trimIndent(),
        )

        assertNull(result.description)
        assertEquals(listOf("Drama"), result.genres)
        assertEquals(listOf("Lead Actor"), result.cast.map { it.name })
        assertNull(result.videos.single().season)
        assertNull(result.videos.single().episode)
        assertTrue(result.videos.single().available)
    }

    @Test
    fun `parse rejects non-string required metadata fields without a cast exception`() {
        assertFailsWith<IllegalStateException> {
            MetaDetailsParser.parse(
                """{"meta":{"id":{"invalid":true},"type":"movie","name":"Movie"}}""",
            )
        }
    }

    @Test
    fun `parse reads direct HTTP trailer URLs from both trailer fields and rejects unsafe schemes`() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id": "tt1234567", "type": "movie", "name": "Movie",
                "trailers": [
                  {"url":"https://cdn.example.com/trailer.mp4","title":"Direct MP4","thumbnail":"https://cdn.example.com/trailer.jpg"},
                  {"url":"file:///data/local.mp4","title":"Local file"},
                  {"url":"javascript:alert(1)","title":"Script"}
                ],
                "trailerStreams": [
                  {"url":"https://cdn.example.com/trailer.m3u8","title":"Direct HLS","thumbnail":"https://cdn.example.com/hls.jpg"},
                  {"url":"magnet:?xt=urn:btih:abc","title":"Torrent"},
                  {"url":"content://com.example.provider/trailer","title":"Content URI"},
                  {"url":"https://www.youtube.com/watch?v=abc","title":"YouTube page"}
                ]
              }
            }
            """.trimIndent(),
        )
        val direct = result.trailers.filter { it.url != null }
        assertEquals(
            setOf("https://cdn.example.com/trailer.mp4", "https://cdn.example.com/trailer.m3u8"),
            direct.mapNotNull { it.url }.toSet(),
        )
        assertEquals("Direct MP4", direct.first { it.url?.endsWith(".mp4") == true }.name)
        assertEquals("https://cdn.example.com/trailer.jpg", direct.first { it.url?.endsWith(".mp4") == true }.thumbnail)
    }

    @Test
    fun `parse names a legacy trailer from its matching trailer stream`() {
        val result = MetaDetailsParser.parse(
            """
            {
              "meta": {
                "id":"tt1","type":"movie","name":"Movie",
                "trailers":[
                  {"source":"aaaaaaaaaaa","type":"Trailer"},
                  {"source":"bbbbbbbbbbb","type":"Trailer","name":"Own name"}
                ],
                "trailerStreams":[
                  {"title":"The Matrix","ytId":"aaaaaaaaaaa"},
                  {"title":"Stream name","ytId":"bbbbbbbbbbb"}
                ]
              }
            }
            """.trimIndent(),
        )
        assertEquals(listOf("The Matrix", "Own name"), result.trailers.map { it.name })
    }

    private fun parseEpisode(runtime: JsonElement?): MetaVideo {
        val payload = buildJsonObject {
            put("id", "show")
            put("type", "series")
            put("name", "Show")
            put("videos", buildJsonArray {
                add(buildJsonObject {
                    put("id", "show:1:1")
                    put("title", "Episode 1")
                    if (runtime != null) put("runtime", runtime)
                })
            })
        }
        return MetaDetailsParser.parse(payload.toString()).videos.single()
    }
}
