package com.nuvio.build;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class ResourceAccessorCompactorTest {
    private static String fixture() {
        return """
            package nuvio.composeapp.generated.resources
            private const val MD: String = "composeResources/nuvio.composeapp.generated.resources/"
            @delegate:ResourceContentHash(123)
            internal val Res.string.foo: StringResource by
              lazy {
                StringResource("string:foo", "foo", setOf(
                  ResourceItem(setOf(LanguageQualifier("fr"), ), "${MD}values-fr/strings.commonMain.cvr", 10, 3),
                  ResourceItem(setOf(LanguageQualifier("fr"), ), "${MD}values-fr/strings.commonMain.cvr", 15, 5),
                  ResourceItem(setOf(), "${MD}values/strings.commonMain.cvr", 8, 2),
                ))
              }
            """;
    }

    @Test public void encodedFactoryRetainsAnnotationAndExactIntegerStream() {
        var result = ResourceAccessorCompactor.compact(fixture(), true);
        assertTrue("actual descriptor compaction must occur", result.changed());
        assertEquals(1, result.encodedGroups());
        assertEquals(1, result.sharedGroups());
        assertEquals(3, result.items());
        assertTrue(result.source().contains("@delegate:ResourceContentHash(123)"));
        assertTrue(result.source().contains("by nuvioLazyStringResource(\"string:foo\", \"foo\", \"AKDAPFBIC\", 3)"));
        assertEquals(List.of(0,10,3,0,15,5,1,8,2), ResourceAccessorCompactor.decode("AKDAPFBIC"));
        assertTrue(result.source().contains("lazy { StringResource(id, key, nuvioResourceItems(encoded, count)) }"));
        assertTrue(result.source().contains("LanguageQualifier(\"fr\")"));
        assertFalse(result.source().contains("ResourceItem(setOf(LanguageQualifier(\"fr\"), ),"));
    }

    @Test public void supportedEncodedOnlyRetainsDefaultLazyGetter() {
        var result=ResourceAccessorCompactor.compact(fixture(),false);
        assertEquals(1,result.encodedGroups());assertEquals(0,result.sharedGroups());
        assertTrue(result.source().contains("lazy {"));assertTrue(result.source().contains("nuvioResourceItems(\"AKDAPFBIC\", 3)"));
    }

    @Test public void unexpectedInputsFailClosedToOriginalSource() {
        for (String invalid : List.of(
            fixture().replace("LanguageQualifier", "UnknownQualifier"),
            fixture().replace("values-fr/", "../"),
            fixture().replace(", 10, 3", ", -1, 3"),
            fixture().replace(", 10, 3", ", 2147483648, 3"),
            fixture().replace(", 15, 5", ", 10, 3"),
            fixture().replace("lazy {", "lazy(LazyThreadSafetyMode.NONE) {"),
            fixture().replace("\"string:foo\"", "\"string:bar\""),
            fixture().replace("nuvio.composeapp.generated.resources/", "other.package/"))) {
            var result=ResourceAccessorCompactor.compact(invalid,true);
            assertFalse(result.changed());assertEquals(invalid,result.source());
        }
    }

    @Test public void repeatedOrEquivalentQualifiersFailClosed() {
        String duplicate=fixture().replace("LanguageQualifier(\"fr\"), )", "LanguageQualifier(\"fr\"), LanguageQualifier(\"fr\"), )");
        assertFalse(ResourceAccessorCompactor.compact(duplicate,true).changed());
        String first="LanguageQualifier(\"fr\"), RegionQualifier(\"FR\"), )";
        String reverse="RegionQualifier(\"FR\"), LanguageQualifier(\"fr\"), )";
        String equivalent=fixture().replaceFirst(java.util.regex.Pattern.quote("LanguageQualifier(\"fr\"), )"), first)
            .replace("LanguageQualifier(\"fr\"), ), \"${MD}values-fr/strings.commonMain.cvr\", 15, 5)",reverse+", \"${MD}values-fr/strings.commonMain.cvr\", 10, 3)");
        assertFalse(ResourceAccessorCompactor.compact(equivalent,true).changed());
        assertFalse(ResourceAccessorCompactor.compact(fixture().replace("lazy {", "lazy(LazyThreadSafetyMode.NONE) {"),false).changed());
    }
    @Test public void preservesSmallGroupsAndHandlesLargeIntegers() {
        String small = fixture().replace("  ResourceItem(setOf(LanguageQualifier(\"fr\"), ), \"${MD}values-fr/strings.commonMain.cvr\", 10, 3),\n", "")
                                .replace("  ResourceItem(setOf(LanguageQualifier(\"fr\"), ), \"${MD}values-fr/strings.commonMain.cvr\", 15, 5),\n", "");
        var result=ResourceAccessorCompactor.compact(small,true);
        assertFalse(result.changed());assertEquals(small,result.source());
        var ints = List.of(0,1,31,32,63,64,1023,1024,Integer.MAX_VALUE);
        assertEquals(ints,ResourceAccessorCompactor.decode(ResourceAccessorCompactor.encode(ints)));
        for (String invalid : List.of("!","g","gA","________")) {
            try { ResourceAccessorCompactor.decode(invalid);fail("invalid stream accepted"); } catch (IllegalArgumentException expected) { }
        }
    }
}
