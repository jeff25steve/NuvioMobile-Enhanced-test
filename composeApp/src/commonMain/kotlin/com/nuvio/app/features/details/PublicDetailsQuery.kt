package com.nuvio.app.features.details
import com.nuvio.app.features.tmdb.TmdbSettings
/** One bounded public title fact request; collection and cast rows cannot starve independent facts. */
internal fun buildPublicDetailsQuery(meta: MetaDetails, id: String, s: TmdbSettings): String {
    require(id.matches(Regex("tt[0-9]{7,10}")))
    val lang = s.language.substringBefore('-').lowercase().takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: "en"
    val properties = buildList {
        if (s.useProductions) add("P272" to "studio")
        if (s.useNetworks) add("P449" to "network")
        if (s.useCredits) { add("P57" to "director"); add("P58" to "writer") }
        if (meta.needsPublicLanguage(s)) add("P364" to "language")
        if (meta.needsPublicCountry(s)) add("P495" to "country")
    }
    val genres = meta.needsPublicGenres(s)
    val runtime = meta.needsPublicMovieRuntime(s)
    val release = meta.needsPublicMovieRelease(s)
    val films = s.useCollections && meta.type == "movie" && meta.collectionItems.isEmpty()
    // Public scalar/company lists render at most twelve additions. Group each
    // entity before allocating its relation budget, keeping a margin for matching
    // existing provider credits without allowing a dense branch to starve others.
    val relationLimit = 16
    // Reserve room for the film rail only when it is requested. Unused scalar/cast
    // capacity remains available to films in the final bounded projection.
    val castLimit = if (films) 128 else 250
    val filmLimit = 250
    val branches = buildList {
        for ((property, kind) in properties) {
            val artwork = s.useArtwork && (kind == "studio" || kind == "network")
            val picture = if (artwork) "(MIN(STR(?img)) AS ?picture)" else ""
            val logos = if (artwork) "OPTIONAL { ?entity wdt:P154 ?img. }" else ""
            add("""{ SELECT ?item ?kind ?entity $picture WHERE {
                ?item wdt:P345 "$id"; wdt:$property ?entity.
                BIND("$kind" AS ?kind)
                $logos
            } GROUP BY ?item ?kind ?entity ORDER BY STR(?entity) LIMIT $relationLimit }""")
        }
        if (s.useCredits) {
            // One row per actor. A chosen role/picture is an actual provider value,
            // never a fabricated combination; label-service order is not authoritative.
            val picture = if (s.useArtwork) "(MIN(STR(?img)) AS ?picture)" else ""
            val portraits = if (s.useArtwork) "OPTIONAL { ?entity wdt:P18 ?img. }" else ""
            add("""{ SELECT ?item ?kind ?entity (MIN(STR(?ch)) AS ?character)
                (MIN(STR(?roleV)) AS ?roleU) (MIN(?ordV) AS ?co) $picture WHERE {
                ?item wdt:P345 "$id"; p:P161 ?stt.
                ?stt wikibase:rank ?rk; ps:P161 ?entity. FILTER(?rk != wikibase:DeprecatedRank)
                BIND("cast" AS ?kind)
                OPTIONAL { ?stt pq:P4633 ?ch. }
                OPTIONAL { ?stt pq:P453 ?roleV. FILTER(isIRI(?roleV)) }
                OPTIONAL { ?stt pq:P1545 ?ord. FILTER(REGEX(STR(?ord), "^[0-9]{1,6}$"))
                    BIND(xsd:integer(?ord) AS ?ordV) FILTER(?ordV > 0) }
                $portraits
            } GROUP BY ?item ?kind ?entity ORDER BY CONCAT(STR(1000000 + COALESCE(?co, 1000000)), STR(?entity)) LIMIT $castLimit }""")
        }
        // Add only missing basic facts to this same bounded request. Restrict
        // subqueries by the exact IMDb ID before sorting/aggregation: never
        // sweep the global graph, and reserve row capacity for old branches.
        if (genres) {
            add("""{ SELECT DISTINCT ?item ?kind ?entity WHERE {
                ?item wdt:P345 "$id"; wdt:P136 ?entity.
                BIND("genre" AS ?kind)
            } ORDER BY STR(?entity) LIMIT 12 }""")
        }
        if (runtime) {
            add("""{ SELECT DISTINCT ?item ?kind ?runtimeAmount ?runtimeUnit WHERE {
                ?item wdt:P345 "$id"; p:P2047 ?stt.
                ?stt a wikibase:BestRank; psv:P2047 ?value.
                ?value wikibase:quantityAmount ?runtimeAmount; wikibase:quantityUnit ?runtimeUnit.
                FILTER NOT EXISTS {
                    ?item p:P2047 ?os.
                    ?os a wikibase:BestRank; psv:P2047 ?ov.
                    ?ov wikibase:quantityAmount ?oa; wikibase:quantityUnit ?ou.
                    FILTER(?runtimeAmount != ?oa || ?runtimeUnit != ?ou)
                }
                BIND("runtime" AS ?kind)
            } LIMIT 1 }""")
        }
        if (release) {
            add("""{ SELECT ?item ?kind (MIN(?year) AS ?releaseYear) WHERE {
                ?item wdt:P345 "$id"; p:P577 ?stt.
                ?stt a wikibase:BestRank; psv:P577 ?date.
                ?date wikibase:timeValue ?rd; wikibase:timePrecision ?dp.
                FILTER(?dp IN (9,10,11))
                BIND(YEAR(?rd) AS ?year)
                FILTER(?year >= 1000 && ?year <= 9999)
                BIND("titleRelease" AS ?kind)
            } GROUP BY ?item ?kind }""")
        }
        // Only film series and trilogies, never awards or critics' lists.
        // Reject inconsistent public identity before the cap and retain date precision.
        if (films) {
            add("""{ SELECT ?item ?kind ?series ?entity ?code (MIN(?rs) AS ?rkey) WHERE {
                ?item wdt:P345 "$id"; wdt:P179 ?series. VALUES ?st { wd:Q24856 wd:Q13593818 } ?series wdt:P31 ?st.
                ?entity wdt:P179 ?series; wdt:P345 ?code; p:P577 ?pub; wdt:P31 wd:Q11424.
                FILTER(REGEX(STR(?code), "^tt[0-9]{7,10}$"))
                FILTER NOT EXISTS { ?entity wdt:P345 ?oc. FILTER(?oc != ?code) }
                FILTER NOT EXISTS { ?oe wdt:P345 ?code. FILTER(?oe != ?entity) }
                ?pub wikibase:rank ?rk; psv:P577 ?time. FILTER(?rk != wikibase:DeprecatedRank)
                ?time wikibase:timePrecision ?pv; wikibase:timeValue ?rv.
                FILTER(?pv IN (9,10,11) && YEAR(?rv) >= 1000 && YEAR(?rv) <= 9999)
                FILTER(?pv = 9 || (MONTH(?rv) >= 1 && MONTH(?rv) <= 12))
                BIND(IF(?pv = 11, SUBSTR(STR(?rv), 1, 10),
                    CONCAT(STR(YEAR(?rv)), "-99-99")) AS ?rs)
                BIND("film" AS ?kind)
            } GROUP BY ?item ?kind ?series ?entity ?code
                ORDER BY CONCAT(IF(?entity = ?item, "0", "1"), ?rkey, STR(?entity), STR(?series)) LIMIT $filmLimit }""")
        }
    }
    require(branches.isNotEmpty())
    val limit = 250 + (if (genres) 12 else 0) + (if (runtime) 1 else 0) + (if (release) 1 else 0)
    // Restrict the single request before the label service. A homogeneous lexical
    // key avoids Blazegraph's mixed-term sort failure; no post-label sort needed.
    // All interpolated literals are validated fixed IDs/languages. Compact their
    // static syntax so the existing GET transport stays within a practical URL size.
    return """
        SELECT ?picture ?roleLabel ?item ?kind ?entity ?entityLabel ?character ?code ?release ?precision ?series ?seriesLabel
            ?runtimeAmount ?runtimeUnit ?releaseYear (?co AS ?castOrder) WHERE {
          {
            SELECT ?picture ?roleU ?item ?kind ?entity ?character ?code ?rkey ?series ?co
                ?runtimeAmount ?runtimeUnit ?releaseYear ?sortKey WHERE {
              ?item wdt:P345 "$id".
              FILTER NOT EXISTS { ?oi wdt:P345 "$id". FILTER(?oi != ?item) }
              ${branches.joinToString(" UNION ")}
              FILTER(BOUND(?kind))
              BIND(CONCAT(IF(?kind = "cast", "1", IF(?kind = "film", "2", "0")),
                  IF(?kind = "cast", STR(1000000 + COALESCE(?co, 1000000)),
                      IF(?kind = "film", CONCAT(IF(?entity = ?item, "0", "1"), ?rkey), "")),
                  COALESCE(STR(?entity), ""), COALESCE(STR(?series), "")) AS ?sortKey)
            } ORDER BY ?sortKey LIMIT $limit
          }
          BIND(IRI(?roleU) AS ?role)
          BIND(IF(STRENDS(?rkey, "-99-99"), SUBSTR(?rkey,1,4), ?rkey) AS ?release)
          BIND(IF(STRENDS(?rkey, "-99-99"), 9, 11) AS ?precision)
          SERVICE wikibase:label { bd:serviceParam wikibase:language "$lang,en,mul". }
        }
    """.trimIndent().replace(Regex("\\s+"), " ").replace(Regex("\\s*([{}();,])\\s*"), "$1")
}