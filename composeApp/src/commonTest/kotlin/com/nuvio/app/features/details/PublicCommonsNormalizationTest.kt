package com.nuvio.app.features.details

import kotlin.test.*

class PublicCommonsNormalizationTest {
    private val source = MetaDetails("tt5753856", "series", "Fixture", cast=listOf(MetaPerson("Actor")))
    private val files = mapOf(("cast" to "Actor") to "example Portrait.jpg")
    private val canonical = "File:Example Portrait.jpg"
    private val requested = "File:example Portrait.jpg"
    private val thumbnail = "https://thumb.wikimedia.org/wikipedia/commons/thumb/a/b/Example_Portrait.jpg/250px-Example_Portrait.jpg"
    private fun page(title: String = canonical, license: String = "CC BY 4.0") = """
        {"title":"$title","imageinfo":[{"thumburl":"$thumbnail?utm_source=api",
        "descriptionurl":"https://commons.wikimedia.org/wiki/File:Example_Portrait.jpg",
        "extmetadata":{"Artist":{"value":"Example artist"},"LicenseShortName":{"value":"$license"},
        "LicenseUrl":{"value":"https://creativecommons.org/licenses/by/4.0/"}}}]}
    """.trimIndent()
    private fun response(pages: String = page(), normalized: String? = null) =
        """{"query":{"pages":[$pages]${normalized?.let { ",\"normalized\":[$it]" }.orEmpty()}}}"""
    private fun mapping(from: String = requested, to: String = canonical) =
        """{"fromencoded":false,"from":"$from","to":"$to"}"""

    @Test fun explicitCommonsNormalizationRecoversLicensedImageAndCanonicalAttribution() {
        val result = source.withCommons(response(normalized=mapping()),files)
        assertEquals(thumbnail,result.cast.single().photo)
        assertEquals("Example Portrait.jpg",result.imageCredits.single().title)
        assertEquals("Example artist",result.imageCredits.single().author)
        assertEquals("CC BY 4.0",result.imageCredits.single().license)
        assertEquals(source,source.withCommons(response(),files))
        val existing = source.copy(cast=listOf(MetaPerson("Actor",photo="provider-photo")))
        assertEquals(existing,existing.withCommons(response(normalized=mapping()),files))
    }

    @Test fun conflictingOrMalformedMappingsAndDuplicatePagesNeverChooseAnImage() {
        assertEquals(source,source.withCommons(response(normalized=mapping()+","+mapping(to="File:Different.jpg")),files))
        assertEquals(source,source.withCommons(response(normalized="""{"from":"$requested","to":123}"""),files))
        assertEquals(source,source.withCommons(response(normalized=mapping(to="Category:Example Portrait.jpg")),files))
        assertEquals(source,source.withCommons(response(page()+","+page(),mapping()),files))
        assertEquals(source,source.withCommons(response(page(requested)+","+page(),mapping()),files))
        assertEquals(source,source.withCommons(response(normalized=mapping(to="File:Other.jpg")+","+mapping("File:Other.jpg")),files))
        assertEquals(source,source.withCommons(response(page("File:Other.jpg"),mapping(to="File:Other.jpg")+","+mapping("File:Other.jpg")),files))
    }

    @Test fun normalizationNeverBypassesLicenseOrDirectExactPagePolicy() {
        assertEquals(source,source.withCommons(response(page(license="Unknown"),mapping()),files))
        val exact = source.withCommons(response(page(requested)),files)
        assertEquals(thumbnail,exact.cast.single().photo)
        assertEquals("example Portrait.jpg",exact.imageCredits.single().title)
        val unrelated = source.withCommons(response(page(requested),mapping("File:Different.jpg")),files)
        assertEquals(exact,unrelated)
    }
}
