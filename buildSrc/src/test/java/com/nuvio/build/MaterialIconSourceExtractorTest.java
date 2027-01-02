package com.nuvio.build;
import org.junit.Test;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.zip.*;
import static org.junit.Assert.*;
public class MaterialIconSourceExtractorTest {
    private static String hash(byte[] data)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));}
    @Test public void extractsOnlyExactSelectedSource()throws Exception{
        Path d=Files.createTempDirectory("icon-test"),jar=d.resolve("icons.jar"),manifest=d.resolve("selected.txt"),out=d.resolve("out");
        String path="commonMain/androidx/compose/material/icons/filled/Aa.kt";
        byte[] source="/* Licensed under the Apache License, Version 2.0 */\npackage androidx.compose.material.icons.filled\n".getBytes(StandardCharsets.UTF_8);
        try(var z=new ZipOutputStream(Files.newOutputStream(jar))){z.putNextEntry(new ZipEntry(path));z.write(source);z.closeEntry();z.putNextEntry(new ZipEntry("commonMain/androidx/compose/material/icons/filled/Unused.kt"));z.write(source);z.closeEntry();}
        Files.writeString(manifest,hash(source)+"  "+path+"\n");
        assertEquals(1,MaterialIconSourceExtractor.extract(jar,manifest,hash(Files.readAllBytes(jar)),out));
        assertArrayEquals(source,Files.readAllBytes(out.resolve(path.substring("commonMain/".length()))));
        assertFalse(Files.exists(out.resolve("androidx/compose/material/icons/filled/Unused.kt")));
    }
    @Test public void rejectsWrongHashOrTraversalBeforeWriting()throws Exception{
        Path d=Files.createTempDirectory("icon-test"),jar=d.resolve("icons.jar"),manifest=d.resolve("selected.txt"),out=d.resolve("out");
        try(var z=new ZipOutputStream(Files.newOutputStream(jar))){z.putNextEntry(new ZipEntry("../bad.kt"));z.write(new byte[]{1});z.closeEntry();}
        Files.writeString(manifest,"a".repeat(64)+"  ../bad.kt\n");
        try{MaterialIconSourceExtractor.extract(jar,manifest,hash(Files.readAllBytes(jar)),out);fail("unsafe path accepted");}catch(IllegalArgumentException expected){}
        assertFalse(Files.exists(out));
        try{MaterialIconSourceExtractor.extract(jar,manifest,"b".repeat(64),out);fail("wrong archive accepted");}catch(IllegalArgumentException expected){}
    }
    private record Fixture(Path root,Path jar,Path manifest,String sha) {}
    private Fixture fixture()throws Exception{
        Path root=Files.createTempDirectory("icon-owned").toRealPath();
        Path jar=root.resolve("icons.jar"),manifest=root.resolve("selected.txt");
        String path="commonMain/androidx/compose/material/icons/filled/Aa.kt";
        byte[] source="/* Licensed under the Apache License, Version 2.0 */".getBytes(StandardCharsets.UTF_8);
        try(var z=new ZipOutputStream(Files.newOutputStream(jar))){z.putNextEntry(new ZipEntry(path));z.write(source);z.closeEntry();}
        Files.writeString(manifest,hash(source)+"  "+path+"\n");
        return new Fixture(root,jar,manifest,hash(Files.readAllBytes(jar)));
    }
    private static void link(Path link,Path target)throws Exception{
        try{Files.createSymbolicLink(link,target);}
        catch(UnsupportedOperationException|FileSystemException e){org.junit.Assume.assumeNoException(e);}
    }
    @Test public void rejectsFreshOutputThroughSymlinkParent()throws Exception{
        var f=fixture();Path external=Files.createTempDirectory("icon-external").toRealPath();
        Path sentinel=Files.writeString(external.resolve("sentinel"),"untouched");
        Path alias=f.root().resolve("alias");link(alias,external);
        assertThrows(IllegalArgumentException.class,()->MaterialIconSourceExtractor.extract(f.jar(),f.manifest(),f.sha(),alias.resolve("fresh")));
        assertEquals("untouched",Files.readString(sentinel));
        assertFalse(Files.exists(external.resolve("fresh")));
    }
    @Test public void rejectsOwnedOutputThroughSymlinkParentBeforeDeletingSentinel()throws Exception{
        var f=fixture();Path external=Files.createTempDirectory("icon-external").toRealPath();
        Path injected=Files.createDirectories(external.resolve("nuvio/materialIcons"));
        Path sentinel=Files.writeString(injected.resolve("sentinel"),"untouched");
        Path build=Files.createDirectory(f.root().resolve("build"));link(build.resolve("generated"),external);
        Path output=f.root().resolve("build/generated/nuvio/materialIcons");
        assertThrows(IllegalArgumentException.class,()->MaterialIconSourceExtractor.replaceOwned(f.jar(),f.manifest(),f.sha(),f.root(),output));
        assertEquals("untouched",Files.readString(sentinel));
    }
    @Test public void validatesArchiveManifestAndOwnershipBeforeReplacingOutput()throws Exception{
        var f=fixture();Path output=Files.createDirectories(f.root().resolve("build/generated/nuvio/materialIcons"));
        Path sentinel=Files.writeString(output.resolve("sentinel"),"untouched");
        assertThrows(IllegalArgumentException.class,()->MaterialIconSourceExtractor.replaceOwned(f.jar(),f.manifest(),"a".repeat(64),f.root(),output));
        assertEquals("untouched",Files.readString(sentinel));
        Path wrongManifest=Files.writeString(f.root().resolve("wrong.txt"),"bad manifest");
        assertThrows(IllegalArgumentException.class,()->MaterialIconSourceExtractor.replaceOwned(f.jar(),wrongManifest,f.sha(),f.root(),output));
        assertEquals("untouched",Files.readString(sentinel));
        assertThrows(IllegalArgumentException.class,()->MaterialIconSourceExtractor.replaceOwned(f.jar(),f.manifest(),f.sha(),f.root(),f.root()));
        assertEquals("untouched",Files.readString(sentinel));
    }
    @Test public void refusesExistingChildSymlinkAndCanonicalInputOverlap()throws Exception{
        var f=fixture();Path output=Files.createDirectories(f.root().resolve("build/generated/nuvio/materialIcons"));
        Path external=Files.createTempDirectory("icon-external").toRealPath();
        Path sentinel=Files.writeString(external.resolve("sentinel"),"untouched");
        link(output.resolve("link"),external);
        assertThrows(IllegalArgumentException.class,()->MaterialIconSourceExtractor.replaceOwned(f.jar(),f.manifest(),f.sha(),f.root(),output));
        assertEquals("untouched",Files.readString(sentinel));
        Files.delete(output.resolve("link"));
        Path inOutput=Files.copy(f.jar(),output.resolve("archive.jar"));
        Path alias=f.root().resolve("alias");link(alias,output);
        assertThrows(IllegalArgumentException.class,()->MaterialIconSourceExtractor.replaceOwned(alias.resolve("archive.jar"),f.manifest(),f.sha(),f.root(),output));
        assertArrayEquals(Files.readAllBytes(f.jar()),Files.readAllBytes(inOutput));
    }
    @Test public void replacesOnlyOwnedGeneratedTreeAfterVerification()throws Exception{
        var f=fixture();Path output=Files.createDirectories(f.root().resolve("build/generated/nuvio/materialIcons"));
        Path stale=Files.writeString(output.resolve("stale.kt"),"stale");
        Path sibling=Files.writeString(output.getParent().resolve("sibling"),"keep");
        assertEquals(1,MaterialIconSourceExtractor.replaceOwned(f.jar(),f.manifest(),f.sha(),f.root(),output));
        assertFalse(Files.exists(stale));
        assertTrue(Files.isRegularFile(output.resolve("androidx/compose/material/icons/filled/Aa.kt")));
        assertEquals("keep",Files.readString(sibling));
    }
}
