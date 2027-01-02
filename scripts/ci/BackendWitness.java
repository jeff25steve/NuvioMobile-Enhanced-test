import java.lang.reflect.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public class BackendWitness {
    private static final String TYPE = "com.nuvio.app.core.build.abi.RuntimeConfigBackend";
    private static final String ENTRY = TYPE.replace('.', '/') + ".class";
    private static final String[][] FIELDS = {
        {"NUVIO_SUPABASE_URL", "getSupabaseConfig_URL", "https://stage-{x}.example.invalid"},
        {"NUVIO_SUPABASE_ANON_KEY", "getSupabaseConfig_ANON_KEY", "synthetic-stage-{x}-nonsecret"},
        {"NUVIO_SUPABASE_FALLBACK_URL", "getSupabaseConfig_FALLBACK_URL", "https://stage-{x}.example.invalid/fallback"},
        {"SENTRY_DSN", "getSentryConfig_DSN", "https://synthetic-stage-{x}@example.invalid/1"},
        {"TMDB_API_KEY", "getTmdbConfig_API_KEY", "synthetic-stage-{x}-tmdb"},
        {"TRAKT_CLIENT_ID", "getTraktConfig_CLIENT_ID", "synthetic-stage-{x}-trakt"},
        {"TRAKT_REDIRECT_URI", "getTraktConfig_REDIRECT_URI", "nuvio://auth/trakt?fixture=stage-{x}"},
        {"SIMKL_CLIENT_ID", "getSimklConfig_CLIENT_ID", "synthetic-stage-{x}-simkl"},
        {"SIMKL_REDIRECT_URI", "getSimklConfig_REDIRECT_URI", "nuvio://auth/simkl?fixture=stage-{x}"},
        {"SIMKL_APP_NAME", "getSimklConfig_APP_NAME", "synthetic-stage-{x}"},
        {"MDBLIST_CLIENT_ID", "getMdbListConfig_CLIENT_ID", "synthetic-stage-{x}-mdblist"},
        {"INTRODB_API_URL", "getIntroDbConfig_URL", "https://stage-{x}.example.invalid/intro"},
        {"IMDB_RATINGS_API_BASE_URL", "getImdbEpisodeRatingsConfig_IMDB_RATINGS_API_BASE_URL", "https://stage-{x}.example.invalid/imdb"},
        {"IMDB_TAPFRAME_API_BASE_URL", "getImdbEpisodeRatingsConfig_IMDB_TAPFRAME_API_BASE_URL", "https://stage-{x}.example.invalid/tapframe"},
        {"OMDB_API_KEY", "getImdbEpisodeRatingsConfig_OMDB_API_KEY", "synthetic-stage-{x}-omdb"},
        {"PREMIUMIZE_CLIENT_ID", "getPremiumizeConfig_CLIENT_ID", "synthetic-stage-{x}-premiumize"},
        {"CONTRIBUTIONS_URL", "getCommunityConfig_CONTRIBUTIONS_URL", "https://stage-{x}.example.invalid/contributors"},
        {"SUPPORTERS_WALL_URL", "getCommunityConfig_SUPPORTERS_WALL_URL", "https://stage-{x}.example.invalid/supporters"},
        {"DONATIONS_BASE_URL", "getCommunityConfig_DONATIONS_BASE_URL", "https://stage-{x}.example.invalid/donations"},
        {"DONATIONS_DONATE_URL", "getCommunityConfig_DONATIONS_DONATE_URL", "https://stage-{x}.example.invalid/donate"}
    };
    private static void require(boolean ok) {
        if (!ok) throw new IllegalStateException("Stage B backend witness rejected");
    }
    public static void main(String[] args) {
        try {
            require(args.length == 2 && Set.of("a", "b").contains(args[1]));
            Path input = Path.of(args[0]).toAbsolutePath().normalize();
            require(input.equals(input.toRealPath()) && Files.isRegularFile(input, LinkOption.NOFOLLOW_LINKS)
                    && Files.size(input) > 0 && Files.size(input) <= 1024 * 1024);
            try (ZipFile zip = new ZipFile(input.toFile())) {
                ZipEntry entry = zip.getEntry(ENTRY);
                require(zip.size() == 1 && entry != null && !entry.isDirectory()
                        && entry.getSize() > 0 && entry.getSize() <= 64 * 1024
                        && entry.getCompressedSize() > 0 && entry.getCompressedSize() <= 1024 * 1024);
            }
            try (URLClassLoader loader = new URLClassLoader(new URL[]{input.toUri().toURL()}, null)) {
                Class<?> type = Class.forName(TYPE, true, loader);
                require(Modifier.isFinal(type.getModifiers()) && type.getDeclaredFields().length == 0
                    && type.getDeclaredConstructors().length == 1
                    && Modifier.isPrivate(type.getDeclaredConstructors()[0].getModifiers())
                    && type.getDeclaredMethods().length == 20);
                Set<String> seen = new HashSet<>();
                for (String[] row : FIELDS) {
                    Method method = type.getDeclaredMethod(row[1]);
                    require(seen.add(method.getName()) && Modifier.isPublic(method.getModifiers())
                        && Modifier.isStatic(method.getModifiers()) && method.getParameterCount() == 0
                        && method.getReturnType() == String.class);
                    require(row[2].replace("{x}", args[1]).equals(method.invoke(null)));
                }
                require(seen.size() == 20);
            }
            System.out.println("STOCK PRIVATE BACKEND WITNESS PASS count=20");
        } catch (Throwable rejected) {
            System.err.println("STOCK PRIVATE BACKEND WITNESS REJECTED");
            System.exit(1);
        }
    }
}
