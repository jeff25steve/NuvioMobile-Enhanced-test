import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.util.*;
import java.util.regex.*;
import org.gradle.tooling.*;
import org.gradle.tooling.events.*;
import org.gradle.tooling.events.task.*;
import org.gradle.tooling.exceptions.UnsupportedBuildArgumentException;

/** Isolated public host-role compiler-only witness; no ordinary CI or host tests. */
public final class PublicHostToolingLauncher {
    private static final String COMPILE=":composeApp:compileAndroidMain";
    private static final String HOST=":composeApp:testAndroidHostTest";
    private static final String JVM="-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC";
    private static final String KOTLIN="-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC";
    private static final String GRADLE="9.9.4";
    private static final String CLIENT_SHA="cc00dd4aa40db164e88d4ba0720fed80a49d465fdf13a2535ee15e8b770fd376";
    private static final String FIXTURE_SHA="c5cc46dce5d582ee791bab54ac8ba9ab686d60d4216b160078ac283e00918e10";
    private static final Pattern STORE=Pattern.compile("Store entry ([a-f0-9]{32}) in local build cache");
    private static final Set<String> PROHIBITED=Set.of("NUVIO_ANDROID_DISTRIBUTION","NUVIO_IOS_DISTRIBUTION",
        "NUVIO_SUPABASE_URL","NUVIO_SUPABASE_ANON_KEY","NUVIO_SUPABASE_FALLBACK_URL","SENTRY_DSN","TMDB_API_KEY",
        "TRAKT_CLIENT_ID","SIMKL_CLIENT_ID","MDBLIST_CLIENT_ID","PREMIUMIZE_CLIENT_ID","OMDB_API_KEY",
        "INTRODB_API_URL","IMDB_RATINGS_API_BASE_URL","IMDB_TAPFRAME_API_BASE_URL","CONTRIBUTIONS_URL",
        "SUPPORTERS_WALL_URL","DONATIONS_BASE_URL","DONATIONS_DONATE_URL","NUVIO_LOCAL_PROPERTIES_BASE64",
        "LOCAL_PROPERTIES_BASE64","RELEASE_PROPERTIES_BASE64",
        "PUBLIC_ARTIFACT_READ_TOKEN","GH_TOKEN","GITHUB_TOKEN","ACTIONS_RUNTIME_TOKEN","ACTIONS_ID_TOKEN_REQUEST_TOKEN","ACTIONS_ID_TOKEN_REQUEST_URL","ACTIONS_CACHE_URL","ACTIONS_RESULTS_URL","ACTIONS_RUNTIME_URL","GRADLE_ENCRYPTION_KEY","SENTRY_AUTH_TOKEN","SENTRY_ORG","SENTRY_PROJECT","RELEASE_KEYSTORE_BASE64","NUVIO_RELEASE_KEYSTORE_BASE64","KEYSTORE_PASSWORD","KEY_PASSWORD","SIGNING_KEY_ALIAS","NUVIO_RELEASE_STORE_FILE");

