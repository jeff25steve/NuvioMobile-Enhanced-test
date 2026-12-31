package com.nuvio.app.features.home

import kotlin.test.Test
import kotlin.test.assertEquals

class HomeCatalogParserTest {

    @Test
    fun `canonical genres win and undocumented aliases do not change catalog metadata`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            """
            {"metas":[
              {"id":"one","type":"movie","name":"One","genres":["Drama"],"genre":["Comedy"],"year":"2099",
               "links":[{"category":"Genres","name":"Action","url":"stremio:///discover/action"}]},
              {"id":"two","type":"movie","name":"Two","genre":["Comedy"],"year":"2099"}
            ]}
            """.trimIndent(),
        )
        assertEquals(listOf("Drama"), result.items[0].genres)
        assertEquals(emptyList(), result.items[1].genres)
        assertEquals(null, result.items[0].releaseInfo)
        assertEquals(null, result.items[1].releaseInfo)
    }

    @Test
    fun `genre links supply existing catalog facts without admitting malformed names or unrelated links`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            """
            {"metas":[{"id":"one","type":"movie","name":"One","genres":[],
                "links":[
                  {"category":" Genres ","name":" Action ","url":"stremio:///discover/action"},
                  {"category":"gEnReS","name":"action","url":"stremio:///discover/action"},
                  {"category":"Genres","name":"Thriller","url":"stremio:///discover/thriller"},
                  {"category":"Actors","name":"Actor","url":"stremio:///discover/actor"},
                  {"category":"Genre","name":"Wrong category","url":"stremio:///discover/genre"},
                  {"category":"Related Genres","name":"Wrong category","url":"stremio:///discover/genre"},
                  {"category":"Genres","name":18,"url":"stremio:///discover/invalid"},
                  {"category":42,"name":"Wrong type","url":"stremio:///discover/invalid"},
                  {"category":"Genres","name":"Blank URL","url":" "},
                  {"category":"Genres","name":"Missing URL"},
                  {"category":"Genres","name":"Nonstring URL","url":false},
                  {"category":"Genres","name":" " ,"url":"stremio:///discover/invalid"},
                  {"category":"Genres","name":"bad\u202Ename","url":"stremio:///discover/invalid"},
                  {"category":"Genres","name":"bad\nname","url":"stremio:///discover/invalid"},
                  null,17,["Genres"]
                ]}]}
            """.trimIndent(),
        )
        assertEquals(listOf("Action", "Thriller"), result.items.single().genres)
    }

    @Test
    fun `genre links have bounded names output and scan`() {
        fun link(name: String, category: String = "Genres") =
            """{"category":"$category","name":"$name","url":"stremio:///discover/genre"}"""
        val valid = (1..17).map { link("Genre $it") }
        val overflow = List(128) { link("Other", "Actors") } + link("Beyond scan")
        val result = HomeCatalogParser.parseCatalogResponse(
            """
            {"metas":[
              {"id":"one","type":"movie","name":"One","links":[${(listOf(link("x".repeat(161))) + valid).joinToString(",")}]},
              {"id":"two","type":"movie","name":"Two","links":[${overflow.joinToString(",")}]}
            ]}
            """.trimIndent(),
        )
        assertEquals((1..16).map { "Genre $it" }, result.items[0].genres)
        assertEquals(emptyList(), result.items[1].genres)
    }

    @Test
    fun `parse catalog response de-duplicates repeated metas but preserves raw count`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            """
            {
              "metas": [
                { "id": "mal:62516", "type": "series", "name": "A" },
                { "id": "mal:62516", "type": "series", "name": "A duplicate" },
                { "id": "mal:1", "type": "movie", "name": "B" }
              ]
            }
            """.trimIndent(),
        )

        assertEquals(3, result.rawItemCount)
        assertEquals(
            listOf("series:mal:62516", "movie:mal:1"),
            result.items.map { it.stableKey() },
        )
        assertEquals("A", result.items.first().name)
    }

    @Test
    fun `parse catalog response respects max item cap without losing raw count`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            payload = """
                {
                  "metas": [
                    { "id": "tt1", "type": "movie", "name": "One" },
                    { "id": "tt1", "type": "movie", "name": "One duplicate" },
                    { "id": "tt2", "type": "movie", "name": "Two" },
                    { "id": "tt3", "type": "movie", "name": "Three" }
                  ]
                }
            """.trimIndent(),
            maxItems = 2,
        )

        assertEquals(4, result.rawItemCount)
        assertEquals(
            listOf("movie:tt1", "movie:tt2"),
            result.items.map { it.stableKey() },
        )
    }

    @Test
    fun `duplicate rich rows cannot invalidate the first accepted entry`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            payload = """
                {
                  "metas": [
                    { "id": "same", "type": "series", "name": "" },
                    { "id": "same", "type": "series", "name": "First", "genres": ["Drama", {"ignored": true}] },
                    { "id": "same", "type": "series", "name": "Duplicate", "genres": [{"bad": true}] },
                    { "id": "same", "type": "series", "name": "Later valid duplicate", "genres": ["Comedy"] },
                    { "id": "same", "type": "movie", "name": "Movie" }
                  ]
                }
            """.trimIndent(),
            maxItems = 2,
        )

        assertEquals(5, result.rawItemCount)
        assertEquals(listOf("series:same", "movie:same"), result.items.map { it.stableKey() })
        assertEquals("First", result.items.first().name)
        assertEquals(listOf("Drama"), result.items.first().genres)
    }

    @Test
    fun `malformed optional genre elements do not discard an otherwise valid catalog`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            payload = """
                {"metas": [
                  {"id": "one", "type": "movie", "name": "One", "genres": ["Drama", {}, ["Nested"], null, 42, true, " "]},
                  {"id": "two", "type": "movie", "name": "Two", "genres": ["Action"]}
                ]}
            """.trimIndent(),
        )

        assertEquals(2, result.rawItemCount)
        assertEquals(listOf("Drama", "42", "true"), result.items.first().genres)
        assertEquals(listOf("Action"), result.items.last().genres)
    }

    @Test
    fun `parse catalog response keeps raw released date for unreleased filtering`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            payload = """
                {
                  "metas": [
                    {
                      "id": "tt1",
                      "type": "movie",
                      "name": "Future Movie",
                      "releaseInfo": "2027",
                      "released": "2027-05-12T00:00:00.000Z"
                    }
                  ]
                }
            """.trimIndent(),
        )

        assertEquals("2027", result.items.single().releaseInfo)
        assertEquals("2027-05-12T00:00:00.000Z", result.items.single().rawReleaseDate)
    }

    @Test
    fun `parse catalog response reads addon landscape poster`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            payload = """
                {
                  "metas": [
                    {
                      "id": "tt1",
                      "type": "movie",
                      "name": "One",
                      "background": "https://img/background.jpg",
                      "landscapePoster": "https://img/landscape-1.jpg"
                    },
                    {
                      "id": "tt2",
                      "type": "movie",
                      "name": "Two",
                      "landscapePoster": "https://img/landscape-2.jpg"
                    }
                  ]
                }
            """.trimIndent(),
        )

        val (withBackground, withoutBackground) = result.items
        assertEquals("https://img/landscape-1.jpg", withBackground.landscapePoster)
        assertEquals("https://img/background.jpg", withBackground.banner)
        assertEquals("https://img/landscape-2.jpg", withoutBackground.landscapePoster)
        assertEquals("https://img/landscape-2.jpg", withoutBackground.banner)
    }

    @Test
    fun `catalog preview preserves age and language before hero enrichment`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            """
                {"metas": [
                  {"id": "tt-first", "type": "movie", "name": "First", "ageRating": " 15 ", "language": " en ",
                    "app_extras": {"certificationLocal": "18", "certification": "PG"}},
                  {"id": "tt-local", "type": "movie", "name": "Local", "ageRating": " ",
                    "app_extras": {"certificationLocal": " 12A ", "certification": "PG"}},
                  {"id": "tt-generic", "type": "series", "name": "Generic",
                    "app_extras": {"certificationLocal": "", "certification": " TV-14 "}}
                ]}
            """.trimIndent(),
        )

        assertEquals(listOf("15", "12A", "TV-14"), result.items.map { it.ageRating })
        assertEquals(listOf("en", null, null), result.items.map { it.language })
    }

    @Test
    fun `malformed certification and language values do not hide valid fallback or produce badges`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            """
                {"metas": [
                  {"id": "tt-fallback", "type": "movie", "name": "Fallback", "ageRating": false, "language": 7,
                    "app_extras": {"certificationLocal": {}, "certification": " PG "}},
                  {"id": "tt-invalid", "type": "movie", "name": "Invalid", "ageRating": [], "language": {},
                    "app_extras": {"certificationLocal": 18, "certification": null}},
                  {"id": "tt-extras", "type": "movie", "name": "Extras", "language": " ", "app_extras": []}
                ]}
            """.trimIndent(),
        )

        assertEquals(3, result.rawItemCount)
        assertEquals(listOf("PG", null, null), result.items.map { it.ageRating })
        assertEquals(listOf(null, null, null), result.items.map { it.language })
    }

    @Test
    fun `parse catalog response reads runtime and status`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            payload = """
                {
                  "metas": [
                    { "id": "tt1", "type": "series", "name": "One", "runtime": "52 min", "status": " Continuing " },
                    { "id": "tt2", "type": "movie", "name": "Two", "runtime": 109, "status": "" }
                  ]
                }
            """.trimIndent(),
        )

        val (series, movie) = result.items
        assertEquals("52 min", series.runtime)
        assertEquals("Continuing", series.status)
        assertEquals("109", movie.runtime)
        assertEquals(null, movie.status)
    }


    @Test
    fun `parse catalog response preserves metadata backed alternate titles`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            payload = """
                {
                  "metas": [
                    {
                      "id": "tt1",
                      "type": "movie",
                      "name": "The Lord of the Rings",
                      "aliases": ["Lord Rings", "LOTR", ""],
                      "originalTitle": "The Fellowship of the Ring"
                    }
                  ]
                }
            """.trimIndent(),
        )

        assertEquals(
            listOf("Lord Rings", "LOTR", "The Fellowship of the Ring"),
            result.items.single().alternateTitles,
        )
    }


    @Test
    fun `parse catalog response ignores malformed and non string alternate titles`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            payload = """
                {
                  "metas": [
                    {
                      "id": "tt2",
                      "type": "movie",
                      "name": "Example",
                      "aliases": ["Valid Alias", 42, null, {"title": "Not an alias"}, ["Nested"]]
                    }
                  ]
                }
            """.trimIndent(),
        )

        assertEquals(listOf("Valid Alias"), result.items.single().alternateTitles)
    }

    @Test
    fun `alias projection preserves first occurrence key precedence and truncation`() {
        val longAlias = "A".repeat(160)
        val lowerDuplicate = "a".repeat(160)
        val result = HomeCatalogParser.parseCatalogResponse(
            payload = """
                {"metas": [{
                  "id": "one", "type": "movie", "name": "One",
                  "aliases": [" Alpha ", "ALPHA", "${longAlias}first", "${lowerDuplicate}duplicate", "B"],
                  "alternateTitles": "C",
                  "alternativeTitles": [null, "D", "E"],
                  "aka": "F",
                  "originalTitle": "G",
                  "originalName": "H"
                }]}
            """.trimIndent(),
        )

        assertEquals(
            listOf("Alpha", longAlias, "B", "C", "D", "E", "F", "G"),
            result.items.single().alternateTitles,
        )
    }

    @Test
    fun `alias cap only consumes the eight necessary unique candidates`() {
        var visited = 0
        val candidates = sequence {
            repeat(10_000) { index ->
                visited++
                yield("alias-$index")
            }
        }

        assertEquals((0 until 8).map { "alias-$it" }, boundedAlternateTitles(candidates))
        assertEquals(8, visited)
    }

    @Test
    fun `parse catalog response ignores non text values`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            payload = """
                {
                  "metas": [
                    { "id": "tt1", "type": "movie", "name": "One", "runtime": { "minutes": 90 }, "status": ["Released"] }
                  ]
                }
            """.trimIndent(),
        )

        val item = result.items.single()
        assertEquals(null, item.runtime)
        assertEquals(null, item.status)
    }
    @Test
    fun `parse catalog response skips blank banner and background before landscape poster fallback`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            payload = """
                {
                  "metas": [
                    {
                      "id": "tt1",
                      "type": "movie",
                      "name": "Backdrop",
                      "banner": "",
                      "background": "https://img/background.jpg",
                      "landscapePoster": "https://img/landscape.jpg"
                    },
                    {
                      "id": "tt2",
                      "type": "movie",
                      "name": "Landscape",
                      "banner": " ",
                      "background": "",
                      "landscapePoster": "https://img/landscape-2.jpg"
                    }
                  ]
                }
            """.trimIndent(),
        )

        assertEquals(
            listOf("https://img/background.jpg", "https://img/landscape-2.jpg"),
            result.items.map { it.banner },
        )
    }

    @Test
    fun `parse catalog response trims artwork URLs and skips whitespace-only primary artwork`() {
        val result = HomeCatalogParser.parseCatalogResponse(
            payload = """
                {
                  "metas": [
                    {
                      "id": "tt-art",
                      "type": "movie",
                      "name": "Artwork",
                      "poster": "  https://img/poster.jpg  ",
                      "banner": "   ",
                      "background": "  https://img/background.jpg  ",
                      "landscapePoster": "  https://img/landscape.jpg  ",
                      "logo": "  https://img/logo.png  "
                    }
                  ]
                }
            """.trimIndent(),
        )

        val item = result.items.single()
        assertEquals("https://img/poster.jpg", item.poster)
        assertEquals("https://img/background.jpg", item.banner)
        assertEquals("https://img/landscape.jpg", item.landscapePoster)
        assertEquals("https://img/logo.png", item.logo)
    }
}
