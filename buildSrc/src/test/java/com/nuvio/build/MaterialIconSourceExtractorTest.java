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
}
