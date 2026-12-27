package com.nuvio.build;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/** Extracts a verified, explicit subset of unchanged Apache-licensed icon sources. */
public final class MaterialIconSourceExtractor {
    private MaterialIconSourceExtractor(){}
    private static final Pattern ROW=Pattern.compile("([0-9a-f]{64})  (commonMain/androidx/compose/material/icons/(?:automirrored/)?(?:filled|rounded|outlined|sharp|twotone)/[A-Z_][A-Za-z0-9_]*\\.kt)");
    private record Source(String relative,byte[] content){}
    private static MessageDigest digest(){try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
    private static String hash(byte[] bytes){return HexFormat.of().formatHex(digest().digest(bytes));}
    private static String hash(Path path)throws IOException{
        var md=digest();try(var in=new DigestInputStream(Files.newInputStream(path),md)){in.transferTo(java.io.OutputStream.nullOutputStream());}
        return HexFormat.of().formatHex(md.digest());
    }
    private static void require(boolean valid,String message){if(!valid)throw new IllegalArgumentException(message);}

    public static int extract(Path jar,Path manifest,String expectedSha,Path output)throws IOException{
        require(Files.isRegularFile(jar)&&!Files.isSymbolicLink(jar)&&Files.size(jar)<=64L*1024*1024,"Invalid upstream icon source archive");
        require(expectedSha.matches("[0-9a-f]{64}")&&hash(jar).equals(expectedSha),"Upstream icon source archive digest changed; requalify version");
        require(Files.isRegularFile(manifest)&&!Files.isSymbolicLink(manifest)&&Files.size(manifest)<=128*1024,"Invalid icon source manifest");
        require(!Files.isSymbolicLink(output)&&!Files.exists(output),"Expected fresh icon source output directory");
        List<Source> sources=new ArrayList<>();Set<String> selected=new HashSet<>();long bytes=0;
        try(var zip=new ZipFile(jar.toFile())){
            Set<String> names=new HashSet<>();var entries=zip.entries();
            while(entries.hasMoreElements()){
                String name=entries.nextElement().getName();
                require(names.size()<30_000&&names.add(name)&&!name.startsWith("/")&&!name.contains("\\")&&!List.of(name.split("/",-1)).contains(".."),"Unexpected icon archive member");
            }
            for(String line:Files.readAllLines(manifest,StandardCharsets.UTF_8)){
                if(line.isBlank()||line.startsWith("#"))continue;
                var m=ROW.matcher(line);require(m.matches(),"Invalid icon selection manifest entry");
                String path=m.group(2);require(selected.size()<1024&&selected.add(path),"Duplicate or oversized icon selection");
                var entry=zip.getEntry(path);require(entry!=null&&!entry.isDirectory()&&entry.getSize()>=0&&entry.getSize()<=64*1024,"Missing or oversized selected icon source");
                byte[] content;try(var in=zip.getInputStream(entry)){content=in.readNBytes(64*1024+1);}
                require(content.length==entry.getSize()&&hash(content).equals(m.group(1)),"Selected icon source digest changed");
                require(new String(content,StandardCharsets.UTF_8).contains("Licensed under the Apache License, Version 2.0"),"Selected icon source license notice missing");
                bytes+=content.length;require(bytes<=8L*1024*1024,"Selected icon source size exceeds bound");
                sources.add(new Source(path.substring("commonMain/".length()),content));
            }
        }
        require(!sources.isEmpty(),"Empty selected icon manifest");
        // Validate every member and hash before creating any output.
        Path root=output.toAbsolutePath().normalize();Files.createDirectories(root);
        for(var source:sources){
            Path target=root.resolve(source.relative()).normalize();require(target.startsWith(root),"Unsafe selected icon output path");
            Files.createDirectories(target.getParent());Files.write(target,source.content());
        }
        return sources.size();
    }
}
