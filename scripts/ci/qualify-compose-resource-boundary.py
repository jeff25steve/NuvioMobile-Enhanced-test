#!/usr/bin/env python3
"""Qualification only: isolate stable generated Compose resources from cold app Kotlin."""
import argparse
import collections
import hashlib
import json
import os
import pathlib
import re
import shutil
import subprocess
import tempfile
import time
import unittest

PACKAGE="nuvio.composeapp.generated.resources"
MODULE="appResources"
SETTINGS_SHA="d9894f55b436b1cc38a1476b4310e20df956635f0a8be030f9dc0ed82b5b10ce"
APP_SHA="55b129eed73f31cf6ab98c8b698a3ebe084eab14ed11024e437336e4dc885776"

class QualificationError(RuntimeError):pass

RESOURCE_SOURCES=("commonMain","iosMain")
RESOURCE_PREFIX=PACKAGE.replace(".","/")+"/"


def hash_file(path):
    if not path.is_file() or path.is_symlink():raise QualificationError("Expected regular resource or class file")
    with path.open("rb") as stream:return hashlib.file_digest(stream,"sha256").hexdigest()


def manifest(base):
    if not base.is_dir() or base.is_symlink():raise QualificationError("Missing or unsafe resource output directory")
    result={};total=0
    for p in sorted(base.rglob("*")):
        if p.is_symlink():raise QualificationError("Symlink outside resource identity contract")
        if p.is_file():
            total+=p.stat().st_size
            if len(result)>50000 or total>1024*1024*1024:raise QualificationError("Resource manifest outside bounds")
            result[p.relative_to(base).as_posix()]=hash_file(p)
    return result


def source_resources(module):
    result={}
    for source in RESOURCE_SOURCES:
        for name,value in manifest(module/"src"/source/"composeResources").items():
            result[source+"/"+name]=value
    return result


def install_boundary(root):
    settings=root/"settings.gradle.kts";app=root/"composeApp/build.gradle.kts";mod=root/MODULE
    if mod.exists() or mod.is_symlink() or hash_file(settings)!=SETTINGS_SHA or hash_file(app)!=APP_SHA:
        raise QualificationError("Unexpected module or exact build script identity")
    old=source_resources(root/"composeApp")
    text=app.read_text()
    if text.count("generateResClass = always")!=1 or text.count("implementation(libs.compose.components.resources)")!=1:
        raise QualificationError("Unexpected resource Gradle anchor")
    mod.mkdir()
    backup=mod/".qualification-backup";backup.mkdir()
    shutil.copyfile(settings,backup/"settings.gradle.kts")
    shutil.copyfile(app,backup/"composeApp.gradle.kts")
    settings.write_text(settings.read_text()+'\ninclude(":appResources")\n')
    app.write_text(text.replace("generateResClass = always","generateResClass = never").replace(
        "implementation(libs.compose.components.resources)",
        'implementation(libs.compose.components.resources)\n            api(project(":appResources"))'))
    (mod/"build.gradle.kts").write_text("""
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

compose.resources {
    generateResClass = always
    publicResClass = true
    packageOfResClass = "nuvio.composeapp.generated.resources"
}

kotlin {
    android {
        namespace = "com.nuvio.app.resources"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        androidResources.enable = true
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
    }
    iosArm64()
    iosSimulatorArm64()
    sourceSets {
        commonMain.dependencies {
            api(libs.compose.components.resources)
            implementation(libs.compose.runtime)
        }
    }
}
""".lstrip())
    for source in RESOURCE_SOURCES:
        destination=mod/"src"/source/"composeResources"
        destination.parent.mkdir(parents=True)
        shutil.move(root/"composeApp/src"/source/"composeResources",destination)
    if source_resources(mod)!=old:raise QualificationError("Resource source bytes changed during move")
    return old


