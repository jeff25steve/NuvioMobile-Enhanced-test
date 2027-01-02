package com.nuvio.build;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Comparator;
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

    private static Path absolute(Path path){return path.toAbsolutePath().normalize();}

    // Reject links (including dangling links) and paths whose filesystem-resolved
    // identity differs from their lexical identity (e.g. directory junctions).
    private static Path checkedOutput(Path output)throws IOException{
        Path root=absolute(output),ancestor=root.getRoot();
        for(Path part:root){
            ancestor=ancestor.resolve(part);
            BasicFileAttributes attributes;
            try{attributes=Files.readAttributes(ancestor,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);}
            catch(NoSuchFileException missing){continue;}
            require(attributes.isDirectory()&&!attributes.isSymbolicLink()&&
                ancestor.toRealPath().equals(ancestor),"Unsafe icon output ancestor");
        }
        return root;
    }

    private static void disjoint(Path input,Path output)throws IOException{
        Path canonical=input.toRealPath();
        require(!canonical.startsWith(output)&&!output.startsWith(canonical),"Icon source input and output overlap");
    }

    public static int extract(Path jar,Path manifest,String expectedSha,Path output)throws IOException{
        Path root=checkedOutput(output);
        require(!Files.exists(root,LinkOption.NOFOLLOW_LINKS),"Expected fresh icon source output directory");
        disjoint(jar,root);disjoint(manifest,root);
        List<Source> sources=verifiedSources(jar,manifest,expectedSha);
        writeFresh(root,sources);
        return sources.size();
    }

    /** The task may replace only its fixed generated tree, after all input checks. */
    public static int replaceOwned(Path jar,Path manifest,String expectedSha,Path projectRoot,Path output)throws IOException{
        Path project=checkedOutput(projectRoot);
        require(Files.isDirectory(project,LinkOption.NOFOLLOW_LINKS),"Missing icon source project directory");
        Path root=checkedOutput(output);
        require(root.equals(project.resolve("build/generated/nuvio/materialIcons")),"Unexpected icon source output location");
        disjoint(jar,root);disjoint(manifest,root);
        List<Source> sources=verifiedSources(jar,manifest,expectedSha);
        // No deletion before validation, and never follow a child link.
        checkedOutput(root);
        if(Files.exists(root,LinkOption.NOFOLLOW_LINKS)){
            List<Path> owned;
            try(var walk=Files.walk(root,16)){owned=walk.limit(8193).toList();}
            require(owned.size()<=8192,"Oversized icon output tree");
            for(Path path:owned){
                var attributes=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
                require(!attributes.isSymbolicLink()&&path.toRealPath().equals(path)&&
                    (attributes.isRegularFile()||attributes.isDirectory())&&
                    (!attributes.isDirectory()||root.relativize(path).getNameCount()<16),"Unsafe icon output member");
            }
            for(Path path:owned.stream().sorted(Comparator.reverseOrder()).toList())Files.delete(path);
        }
        writeFresh(root,sources);
        return sources.size();
    }

    private static List<Source> verifiedSources(Path jar,Path manifest,String expectedSha)throws IOException{
        require(Files.isRegularFile(jar)&&!Files.isSymbolicLink(jar)&&Files.size(jar)<=64L*1024*1024,"Invalid upstream icon source archive");
        require(expectedSha.matches("[0-9a-f]{64}")&&hash(jar).equals(expectedSha),"Upstream icon source archive digest changed; requalify version");
        require(Files.isRegularFile(manifest)&&!Files.isSymbolicLink(manifest)&&Files.size(manifest)<=128*1024,"Invalid icon source manifest");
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
        return sources;
    }

    private static void writeFresh(Path output,List<Source> sources)throws IOException{
        Path root=checkedOutput(output);
        require(!Files.exists(root,LinkOption.NOFOLLOW_LINKS),"Expected fresh icon source output directory");
        Files.createDirectories(root.getParent());Files.createDirectory(root);
        for(var source:sources){
            Path target=root.resolve(source.relative()).normalize();require(target.startsWith(root),"Unsafe selected icon output path");
            checkedOutput(target.getParent());
            Files.createDirectories(target.getParent());Files.write(target,source.content(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
        }
    }
}