    private static void require(boolean valid,String message)throws IOException{if(!valid)throw new IOException(message);}
    private static Path canonical(String value)throws IOException{
        require(value!=null&&!value.isBlank(),"Missing canonical path");
        Path p=Path.of(value).toAbsolutePath().normalize();
        require(p.equals(p.toRealPath()),"Noncanonical witness path");return p;
    }
    private static String hash(Path path,long limit)throws IOException,NoSuchAlgorithmException{
        require(path.equals(path.toRealPath())&&Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)&&Files.size(path)<=limit,"Invalid bounded hash input");
        var md=MessageDigest.getInstance("SHA-256");long size=0;
        try(InputStream in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){
            byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){size+=n;require(size<=limit,"Hash input limit");md.update(b,0,n);}
        }
        return HexFormat.of().formatHex(md.digest());
    }
    private static void writePrivate(Path p,String text)throws IOException{
        var attrs=PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"));
        try(SeekableByteChannel w=Files.newByteChannel(p,Set.of(StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS),attrs)){
            ByteBuffer data=ByteBuffer.wrap(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            while(data.hasRemaining())w.write(data);
        }
    }

    static boolean nonCompilerScope(String path){
        if(path.equals(":test")||path.startsWith(":buildSrc:test")||path.startsWith(":androidApp:")||path.startsWith(":baselineProfile:"))return true;
        if(!path.startsWith(":composeApp:"))return false;
        String name=path.substring(":composeApp:".length());
        return name.startsWith("test")||name.contains("Test")||name.equals("generateHostAppVersionBackend");
    }

    /** Generic display name is a pinned routing clue, never a cache trust decision. */
    static final class Witness implements org.gradle.tooling.events.ProgressListener {
        private int stores,compiles;private String key;private boolean valid=true,compileFresh,unexpectedTask;
        @Override public synchronized void statusChanged(org.gradle.tooling.events.ProgressEvent event){
            try{
            if(!(event instanceof FinishEvent finish))return;
            OperationDescriptor descriptor=event.getDescriptor();
            if(descriptor instanceof TaskOperationDescriptor task){
                boolean fresh=finish.getResult() instanceof TaskSuccessResult result&&!result.isFromCache()&&!result.isUpToDate();
                if(task.getTaskPath().equals(COMPILE)){compiles++;compileFresh=fresh;}
                String path=task.getTaskPath();
                if(nonCompilerScope(path))unexpectedTask=true;
                return;
            }
            // First determine exact ancestor task, then inspect its bounded display string.
            String owner=null;int depth=0;
            for(OperationDescriptor parent=descriptor.getParent();parent!=null&&depth++<64;parent=parent.getParent()){
                if(parent instanceof TaskOperationDescriptor task){owner=task.getTaskPath();break;}
            }
            if(!COMPILE.equals(owner))return;
            String name=descriptor.getDisplayName();
            if(name==null||name.length()>128)return;
            Matcher match=STORE.matcher(name);
            if(!match.matches())return;
            stores++;key=match.group(1);valid&=finish.getResult() instanceof SuccessResult;
            }catch(RuntimeException ignored){valid=false;}
        }
        synchronized String rejection(){
            if(unexpectedTask)return "NONCOMPILER_TASK";
            if(compiles!=1||!compileFresh)return "NOT_FRESH";
            if(stores!=1)return "STORE_COUNT";
            if(!valid)return "STORE_RESULT";
            return "NONE";
        }
        synchronized Optional<String> key(){
            return valid&&stores==1&&compiles==1&&compileFresh&&!unexpectedTask?Optional.of(key):Optional.empty();
        }
    }

    public static void main(String[] args) {
        int status=1;
        try{status=launch(args);}catch(Exception e){System.err.println("PUBLIC_HOST_TOOLING_WITNESS=PRECONDITION_FAILED");}
        if(status!=0)System.exit(status);
    }
    private static int launch(String[] args)throws Exception{
        Map<String,String> environment=new HashMap<>(System.getenv());
        // Research explicitly selected, not an ordinary PR/push route.
        require(args.length==1&&"1".equals(environment.get("NUVIO_PUBLIC_HOST_TOOLING_WITNESS"))&&
            "true".equals(environment.get("GITHUB_ACTIONS"))&&"push".equals(environment.get("GITHUB_EVENT_NAME"))&&
            "jeff25steve/NuvioMobile-Enhanced-test".equals(environment.get("GITHUB_REPOSITORY"))&&
            "refs/heads/research/public-host-tooling-compile-20270102".equals(environment.get("GITHUB_REF")),"Wrong public host research context");
        require(Collections.disjoint(PROHIBITED,environment.keySet())&&!environment.containsKey("NUVIO_PUBLIC_HOST_WITNESS_DIR"),"Unexpected runtime environment");
        require(JVM.equals(environment.get("HOST_GRADLE_JVMARGS"))&&"2".equals(environment.get("GRADLE_MAX_WORKERS")),"Host flags drift");
        Path root=canonical(environment.get("GITHUB_WORKSPACE"));
        require(root.equals(canonical(".")),"Wrong host source");
        require(hash(root.resolve("local.properties"),1024).equals(FIXTURE_SHA),"Wrong public host fixture");
        Path java=canonical(environment.get("JAVA_HOME"));
        require(java.equals(canonical(System.getProperty("java.home")))&&"27.0.1.1".equals(System.getProperty("java.version"))&&"Eclipse Adoptium".equals(System.getProperty("java.vendor")),"Wrong pinned JDK");
        Path guh=canonical(environment.getOrDefault("GRADLE_USER_HOME",environment.get("HOME")+"/.gradle"));
        Path installation=canonical(args[0]);
        Path dist=guh.resolve("wrapper/dists/gradle-"+GRADLE+"-bin");
        require(installation.getFileName().toString().equals("gradle-"+GRADLE)&&installation.getParent().getParent().equals(dist),"Wrong wrapper installation");
        Path client=installation.resolve("lib/gradle-tooling-api-"+GRADLE+".jar");
        require(client.equals(Path.of(GradleConnector.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath())&&
            hash(client,16*1024*1024).equals(CLIENT_SHA),"Wrong Tooling API client");
        // Existing wrapper validation/verified ./gradlew --version is a prerequisite.
        Path wrapperPath=root.resolve("gradle/wrapper/gradle-wrapper.properties");
        require(wrapperPath.equals(wrapperPath.toRealPath())&&Files.size(wrapperPath)<=65536,"Wrong wrapper properties path");
        String wrapper=Files.readString(wrapperPath);
        require(wrapper.lines().anyMatch(x->x.equals("distributionSha256Sum=b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b"))&&
            wrapper.lines().anyMatch(x->x.equals("distributionUrl=https\\://services.gradle.org/distributions/gradle-9.9.4-bin.zip")),"Wrapper pin drift");
        Path temp=canonical(environment.get("RUNNER_TEMP"));
        Path witness=temp.resolve("nuvio-public-host-tooling-witness");
        require(!witness.startsWith(root)&&!witness.startsWith(guh),"Witness must remain outside project/cache");
        Files.createDirectory(witness,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        environment.put("NUVIO_PUBLIC_HOST_WITNESS_DIR",witness.toString());
        var cancellation=GradleConnector.newCancellationTokenSource();
        Thread hook=new Thread(cancellation::cancel,"public-host-tooling-cancel");Runtime.getRuntime().addShutdownHook(hook);
        var capture=new Witness();
        try(ProjectConnection connection=GradleConnector.newConnector().useInstallation(installation.toFile()).forProjectDirectory(root.toFile()).useGradleUserHomeDir(guh.toFile()).connect()){
            BuildLauncher launcher=connection.newBuild().forTasks(COMPILE)
                .withArguments("-Pnuvio.android.distribution=playstore","-Pnuvio.ios.distribution=appstore","--configuration-cache",
                    "--init-script","scripts/gradle/host-test-outcome.init.gradle",
                    "--init-script","scripts/gradle/host-tooling-passive-witness.init.gradle",
                    "-Dorg.gradle.jvmargs="+JVM,"-Dorg.gradle.vfs.watch=false","-Pkotlin.daemon.jvmargs="+KOTLIN,
                    "--max-workers=2","--configure-on-demand","--stacktrace","--profile","--console=plain")
                .setJavaHome(java.toFile()).setEnvironmentVariables(environment).setStandardInput(System.in)
                .setStandardOutput(System.out).setStandardError(System.err).setColorOutput(false)
                .withCancellationToken(cancellation.token())
                .addProgressListener(capture,EnumSet.of(OperationType.TASK,OperationType.GENERIC));
            launcher.run();
        }catch(UnsupportedBuildArgumentException e){System.err.println("PUBLIC_HOST_TOOLING_WITNESS=UNSUPPORTED_FLAG");return 2;}
         catch(BuildCancelledException e){System.err.println("PUBLIC_HOST_TOOLING_WITNESS=CANCELLED");return 130;}
         catch(GradleConnectionException e){System.err.println("PUBLIC_HOST_TOOLING_WITNESS=BUILD_FAILED");return 1;}
        finally {try{Runtime.getRuntime().removeShutdownHook(hook);}catch(IllegalStateException shuttingDown){/* shutdown already owns cancellation */}}
        // A compiler-only witness is not a host-test verdict; prior host evidence is separate.
        Optional<String> key=capture.key();
        if(key.isEmpty()){
            System.err.println("PUBLIC_HOST_TOOLING_WITNESS=UNAVAILABLE_"+capture.rejection());
            return 2;
        }
        try{
            Path roots=witness.resolve("roots.json");
            if(!Files.isRegularFile(roots,LinkOption.NOFOLLOW_LINKS)||!roots.equals(roots.toRealPath())||Files.size(roots)>16384){
                System.err.println("PUBLIC_HOST_TOOLING_WITNESS=UNAVAILABLE_ROOTS");
                return 2;
            }
            writePrivate(witness.resolve("event.json"),"{\"schema\":1,\"task\":\""+COMPILE+"\",\"key\":\""+key.get()+"\",\"freshStore\":true}\n");
            System.out.println("PUBLIC_HOST_TOOLING_STAGE=FRESH_COMPILER_STORE_WITNESSED");
        }catch(IOException|RuntimeException ignored){System.err.println("PUBLIC_HOST_TOOLING_WITNESS=UNAVAILABLE_RECEIPT");return 2;}
        return 0;
    }
}