def restore_boundary(root):
    mod=root/MODULE
    if not mod.is_dir() or mod.is_symlink():raise QualificationError("Missing research module for restoration")
    backup=mod/".qualification-backup"
    for source in RESOURCE_SOURCES:
        original=root/"composeApp/src"/source/"composeResources"
        moved=mod/"src"/source/"composeResources"
        if moved.is_dir() and not original.exists():shutil.move(moved,original)
    for old,target,expected in ((backup/"settings.gradle.kts",root/"settings.gradle.kts",SETTINGS_SHA),
                                (backup/"composeApp.gradle.kts",root/"composeApp/build.gradle.kts",APP_SHA)):
        if hash_file(old)!=expected:raise QualificationError("Research backup identity changed")
        shutil.copyfile(old,target)
    shutil.rmtree(mod)


# KotlinPoet wraps declarations at a character limit: switching from
# internal to public changes line breaks even when all other tokens agree.
# Retain literal contents and token boundaries; never strip whitespace inside
# resource strings. Class and prepared-asset identity remain separate gates.
TOKEN=re.compile('"""[\\s\\S]*?"""|"(?:\\\\.|[^"\\\\])*"|\'(?:\\\\.|[^\'\\\\])*\'|//[^\\n]*|/\\*[\\s\\S]*?\\*/|[A-Za-z_][A-Za-z0-9_]*|[0-9]+|[^\\s]')
def generated_tokens(data):
    normalized=re.sub(r"(?m)^(\s*)(?:internal|public)\s+(?=(?:(?:expect|actual)\s+)?(?:val|var|fun|object|class)\b)",r"\1",data)
    return TOKEN.findall(normalized)

def generated_token_digest(data):
    return hashlib.sha256(json.dumps(generated_tokens(data),ensure_ascii=False,separators=(",",":")).encode()).hexdigest()

def generated_sources(module):
    folder=module/"build/generated/compose/resourceGenerator/kotlin"
    if not folder.is_dir():raise QualificationError("Expected generated resource accessor source tree")
    result={};size=0;lines=0;blank_lines=0;visibility_lines=0;published_api=0
    for p in sorted(folder.rglob("*.kt")):
        if p.is_symlink() or p.stat().st_size>8*1024*1024:raise QualificationError("Unsafe generated accessor")
        data=p.read_text(encoding="utf-8");size+=len(data.encode());lines+=len(data.splitlines())
        # Only the supported visibility change, not resource identities or code.
        normalized=re.sub(r"(?m)^(\s*)(?:internal|public)\s+(?=(?:(?:expect|actual)\s+)?(?:val|var|fun|object|class)\b)",r"\1",data)
        blank_lines+=sum(not line.strip() for line in normalized.splitlines())
        visibility_lines+=len(re.findall(r"(?m)^\s*(?:internal|public)\s+(?=(?:(?:expect|actual)\s+)?(?:val|var|fun|object|class)\b)",data))
        published_api+=len(re.findall(r"(?m)^\s*@PublishedApi\b",data))
        # Ignore formatting-only blank lines; all nonblank generated code and
        # resource identities still compare after declaration visibility normalization.
        result[p.relative_to(folder).as_posix()]=generated_token_digest(data)
    if len(result)<10:raise QualificationError("Incomplete generated accessor source tree")
    return result,{"generated_source_files":len(result),"generated_source_bytes":size,"generated_source_lines":lines,"blank_lines":blank_lines,"declaration_visibility_lines":visibility_lines,"published_api_lines":published_api}


def compiler_classes(module):
    base=module/"build/classes/kotlin/android/main"
    if not base.is_dir():raise QualificationError("Missing Android compiler output")
    app={};resources={}
    for p in sorted(base.rglob("*.class")):
        key=p.relative_to(base).as_posix()
        (resources if key.startswith(RESOURCE_PREFIX) else app)[key]=hash_file(p)
    return app,resources


def profile_duration(text,task,expected_state=""):
    rows=re.findall(re.escape(task)+r'</td>\s*<td class="numeric">([^<]+)</td>\s*<td>([^<]*)</td>',text)
    if len(rows)!=1 or rows[0][1].strip()!=expected_state:
        raise QualificationError("Unexpected actual Gradle task profile state")
    value=rows[0][0]
    m=re.fullmatch(r"(?:(\d+)h\s*)?(?:(\d+)m\s*)?([0-9.]+)s",value)
    if not m:raise QualificationError("Unexpected task duration")
    return round((int(m[1] or 0)*3600+int(m[2] or 0)*60+float(m[3]))*1000)


