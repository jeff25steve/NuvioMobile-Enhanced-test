"""Research-only synthetic ABI fixtures and private stock command policy."""
import os, pathlib, stat, tempfile
P=pathlib.Path
TASK=":composeApp:compileAndroidMain"
PACKAGE_TASKS=(":androidApp:assembleFullBenchmarkRelease",":baselineProfile:assembleFullBenchmarkRelease")
# Match protected private wrapper's stock Kotlin behavior; --info is research diagnostic only.
STOCK_PRIVATE_FLAGS=(
 "--no-build-cache","--no-configuration-cache","--no-daemon",
 "-Pnuvio.runtimeConfig.phase=private","-Pnuvio.android.distribution=full","-Pnuvio.ios.distribution=appstore",
 "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
 "-Dorg.gradle.vfs.watch=false",
 "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
 "--max-workers=2","--stacktrace","--profile","--console=plain","--info",
)
FIELDS=(
 ("NUVIO_SUPABASE_URL","getSupabaseConfig_URL","https://stage-{x}.example.invalid"),
 ("NUVIO_SUPABASE_ANON_KEY","getSupabaseConfig_ANON_KEY","synthetic-stage-{x}-nonsecret"),
 ("NUVIO_SUPABASE_FALLBACK_URL","getSupabaseConfig_FALLBACK_URL","https://stage-{x}.example.invalid/fallback"),
 ("SENTRY_DSN","getSentryConfig_DSN","https://synthetic-stage-{x}@example.invalid/1"),
 ("TMDB_API_KEY","getTmdbConfig_API_KEY","synthetic-stage-{x}-tmdb"),
 ("TRAKT_CLIENT_ID","getTraktConfig_CLIENT_ID","synthetic-stage-{x}-trakt"),
 ("TRAKT_REDIRECT_URI","getTraktConfig_REDIRECT_URI","nuvio://auth/trakt?fixture=stage-{x}"),
 ("SIMKL_CLIENT_ID","getSimklConfig_CLIENT_ID","synthetic-stage-{x}-simkl"),
 ("SIMKL_REDIRECT_URI","getSimklConfig_REDIRECT_URI","nuvio://auth/simkl?fixture=stage-{x}"),
 ("SIMKL_APP_NAME","getSimklConfig_APP_NAME","synthetic-stage-{x}"),
 ("MDBLIST_CLIENT_ID","getMdbListConfig_CLIENT_ID","synthetic-stage-{x}-mdblist"),
 ("INTRODB_API_URL","getIntroDbConfig_URL","https://stage-{x}.example.invalid/intro"),
 ("IMDB_RATINGS_API_BASE_URL","getImdbEpisodeRatingsConfig_IMDB_RATINGS_API_BASE_URL","https://stage-{x}.example.invalid/imdb"),
 ("IMDB_TAPFRAME_API_BASE_URL","getImdbEpisodeRatingsConfig_IMDB_TAPFRAME_API_BASE_URL","https://stage-{x}.example.invalid/tapframe"),
 ("OMDB_API_KEY","getImdbEpisodeRatingsConfig_OMDB_API_KEY","synthetic-stage-{x}-omdb"),
 ("PREMIUMIZE_CLIENT_ID","getPremiumizeConfig_CLIENT_ID","synthetic-stage-{x}-premiumize"),
 ("CONTRIBUTIONS_URL","getCommunityConfig_CONTRIBUTIONS_URL","https://stage-{x}.example.invalid/contributors"),
 ("SUPPORTERS_WALL_URL","getCommunityConfig_SUPPORTERS_WALL_URL","https://stage-{x}.example.invalid/supporters"),
 ("DONATIONS_BASE_URL","getCommunityConfig_DONATIONS_BASE_URL","https://stage-{x}.example.invalid/donations"),
 ("DONATIONS_DONATE_URL","getCommunityConfig_DONATIONS_DONATE_URL","https://stage-{x}.example.invalid/donate"),
)
def check(ok):
 if not ok:raise ValueError("Synthetic Stage B contract rejected")
def fixture(label):
 check(label in ("a","b") and len(FIELDS)==20 and len({f[0] for f in FIELDS})==len({f[1] for f in FIELDS})==20)
 return ("NUVIO_ANDROID_DISTRIBUTION=full\nNUVIO_IOS_DISTRIBUTION=appstore\n"+"".join(f"{key}={value.format(x=label)}\n" for key,_,value in FIELDS)).encode("ascii")
def verify_fixture(root,label):
 root=P(root).absolute();check(root==root.resolve(strict=True));p=root/"local.properties"
 fd=os.open(p,os.O_RDONLY|os.O_NOFOLLOW)
 with os.fdopen(fd,"rb") as f:
  s=os.fstat(f.fileno());check(stat.S_ISREG(s.st_mode) and s.st_nlink==1 and s.st_uid==os.getuid() and stat.S_IMODE(s.st_mode)==0o600 and s.st_size==len(fixture(label)) and f.read(len(fixture(label))+1)==fixture(label))
def create_fixture(root,label):
 root=P(root).absolute();check(root==root.resolve(strict=True));p=root/"local.properties"
 fd=os.open(p,os.O_WRONLY|os.O_CREAT|os.O_EXCL|os.O_NOFOLLOW,0o600)
 with os.fdopen(fd,"wb") as f:f.write(fixture(label))
 verify_fixture(root,label)
def advance_fixture(root):
 root=P(root).absolute();verify_fixture(root,"a")
 fd,tmp=tempfile.mkstemp(prefix=".stage-b-fixture-",dir=root)
 try:
  with os.fdopen(fd,"wb") as f:f.write(fixture("b"))
  verify_fixture(root,"a")
  os.replace(tmp,root/"local.properties")
  verify_fixture(root,"b")
 finally:
  if os.path.lexists(tmp):os.unlink(tmp)
def task_args(mode):
 check(mode in ("compile","package"))
 return [*STOCK_PRIVATE_FLAGS,*(PACKAGE_TASKS if mode=="package" else (TASK,))]
