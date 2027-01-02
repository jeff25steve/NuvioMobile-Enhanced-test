import java.nio.file.*;
import java.util.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import org.jetbrains.kotlin.metadata.deserialization.MetadataVersion;
import org.jetbrains.kotlin.metadata.jvm.deserialization.ModuleMapping;
import org.jetbrains.kotlin.metadata.jvm.deserialization.PackageParts;
import kotlin.Unit;

/** Pinned Kotlin 2.5.0 compiler's own read-only module mapping decoder.
 * The only claim here is an exact package-part/facade/metadata-part union,
 * not class byte equivalence or application/runtime semantics.
 */
public final class KotlinModuleUnionWitness {
    record Row(String kind, String pkg, String part, String facade) implements Comparable<Row> {
        public int compareTo(Row o) {
            int v=kind.compareTo(o.kind); if(v!=0)return v;
            v=pkg.compareTo(o.pkg); if(v!=0)return v;
            v=part.compareTo(o.part); if(v!=0)return v;
            return facade.compareTo(o.facade);
        }
    }
    record Parsed(int[] version, boolean strict, SortedSet<Row> rows) {}
    static void need(boolean b) { if(!b)throw new IllegalArgumentException("Module mapping union not proven"); }
    static String field(String s) {
        need(s!=null && s.length()<=4096 && !s.contains("\t") && !s.contains("\n") && !s.contains("\r") && !s.contains("\0"));
        return s;
    }
    static byte[] read(String arg) throws Exception {
        Path p=Path.of(arg).toAbsolutePath().normalize();
        need(p.equals(p.toRealPath()) && Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS));
        long size=Files.size(p);need(size>0 && size<=8*1024*1024);
        byte[] b=Files.readAllBytes(p);need(b.length==size);return b;
    }
    static Parsed parse(byte[] bytes) {
        ModuleMapping m=ModuleMapping.Companion.loadModuleMapping(bytes,"public-module",false,true,MetadataVersion.INSTANCE,
            v->{throw new IllegalArgumentException("Incompatible module metadata");});
        need(m!=ModuleMapping.EMPTY && m!=ModuleMapping.CORRUPTED && m.getVersion().isCompatibleWithCurrentCompilerVersion());
        // Optional annotations use name tables; never silently drop them.
        need(m.getModuleData().getAnnotations().isEmpty() && m.getModuleData().getOptionalAnnotations().isEmpty());
        SortedSet<Row> rows=new TreeSet<>();
        Set<String> names=new HashSet<>();
        for(var e:m.getPackageFqName2Parts().entrySet()) {
            String pkg=field(e.getKey());PackageParts p=e.getValue();need(pkg.equals(p.getPackageFqName()));
            for(String part:p.getParts()) {
                String facade=p.getMultifileFacadeName(part);
                need(!part.isEmpty() && names.add(field(part)) && rows.add(new Row("part",pkg,part,facade==null?"":field(facade))));
            }
            for(String part:p.getMetadataParts()) {
                need(!part.isEmpty() && rows.add(new Row("metadata",pkg,field(part),"")));
            }
            need(rows.size()<=100000);
        }
        // Deliberately decline a completely empty candidate; this concrete
        // app/resource split generates top-level package parts in every module.
        need(!rows.isEmpty());
        return new Parsed(m.getVersion().toArray(),m.getVersion().isStrictSemantics(),rows);
    }
    static SortedSet<Row> union(Parsed baseline, Parsed app, Parsed resources) {
        need(Arrays.equals(baseline.version(),app.version()) && Arrays.equals(baseline.version(),resources.version()) &&
             baseline.strict()==app.strict() && baseline.strict()==resources.strict());
        SortedSet<Row> union=new TreeSet<>(app.rows());
        Set<String> partNames=new HashSet<>(),facades=new HashSet<>();
        for(Row r:app.rows())if(r.kind().equals("part")) {
            need(partNames.add(r.part()));
            if(!r.facade().isEmpty())facades.add(r.facade());
        }
        for(Row r:resources.rows()) {
            need(union.add(r));
            if(r.kind().equals("part")) {
                need(partNames.add(r.part()));
                // A single JVM multifile facade must not be partitioned across
                // modules even if part names and union happen to match.
                need(r.facade().isEmpty() || !facades.contains(r.facade()));
            }
        }
        need(union.equals(baseline.rows()));return union;
    }
    static String hash(Set<Row> rows) throws Exception {
        var md=MessageDigest.getInstance("SHA-256");
        for(Row r:rows) {
            md.update((r.kind()+"\t"+r.pkg()+"\t"+r.part()+"\t"+r.facade()+"\n").getBytes(StandardCharsets.UTF_8));
        }
        return HexFormat.of().formatHex(md.digest());
    }
    public static void main(String[] args) {
        try {
            need(args.length==3);
            Parsed b=parse(read(args[0])),a=parse(read(args[1])),r=parse(read(args[2]));
            var u=union(b,a,r);
            System.out.printf(Locale.ROOT,"{\"moduleUnionEqual\":true,\"baselineRows\":%d,\"candidateAppRows\":%d,\"candidateResourceRows\":%d,\"canonicalRowsSha256\":\"%s\"}%n",b.rows().size(),a.rows().size(),r.rows().size(),hash(u));
        } catch(Exception e) {
            // Fixed error only; no raw metadata or filenames.
            System.err.println("Module mapping union not proven");System.exit(1);
        }
    }
}