def build(root,label,tasks):
    profiles=root/"build/reports/profile";before=set(profiles.glob("profile-*.html"))
    command=["./gradlew",*tasks,"-Pnuvio.android.distribution=playstore","-Pnuvio.ios.distribution=appstore",
        "--no-build-cache","--configuration-cache","--configure-on-demand","--max-workers=2","--console=plain","--profile","--stacktrace",
        "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
        "-Dorg.gradle.vfs.watch=false",
        "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC"]
    start=time.monotonic()
    with tempfile.TemporaryFile(mode="w+b") as output:
        run=subprocess.run(command,cwd=root,stdout=output,stderr=subprocess.STDOUT,check=False,timeout=1200)
        elapsed=round((time.monotonic()-start)*1000)
        if output.tell()>64*1024*1024:raise QualificationError("Unexpected log size")
        output.seek(0);log=output.read().decode("utf-8",errors="replace")
        print(json.dumps({"stage":label,"gradle_exit":run.returncode,"duration_ms":elapsed,
           "unresolved_reference":"Unresolved reference" in log,"missing_resource":"MissingResourceException" in log,
           "compiler_ir_failure":"EXPECT_ACTUAL_IR_MISMATCH" in log,"oom":"OutOfMemoryError" in log,
           "dependency_failure":"Could not resolve" in log},sort_keys=True),flush=True)
        if run.returncode:
            print(json.dumps({"stage":label,**failure_shape(log)},sort_keys=True),flush=True)
            raise QualificationError("Actual boundary build failed")
    after=set(profiles.glob("profile-*.html"))-before
    if len(after)!=1:raise QualificationError("Expected exact new Gradle profile")
    return elapsed,after.pop().read_text()


def generate_only(root,module):
    # The exact generator tasks observed in the actual Android compile graph
    # (52011680900), not a whole compiler invocation just to inspect source.
    tasks=[f":{module}:"+name for name in (
        "generateResourceAccessorsForAndroidMain","generateResourceAccessorsForCommonMain",
        "generateActualResourceCollectorsForAndroidMain","generateComposeResClass",
        "generateExpectResourceCollectorsForCommonMain","generateAndroidMainEmptyResourceFiles")]
    build(root,"generator_only_"+module,tasks)
    return generated_sources(root/module),manifest(root/module/"build/generated/compose/resourceGenerator/preparedResources")

def token_diagnostic(original,candidate):
    # Only bounded public identifiers/punctuation from generated resource code.
    # Literal and comment content is never logged. Report the first mismatch
    # location instead of dumping the generated source.
    old=generated_tokens(original.read_text());new=generated_tokens(candidate.read_text())
    first=next((i for i,(a,b) in enumerate(zip(old,new)) if a!=b),min(len(old),len(new)))
    def safe(token):
        if re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]{0,80}|[.(){}<>,:;=@?*]",token):return token
        return "<token-length-"+str(len(token))+">"
    return {"original_token_count":len(old),"candidate_token_count":len(new),"first_index":first,
            "original_window":[safe(t) for t in old[max(0,first-3):first+6]],
            "candidate_window":[safe(t) for t in new[max(0,first-3):first+6]]}

def check_generator_boundary(root):
    (base,base_metrics),assets=generate_only(root,"composeApp")
    try:
        install_boundary(root)
        (candidate,new_metrics),new_assets=generate_only(root,MODULE)
        result={"stage":"generator_token_preflight","generated_token_identity":base==candidate,
            "prepared_resource_identity":assets==new_assets,"token_difference_files":sum(base[k]!=candidate[k] for k in set(base)&set(candidate)),
            "path_delta":len(set(base)^set(candidate)),"original_lines":base_metrics["generated_source_lines"],"candidate_lines":new_metrics["generated_source_lines"]}
        print(json.dumps(result,sort_keys=True),flush=True)
        if base!=candidate or assets!=new_assets:
            for path in sorted(k for k in set(base)&set(candidate) if base[k]!=candidate[k])[:8]:
                original=root/"composeApp/build/generated/compose/resourceGenerator/kotlin"/path
                candidate_file=root/MODULE/"build/generated/compose/resourceGenerator/kotlin"/path
                print(json.dumps({"generated_file":path,**token_diagnostic(original,candidate_file)},sort_keys=True),flush=True)
            raise QualificationError("Actual generated token or resource identity not qualified; no cold compile")
    finally:
        if (root/MODULE/".qualification-backup").is_dir():restore_boundary(root)

