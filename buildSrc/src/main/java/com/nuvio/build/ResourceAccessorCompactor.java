package com.nuvio.build;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Exact, reversible compaction of Compose 1.13.0's generated String resource accessors. */
public final class ResourceAccessorCompactor {
    private ResourceAccessorCompactor() {}
    public record Result(String source, int items, int encodedGroups, int sharedGroups, boolean changed) {}
    private record Descriptor(List<String> qualifiers, String path) {}
    private record SemanticRow(Set<String> qualifiers, String path, int offset, int size) {}
    private static final String PREFIX = "composeResources/nuvio.composeapp.generated.resources/";
    private static final String QUALIFIER = "(?:LanguageQualifier|RegionQualifier|ScriptQualifier)\\(\"[A-Za-z0-9_-]+\"\\)|(?:ThemeQualifier|DensityQualifier)\\.[A-Z0-9_]+";
    private static final Pattern QUAL = Pattern.compile(QUALIFIER);
    private static final Pattern MD = Pattern.compile("(?m)^private const val MD: String = \"(composeResources/[A-Za-z0-9_.-]+/)\"\\s*$");
    private static final Pattern ITEM = Pattern.compile("ResourceItem\\(\\s*setOf\\(\\s*((?:(?:"+QUALIFIER+")\\s*,?\\s*)*)\\)\\s*,\\s*\"\\$\\{MD\\}([A-Za-z0-9_./+-]+\\.cvr)\"\\s*,\\s*(-?\\d+)\\s*,\\s*(-?\\d+)\\s*\\)");
    private static final Pattern ITEM_CALL = Pattern.compile("\\bResourceItem\\s*\\(");
    private static final Pattern SEPARATOR = Pattern.compile(",\\s*");
    private static final Pattern SET_BEGIN = Pattern.compile("setOf\\(\\s*$");
    private static final Pattern SET_END = Pattern.compile("^\\s*,?\\s*\\)");
    private static final Pattern ENCODED = Pattern.compile("nuvioResourceItems\\(\"([A-Za-z0-9_-]+)\", ([0-9]+)\\)");
    private static final Pattern LAZY = Pattern.compile("by\\s+lazy\\s*\\{\\s*(?:org\\.jetbrains\\.compose\\.resources\\.)?StringResource\\s*\\(\\s*\"string:([A-Za-z0-9_]+)\"\\s*,\\s*\"([A-Za-z0-9_]+)\"\\s*,\\s*nuvioResourceItems\\(\"([A-Za-z0-9_-]+)\", ([0-9]+)\\)\\s*,?\\s*\\)\\s*\\}");
    private static final Pattern FACTORY = Pattern.compile("by nuvioLazyStringResource\\(\"string:[A-Za-z0-9_]+\", \"[A-Za-z0-9_]+\", \"[A-Za-z0-9_-]+\", [0-9]+\\)");
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    private static final String DECODER = """
        private fun nuvioReadResourceNumber(encoded: String, start: Int): Long {
            var position = start
            var value = 0
            var shift = 0
            while (position < encoded.length && shift <= 30) {
                val ch = encoded[position++]
                val digit = when (ch) {
                    in 'A'..'Z' -> ch - 'A'
                    in 'a'..'z' -> ch - 'a' + 26
                    in '0'..'9' -> ch - '0' + 52
                    '-' -> 62
                    '_' -> 63
                    else -> error("Invalid generated resource descriptor digit")
                }
                val payload = digit and 31
                if (shift == 30 && payload > 1) error("Generated resource descriptor overflow")
                value = value or (payload shl shift)
                if ((digit and 32) == 0) {
                    if (shift != 0 && payload == 0) error("Noncanonical generated resource descriptor")
                    return (position.toLong() shl 32) or value.toLong()
                }
                shift += 5
            }
            error("Truncated generated resource descriptor")
        }
        private fun nuvioResourceItems(encoded: String, count: Int): Set<ResourceItem> {
            val result = LinkedHashSet<ResourceItem>(count * 4 / 3 + 1)
            var position = 0
            repeat(count) {
                val indexResult = nuvioReadResourceNumber(encoded, position)
                val index = indexResult.toInt()
                position = (indexResult ushr 32).toInt()
                val offsetResult = nuvioReadResourceNumber(encoded, position)
                val offset = offsetResult.toInt().toLong()
                position = (offsetResult ushr 32).toInt()
                val sizeResult = nuvioReadResourceNumber(encoded, position)
                val size = sizeResult.toInt().toLong()
                position = (sizeResult ushr 32).toInt()
                result.add(ResourceItem(nuvioResourceQualifiers[nuvioResourceQualifierIndices[index]], nuvioResourcePath(index), offset, size))
            }
            if (position != encoded.length || result.size != count) error("Invalid generated resource descriptor list")
            return result
        }
        """;
    private static final String LAZY_FACTORY = """
        private fun nuvioLazyStringResource(id: String, key: String, encoded: String, count: Int): Lazy<StringResource> =
            lazy { StringResource(id, key, nuvioResourceItems(encoded, count)) }
        """;