def reverse_pair(root):
    """Boundary first; independent original monolith second on same runner."""
    check_generator_boundary(root)
    try:
        install_boundary(root)
        module_ms,module_profile=build(root,"reverse_resource_module",[":appResources:compileAndroidMain"])
        module_task=profile_duration(module_profile,":appResources:compileAndroidMain")
        candidate_gen,new_metrics=generated_sources(root/MODULE)
        candidate_assets=manifest(root/MODULE/"build/generated/compose/resourceGenerator/preparedResources")
        other,candidate_resource=compiler_classes(root/MODULE)
        if other or not candidate_resource:raise QualificationError("Unexpected reverse resource class output")
        app_ms,app_profile=build(root,"reverse_cold_app_warm_resource",[":composeApp:compileAndroidMain"])
        app_task=profile_duration(app_profile,":composeApp:compileAndroidMain")
        profile_duration(app_profile,":appResources:compileAndroidMain","UP-TO-DATE")
        candidate_app,unexpected=compiler_classes(root/"composeApp")
        if unexpected or not candidate_app:raise QualificationError("Unexpected reverse consumer class output")
        print(json.dumps({"stage":"reverse_boundary_metrics","resource_task_ms":module_task,"app_task_ms":app_task,
            "app_classes":len(candidate_app),"resource_classes":len(candidate_resource),**new_metrics},sort_keys=True),flush=True)
    finally:
        if (root/MODULE/".qualification-backup").is_dir():restore_boundary(root)
    base_ms,base_profile=build(root,"reverse_original_monolith",[":composeApp:clean",":composeApp:compileAndroidMain"])
    base_task=profile_duration(base_profile,":composeApp:compileAndroidMain")
    base_gen,base_metrics=generated_sources(root/"composeApp")
    base_assets=manifest(root/"composeApp/build/generated/compose/resourceGenerator/preparedResources")
    base_app,base_resource=compiler_classes(root/"composeApp")
    flags={"generated_token_identity":base_gen==candidate_gen,"prepared_resource_identity":base_assets==candidate_assets,
        "resource_inventory_exact":set(base_resource)==set(candidate_resource),"app_class_bytes_exact":base_app==candidate_app}
    print(json.dumps({"stage":"reverse_original_metrics","original_task_ms":base_task,"app_classes":len(base_app),
        "resource_classes":len(base_resource),**base_metrics,**flags},sort_keys=True),flush=True)
    if not all(flags.values()):raise QualificationError("Reverse consumer or resource identity differed")
    print(json.dumps({"order":"boundary-first","exact_consumer_classes":len(base_app),"resource_task":"UP-TO-DATE",
        "original_cold_task_ms":base_task,"stable_boundary_app_task_ms":app_task,"observed_task_ms_saved":base_task-app_task,
        "original_invocation_ms":base_ms,"new_invocation_ms":app_ms,"resource_module_initial_ms":module_ms},sort_keys=True),flush=True)

def execute(root, diagnose=False, reverse=False):
    if os.environ.get("GITHUB_ACTIONS")!="true" or (root/"local.properties").exists() or (root/"local.properties").is_symlink():
        raise QualificationError("Expected fresh isolated synthetic Actions checkout")
    if subprocess.check_output(["git","status","--porcelain","--untracked-files=no"],cwd=root):
        raise QualificationError("Tracked checkout not clean")
    subprocess.run(["python3","scripts/ci/prepare-host-runtime-properties.py"],cwd=root,check=True)
    old=source_resources(root/"composeApp")
    print(json.dumps({"exact_resource_source_files":len(old)}),flush=True)
    if diagnose:
        try:
            install_boundary(root)
            elapsed,profile=build(root,"isolated_module_first",[":appResources:compileAndroidMain"])
            task_ms=profile_duration(profile,":appResources:compileAndroidMain")
            generated,metrics=generated_sources(root/MODULE)
            app,resource=compiler_classes(root/MODULE)
            if app or not resource:raise QualificationError("Unexpected isolated resource compiler output")
            print(json.dumps({"stage":"isolated_module_first","resource_task_ms":task_ms,
                "resource_classes":len(resource),**metrics,"invocation_ms":elapsed},sort_keys=True),flush=True)
        finally:
            if (root/MODULE/".qualification-backup").is_dir():restore_boundary(root)
            (root/"local.properties").unlink(missing_ok=True)
        return
    if reverse:
        try:reverse_pair(root)
        finally:(root/"local.properties").unlink(missing_ok=True)
        return
    check_generator_boundary(root)
    base_ms,base_profile=build(root,"original_monolith",[":composeApp:compileAndroidMain"])
    base_task=profile_duration(base_profile,":composeApp:compileAndroidMain")
    base_gen,base_metrics=generated_sources(root/"composeApp")
    base_assets=manifest(root/"composeApp/build/generated/compose/resourceGenerator/preparedResources")
    base_app,base_resource=compiler_classes(root/"composeApp")
    if not base_app or not base_resource:raise QualificationError("Expected baseline app and generated class output")
    print(json.dumps({"stage":"original_metrics","kotlin_task_ms":base_task,"app_classes":len(base_app),
                      "resource_classes":len(base_resource),"prepared_files":len(base_assets),**base_metrics},sort_keys=True),flush=True)
    installed=False
    try:
        install_boundary(root);installed=True
        module_ms,module_profile=build(root,"resource_module",[":composeApp:clean",":appResources:compileAndroidMain"])
        module_task=profile_duration(module_profile,":appResources:compileAndroidMain")
        new_gen,new_metrics=generated_sources(root/MODULE)
        new_assets=manifest(root/MODULE/"build/generated/compose/resourceGenerator/preparedResources")
        other,new_resource=compiler_classes(root/MODULE)
        flags={"generated_source_identity":base_gen==new_gen,"prepared_resource_identity":base_assets==new_assets,
               "resource_class_inventory_equal":set(base_resource)==set(new_resource),
               "resource_class_bytes_equal":base_resource==new_resource,
               "generated_path_delta":len(set(base_gen)^set(new_gen)),
               "generated_token_differences":sum(base_gen[k]!=new_gen[k] for k in set(base_gen)&set(new_gen))}
        print(json.dumps({"stage":"resource_module_metrics","kotlin_task_ms":module_task,"resource_classes":len(new_resource),
                          "prepared_files":len(new_assets),**new_metrics,**flags},sort_keys=True),flush=True)
        if other or not all(flags[k] for k in ("generated_source_identity","prepared_resource_identity","resource_class_inventory_equal")):
            raise QualificationError("Stable resource boundary identity not qualified")
        app_ms,app_profile=build(root,"cold_app_warm_resource",[":composeApp:compileAndroidMain"])
        app_task=profile_duration(app_profile,":composeApp:compileAndroidMain")
        profile_duration(app_profile,":appResources:compileAndroidMain","UP-TO-DATE")
        new_app,unexpected=compiler_classes(root/"composeApp")
        if unexpected or base_app!=new_app:
            print(json.dumps({"consumer_class_inventory_delta":len(set(base_app)^set(new_app)),
                              "consumer_class_byte_differences":sum(base_app[k]!=new_app[k] for k in set(base_app)&set(new_app))}),flush=True)
            raise QualificationError("Consumer app class output differed")
        print(json.dumps({"exact_consumer_classes":len(new_app),"resource_task":"UP-TO-DATE",
                          "original_cold_task_ms":base_task,"stable_boundary_app_task_ms":app_task,
                          "observed_task_ms_saved":base_task-app_task,"old_invocation_ms":base_ms,
                          "new_invocation_ms":app_ms,"resource_module_initial_ms":module_ms}),flush=True)
    finally:
        if installed or (root/MODULE/".qualification-backup").is_dir():restore_boundary(root)
        (root/"local.properties").unlink(missing_ok=True)