    /** Unknown grammar or ambiguous input returns the original file byte-for-byte, never a partial rewrite. */
    public static Result compact(String source, boolean shared) {
        try {
            return compactKnown(source,shared);
        } catch (IllegalArgumentException ex) {
            return unchanged(source);
        }
    }
    private static Result unchanged(String source) { return new Result(source,0,0,0,false); }
    private static void require(boolean value) { if (!value) throw new IllegalArgumentException("Unexpected generated resource grammar"); }

    private static Result compactKnown(String source, boolean shared) {
        require(source.length()<=8*1024*1024 && Pattern.compile("(?m)^package nuvio\\.composeapp\\.generated\\.resources\\s*$").matcher(source).results().count()==1 && !source.contains("nuvioResourceItems") && !source.contains("nuvioResourceQualifier") && !source.contains("nuvioResourcePath") && !source.contains("nuvioReadResourceNumber") && !source.contains("nuvioLazyStringResource"));
        Matcher md=MD.matcher(source);
        require(md.find() && PREFIX.equals(md.group(1)) && !md.find());
        var matches=ITEM.matcher(source).results().toList();
        require(!matches.isEmpty() && matches.size()==ITEM_CALL.matcher(source).results().count());
        List<List<MatchResult>> groups=new ArrayList<>();
        for (var item:matches) {
            if (!groups.isEmpty()) {
                var lastGroup=groups.get(groups.size()-1);
                var previous=lastGroup.get(lastGroup.size()-1);
                if (SEPARATOR.matcher(source).region(previous.end(),item.start()).matches()) {
                    lastGroup.add(item);continue;
                }
            }
            var next=new ArrayList<MatchResult>();next.add(item);groups.add(next);
        }
        var descriptors=new LinkedHashMap<Descriptor,Integer>();
        var qualifiers=new LinkedHashMap<List<String>,Integer>();
        var inverse=new HashMap<String,ArrayDeque<String>>();
        StringBuilder out=new StringBuilder();int cursor=0,encodedGroups=0;
        for (var group:groups) {
            var first=group.get(0);var last=group.get(group.size()-1);
            Matcher left=SET_BEGIN.matcher(source).region(cursor,first.start());
            Matcher right=SET_END.matcher(source).region(last.end(),source.length());
            require(left.find() && right.find());
            int begin=left.start(),end=right.end();
            require(group.size()<=1024);
            List<Integer> values=new ArrayList<>(group.size()*3);Set<SemanticRow> rows=new HashSet<>();
            for (var item:group) {
                var q=QUAL.matcher(item.group(1)).results().map(MatchResult::group).toList();
                require(item.group(1).replaceAll("[\\s,]+","").equals(String.join(",",q).replaceAll("[\\s,]+","")));
                require(new HashSet<>(q).size()==q.size());
                String path=PREFIX+item.group(2);
                for (String part:path.split("/",-1)) require(!part.isEmpty() && !part.equals(".") && !part.equals(".."));
                int offset=Integer.parseInt(item.group(3)),size=Integer.parseInt(item.group(4));
                require(offset>=0 && size>0);
                var descriptor=new Descriptor(q,path);
                int index=descriptors.computeIfAbsent(descriptor,k->descriptors.size());
                qualifiers.computeIfAbsent(q,k->qualifiers.size());
                require(rows.add(new SemanticRow(Set.copyOf(q),path,offset,size)));
                require(descriptors.size()<=1024 && qualifiers.size()<=256);
                values.add(index);values.add(offset);values.add(size);
            }
            if (group.size()<=2) { out.append(source,cursor,end);cursor=end;continue; }
            String payload=encode(values);
            require(payload.length()<=60_000 && decode(payload).equals(values));
            String call="nuvioResourceItems(\""+payload+"\", "+group.size()+")";
            inverse.computeIfAbsent(call,k->new ArrayDeque<>()).add(source.substring(begin,end));
            out.append(source,cursor,begin).append(call);cursor=end;encodedGroups++;
        }
        if (encodedGroups==0) return unchanged(source);
        out.append(source,cursor,source.length());String encoded=out.toString();
        String restored=ENCODED.matcher(encoded).replaceAll(m->{
            var originals=inverse.get(m.group());require(originals!=null && !originals.isEmpty());
            return Matcher.quoteReplacement(originals.removeFirst());
        });
        require(restored.equals(source) && inverse.values().stream().allMatch(ArrayDeque::isEmpty));
        var matchesLazy=LAZY.matcher(encoded).results().toList();require(matchesLazy.size()==encodedGroups);
        for(var match:matchesLazy)require(match.group(1).equals(match.group(2)) && Integer.parseInt(match.group(4))>=3);
        int sharedGroups=0;
        if (shared) {
            Map<String,String> lazyInverse=new HashMap<>();
            String result=LAZY.matcher(encoded).replaceAll(m->{
                require(m.group(1).equals(m.group(2)) && Integer.parseInt(m.group(4))>=3);
                String call="by nuvioLazyStringResource(\"string:"+m.group(1)+"\", \""+m.group(2)+"\", \""+m.group(3)+"\", "+m.group(4)+")";
                require(lazyInverse.put(call,m.group())==null);return Matcher.quoteReplacement(call);
            });
            require(FACTORY.matcher(result).replaceAll(m->{String original=lazyInverse.get(m.group());require(original!=null);return Matcher.quoteReplacement(original);}).equals(encoded));
            encoded=result;sharedGroups=matchesLazy.size();
        }
        StringBuilder helper=new StringBuilder("\nprivate val nuvioResourceQualifiers: Array<Set<org.jetbrains.compose.resources.Qualifier>> = arrayOf(\n");
        for (var q:qualifiers.keySet())helper.append("    ").append(q.isEmpty()?"emptySet()":"setOf("+String.join(", ",q)+")").append(",\n");
        helper.append(")\nprivate fun nuvioResourcePath(index: Int): String = when (index) {\n");
        descriptors.forEach((d,index)->helper.append("    ").append(index).append(" -> \"").append(d.path()).append("\"\n"));
        helper.append("    else -> error(\"Invalid generated resource descriptor index\")\n}\nprivate val nuvioResourceQualifierIndices: IntArray = intArrayOf(");
        boolean first=true;for(var d:descriptors.keySet()){if(!first)helper.append(", ");first=false;helper.append(qualifiers.get(d.qualifiers()));}
        helper.append(")\n").append(DECODER);
        if(shared)helper.append('\n').append(LAZY_FACTORY);
        return new Result(encoded+helper, matches.size(),encodedGroups,sharedGroups,true);
    }

    static String encode(List<Integer> ints) {
        StringBuilder out=new StringBuilder();for(int n:ints){require(n>=0);while(n>=32){out.append(ALPHABET.charAt((n&31)|32));n>>>=5;}out.append(ALPHABET.charAt(n));}return out.toString();
    }
    static List<Integer> decode(String source) {
        List<Integer> result=new ArrayList<>();int value=0,shift=0;
        for (int i=0;i<source.length();i++){
            int digit=ALPHABET.indexOf(source.charAt(i));require(digit>=0);int payload=digit&31;
            require(shift<=30 && (shift!=30 || payload<=1));value|=payload<<shift;
            if((digit&32)!=0){shift+=5;}else{require(shift==0||payload!=0);result.add(value);value=0;shift=0;}
        }
        require(shift==0);return result;
    }
}