def failure_shape(log):
    # Synthetic compilation only. Publish fixed diagnostic categories and
    # build-script coordinates, never raw compiler text or property values.
    tags = {
        "script_compilation": "Script compilation error",
        "plugin_application": "Failed to apply plugin",
        "task_not_found": "Cannot locate tasks that match",
        "task_execution": "Execution failed for task",
        "configuration_cache": "Configuration cache problems found",
        "daemon_disappeared": "Gradle build daemon disappeared",
        "compiler_daemon": "Could not connect to Kotlin compile daemon",
        "compiler_error": "Compilation error",
        "duplicate_resource": "Duplicate resource",
        "jvm_target_mismatch": "Inconsistent JVM-target compatibility",
        "configuration_failure": "A problem occurred configuring project",
        "project_accessors": "Type-safe project accessors",
        "resource_generation": "generateResourceAccessors",
        "missing_sdk": "SDK location not found",
        "missing_dependency": "No matching variant",
        "cannot_infer": "Cannot infer a type",
        "unresolved_reference": "Unresolved reference",
        "expect_actual": "has no actual declaration",
        "compose_runtime_missing": "Compose Runtime to be on the class path",
        "compose_runtime_version": "IncompatibleComposeRuntimeVersionException",
        "cannot_access_class": "Cannot access class",
        "cannot_access_symbol": "Cannot access",
        "compiler_backend_error": "Backend Internal error",
        "method_too_large": "Method too large",
        "code_too_large": "Code too large",
        "incompatible_metadata": "incompatible version of Kotlin",
        "kotlin_compiler_daemon_crash": "Daemon compilation failed",
        "compilation_cancelled": "Compilation was canceled",
        "kotlin_compiler_crash": "Internal compiler error",
        "java_version": "Unsupported class file major version",
        "missing_kotlin_stdlib": "Cannot access built-in declaration",
        "bad_class_file": "Bad class file",
        "jvm_target_not_supported": "Unknown JVM target",
        "compiler_execution_failure": "CompilationErrorException",
        "kotlin_daemon_connection": "DaemonCrashedException",
        "generated_method_error": "too many parameters",
        "inconsistent_module": "different module",
        "illegal_access": "IllegalAccessError",
        "no_class_def": "NoClassDefFoundError",
        "unrecognized_plugin_option": "Unsupported plugin option",
        "no_such_method": "NoSuchMethodError",
    }
    coords = sorted(set((int(line), int(col)) for line,col in re.findall(
        r"appResources/build\.gradle\.kts:(\d+):(\d+)",log)))[:20]
    tasks = sorted(set(re.findall(r"Execution failed for task '(:appResources:[A-Za-z0-9_]+|:composeApp:clean)'",log)))[:20]
    # Exact fixed public API identifiers only; useful when DSL compilation failed.
    identifiers = [name for name in ("publicResClass", "packageOfResClass", "generateResClass", "androidResources",
        "minorApiLevel", "compilerOptions", "jvmTarget", "iosArm64", "iosSimulatorArm64")
        if re.search(r"Unresolved reference[.: ]+['\"]?"+re.escape(name)+r"\b",log)]
    # Fixed public JVM/Kotlin/Gradle exception class names only, never messages.
    exception_names=sorted(set(re.findall(r"(?:Caused by: |^e: |^\s*Caused by: )((?:java\.lang|org\.jetbrains\.kotlin|org\.gradle|org\.objectweb\.asm|androidx\.compose|com\.android)(?:\.[A-Za-z0-9_$]+)*\.(?:[A-Za-z0-9_$]*(?:Exception|Error)))\b",log,re.M)))[:30]
    return {"failure_categories":[k for k,v in tags.items() if v.lower() in log.lower()],"public_exception_types":exception_names,
        "module_script_coordinates":coords,"failed_module_tasks":tasks,"unresolved_fixed_api":identifiers}

class Tests(unittest.TestCase):
    def test_failure_shape_is_bounded_and_never_echoes_arbitrary_diagnostics(self):
        value=failure_shape("e: /tmp/appResources/build.gradle.kts:12:8 Unresolved reference: publicResClass\nExecution failed for task ':appResources:compileAndroidMain'\nsecret arbitrary text")
        self.assertEqual(value["module_script_coordinates"],[(12,8)])
        self.assertEqual(value["failed_module_tasks"],[":appResources:compileAndroidMain"])
        self.assertEqual(value["unresolved_fixed_api"],["publicResClass"])
        self.assertNotIn("secret",json.dumps(value))

    def test_generated_accessor_identity_only_ignores_visibility_and_blank_lines(self):
        with tempfile.TemporaryDirectory() as tmp:
            module=pathlib.Path(tmp)
            folder=module/"build/generated/compose/resourceGenerator/kotlin"
            folder.mkdir(parents=True)
            for i in range(10):
                (folder/f"res{i}.kt").write_text(f"internal val item{i} = {i}\n\n")
            original,_=generated_sources(module)
            for i in range(10):
                (folder/f"res{i}.kt").write_text(f"public val item{i} =\n {i}\n")
            self.assertEqual(original,generated_sources(module)[0])
            (folder/"res0.kt").write_text("public val item0 = 5\n")
            self.assertNotEqual(original,generated_sources(module)[0])
        self.assertNotEqual(generated_token_digest('internal val x = "a b"'),generated_token_digest('public val x = "ab"'))
        self.assertEqual(generated_token_digest("internal actual val Res.allDrawableResources: Map<String, DrawableResource>"),generated_token_digest("public actual val Res.allDrawableResources: Map<String, DrawableResource>"))
        self.assertEqual(generated_token_digest("internal expect val Res.allDrawableResources: Map<String, DrawableResource>"),generated_token_digest("public expect val Res.allDrawableResources: Map<String, DrawableResource>"))
        self.assertNotEqual(generated_token_digest("internal expect val Res.allDrawableResources: Map<String, DrawableResource>"),generated_token_digest("public actual val Res.allDrawableResources: Map<String, DrawableResource>"))

    def test_exact_source_boundary_moves_both_resource_source_sets(self):
        root=pathlib.Path(__file__).resolve().parents[2]
        with tempfile.TemporaryDirectory() as tmp:
            work=pathlib.Path(tmp)
            (work/"composeApp").mkdir()
            shutil.copyfile(root/"settings.gradle.kts",work/"settings.gradle.kts")
            shutil.copyfile(root/"composeApp/build.gradle.kts",work/"composeApp/build.gradle.kts")
            for source in ("commonMain","iosMain"):
                p=work/"composeApp/src"/source/"composeResources/values"
                p.mkdir(parents=True)
                (p/"strings.xml").write_text(source)
            old=source_resources(work/"composeApp")
            install_boundary(work)
            self.assertEqual(source_resources(work/MODULE),old)
            self.assertFalse((work/"composeApp/src/commonMain/composeResources").exists())
            self.assertIn("generateResClass = never",(work/"composeApp/build.gradle.kts").read_text())
            self.assertIn('api(project(":appResources"))',(work/"composeApp/build.gradle.kts").read_text())
            self.assertIn('packageOfResClass = "'+PACKAGE+'"',(work/MODULE/"build.gradle.kts").read_text())
            restore_boundary(work)
            self.assertEqual(source_resources(work/"composeApp"),old)
            self.assertEqual(hash_file(work/"composeApp/build.gradle.kts"),APP_SHA)

    def test_changed_build_script_rejected_before_resource_move(self):
        root=pathlib.Path(__file__).resolve().parents[2]
        with tempfile.TemporaryDirectory() as tmp:
            work=pathlib.Path(tmp)
            (work/"composeApp").mkdir()
            shutil.copyfile(root/"settings.gradle.kts",work/"settings.gradle.kts")
            (work/"composeApp/build.gradle.kts").write_text("wrong")
            with self.assertRaises(QualificationError):install_boundary(work)
            self.assertFalse((work/MODULE).exists())

if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    modes=parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--self-test",action="store_true")
    modes.add_argument("--run",action="store_true")
    modes.add_argument("--diagnose-module",action="store_true")
    modes.add_argument("--reverse",action="store_true")
    args=parser.parse_args()
    if args.self_test:unittest.main(argv=[__file__])
    else:
        try:execute(pathlib.Path(__file__).resolve().parents[2],diagnose=args.diagnose_module,reverse=args.reverse)
        except (QualificationError,OSError,subprocess.SubprocessError,ValueError) as error:
            parser.exit(1,"Resource boundary qualification failed: "+(str(error) if isinstance(error,QualificationError) else "command failed")+"\n")
