#!/usr/bin/env python3
"""Research-only natural compiler milestone admission; never publish APKs."""
import argparse
import collections
import hashlib
import json
import os
import pathlib
import re
import subprocess
import tempfile
import time
import unittest
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET

HOST_NAME="Research host milestone suite"
COMPILE_STEP="Cold main compiler milestone verified"
BASELINE_STEP="Enforce full fresh host baseline"
TASK_MAIN=":composeApp:compileAndroidMain"
TASK_TEST=":composeApp:compileAndroidHostTest"

class QualificationError(RuntimeError):
    pass

def step_state(job,name):
    steps=job.get("steps")
    if not isinstance(steps,list): return None
    matches=[x for x in steps if x.get("name")==name]
    if len(matches)>1:raise QualificationError("Ambiguous milestone step")
    if not matches:return None
    result=matches[0]
    return result.get("conclusion") if result.get("status")=="completed" else None


def admit(payload,run,attempt,head,mode):
    jobs=payload.get("jobs")
    if not isinstance(jobs,list) or len(jobs)>100 or payload.get("total_count")!=len(jobs):
        raise QualificationError("Incomplete exact attempt job inventory")
    matches=[job for job in jobs if job.get("name")==HOST_NAME]
    if not matches:return "pending"
    if len(matches)!=1: raise QualificationError("Ambiguous owning host job")
    job=matches[0]
    if (job.get("run_id")!=run or job.get("run_attempt")!=attempt or job.get("head_sha")!=head):
        raise QualificationError("Stale host job identity")
    marker=step_state(job,COMPILE_STEP)
    baseline=step_state(job,BASELINE_STEP)
    if job.get("status")=="completed":
        if job.get("conclusion")!="success" or baseline!="success":
            raise QualificationError("Full exact host baseline did not succeed")
        return "host_success"
    if marker not in (None,"success","skipped"):
        raise QualificationError("Actual compiler milestone failed")
    if baseline not in (None,"success"):
        raise QualificationError("Fresh host baseline failed")
    if mode=="start" and job.get("status")=="in_progress" and marker=="success":
        return "cold_marker"
    return "pending"


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,req,fp,code,msg,headers,newurl):
        return None


def await_host(mode):
    repo=os.environ.get("GITHUB_REPOSITORY","")
    head=os.environ.get("MILESTONE_EXPECTED_HEAD","")
    run_s=os.environ.get("GITHUB_RUN_ID","")
    attempt_s=os.environ.get("GITHUB_RUN_ATTEMPT","")
    token=os.environ.get("MILESTONE_READ_TOKEN","")
    if (not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+",repo) or
            not re.fullmatch(r"[0-9a-f]{40}",head) or not re.fullmatch(r"[1-9][0-9]*",run_s) or
            not re.fullmatch(r"[1-9][0-9]*",attempt_s) or not token):
        raise QualificationError("Missing exact run identity or read authorization")
    run,attempt=int(run_s),int(attempt_s)
    url=f"https://api.github.com/repos/{repo}/actions/runs/{run}/attempts/{attempt}/jobs?per_page=100"
    opener=urllib.request.build_opener(NoRedirect())
    start=time.monotonic(); deadline=start+(1200 if mode=="start" else 2700)
    transient=0
    while time.monotonic()<deadline:
        req=urllib.request.Request(url,headers={"Authorization":"Bearer "+token,
            "Accept":"application/vnd.github+json","X-GitHub-Api-Version":"2022-11-28",
            "User-Agent":"nuvio-milestone-qualification"})
        try:
            with opener.open(req,timeout=15) as result:
                data=result.read(4*1024*1024+1)
            if len(data)>4*1024*1024: raise QualificationError("Job inventory exceeds bounds")
            payload=json.loads(data);transient=0
        except urllib.error.HTTPError as error:
            if error.code not in (429,500,502,503,504):raise QualificationError("Exact run metadata request rejected")
            transient+=1
        except (urllib.error.URLError,TimeoutError):
            transient+=1
        else:
            state=admit(payload,run,attempt,head,mode)
            if state!="pending":
                print(json.dumps({"mode":mode,"observed":state,
                                  "wait_ms":round((time.monotonic()-start)*1000)},sort_keys=True),flush=True)
                return
        if transient>=4:raise QualificationError("Exact run metadata unavailable")
        time.sleep(10)
    raise QualificationError("Exact host milestone wait expired")


def class_manifest(root):
    base=root/"composeApp/build/classes/kotlin/android/main"
    if not base.is_dir() or base.is_symlink() or not base.resolve().is_relative_to(root.resolve()):
        raise QualificationError("Expected Android main class output")
    result={}
    for path in sorted(base.rglob("*")):
        if path.is_symlink():raise QualificationError("Unsafe class manifest entry")
        if path.is_file():
            with path.open("rb") as stream:
                result[path.relative_to(base).as_posix()]=hashlib.file_digest(stream,"sha256").hexdigest()
    if len(result)<1000:raise QualificationError("Expected substantial main compiler output")
    return result


def outcome(text,task):
    states=re.findall(r"(?m)^NUVIO_COMPILER_OUTCOME="+re.escape(task)
                      +r"=(EXECUTED|FROM-CACHE|UP-TO-DATE|FAILED|SKIPPED|UNKNOWN)$",text)
    if len(states)!=1:raise QualificationError("Missing or ambiguous actual compiler finish event")
    return states[0]


def run_host_stage(root,work,stage):
    if os.environ.get("GITHUB_ACTIONS")!="true" or not work.is_dir() or work.is_symlink():
        raise QualificationError("Expected isolated hosted research workspace")
    init=root/"scripts/gradle/qualify-host-milestone-overlap.init.gradle"
    command=["./gradlew",TASK_MAIN if stage=="compile" else ":composeApp:testAndroidHostTest",
             "-Pnuvio.android.distribution=playstore","-Pnuvio.ios.distribution=appstore",
             "--configuration-cache","--no-build-cache","--init-script",str(init),
             "--init-script","scripts/gradle/host-test-outcome.init.gradle",
             "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
             "-Dorg.gradle.vfs.watch=false",
             "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
             "--max-workers=2","--configure-on-demand","--profile","--console=plain"]
    log=work/(stage+".log");start=time.monotonic()
    with log.open("x") as output:
        run=subprocess.run(command,cwd=root,stdout=output,stderr=subprocess.STDOUT,check=False,timeout=1500)
    elapsed=round((time.monotonic()-start)*1000)
    if log.stat().st_size>64*1024*1024:raise QualificationError("Gradle evidence exceeds bounds")
    text=log.read_text(encoding="utf-8",errors="replace")
    print(json.dumps({"stage":stage,"gradle_exit":run.returncode,"duration_ms":elapsed,
                      "ir_failure":"EXPECT_ACTUAL_IR_MISMATCH" in text,
                      "oom":"OutOfMemoryError" in text},sort_keys=True),flush=True)
    main=outcome(text,TASK_MAIN)
    manifest=class_manifest(root)
    proof=work/"main-proof.json"
    if stage=="compile":
        if run.returncode or main!="EXECUTED":raise QualificationError("Cold compiler did not execute successfully")
        with proof.open("x") as stream:json.dump(manifest,stream,sort_keys=True)
        print(json.dumps({"cold_main":"EXECUTED","exact_class_outputs":len(manifest)}),flush=True)
    else:
        test=outcome(text,TASK_TEST)
        if main!="UP-TO-DATE" or test!="EXECUTED" or manifest!=json.loads(proof.read_text()):
            raise QualificationError("Main output was not exactly reused by fresh host compile")
        reports=root/"composeApp/build/test-results/testAndroidHostTest"
        # Always enforce the actual existing complete baseline. Its exact
        # known-failure validation deliberately interprets Gradle exit 1.
        subprocess.run(["python3","scripts/tests/check-host-test-baseline.py",str(reports),str(log)],cwd=root,check=True)
        cases={}
        for xml in reports.glob("*.xml"):
            for case in ET.parse(xml).iter("testcase"):
                key=(case.get("classname"),case.get("name"))
                if key in cases:raise QualificationError("Duplicate host test case")
                cases[key]=("skip" if case.find("skipped") is not None else "fail" if case.find("failure") is not None
                            else "error" if case.find("error") is not None else "pass")
        if len(cases)<5681:raise QualificationError("Incomplete fresh host report")
        counts=collections.Counter(cases.values())
        print(json.dumps({"main":"UP-TO-DATE","host_compile":"EXECUTED","exact_main_outputs":len(manifest),
                          "host_cases":len(cases),**counts},sort_keys=True),flush=True)

class Tests(unittest.TestCase):
    def jobs(self, status="in_progress", conclusion=None, marker="success", baseline=None):
        steps=[{"name":COMPILE_STEP,"status":"completed","conclusion":marker}]
        if baseline is not None:
            steps.append({"name":BASELINE_STEP,"status":"completed","conclusion":baseline})
        return {"total_count":1,"jobs":[{"name":HOST_NAME,"run_id":42,"run_attempt":2,
                "head_sha":"a"*40,"status":status,"conclusion":conclusion,"steps":steps}]}

    def test_only_exact_cold_marker_releases_start(self):
        self.assertEqual(admit(self.jobs(),42,2,"a"*40,"start"),"cold_marker")
        self.assertEqual(admit(self.jobs(marker="skipped"),42,2,"a"*40,"start"),"pending")
        self.assertEqual(admit(self.jobs(),42,2,"a"*40,"final"),"pending")

    def test_final_always_requires_exact_host_and_fresh_baseline(self):
        self.assertEqual(admit(self.jobs("completed","success",baseline="success"),42,2,"a"*40,"final"),"host_success")
        for bad in (self.jobs("completed","failure",baseline="success"),
                    self.jobs("completed","success",baseline="skipped"),
                    self.jobs("completed","success",baseline=None)):
            with self.assertRaises(QualificationError):
                admit(bad,42,2,"a"*40,"final")

    def test_unknown_stale_duplicate_or_failed_proof_never_admits(self):
        for args in ((43,2,"a"*40),(42,1,"a"*40),(42,2,"b"*40)):
            with self.assertRaises(QualificationError): admit(self.jobs(),*args,"start")
        duplicate=self.jobs();duplicate["jobs"].append(dict(duplicate["jobs"][0]));duplicate["total_count"]=2
        with self.assertRaises(QualificationError): admit(duplicate,42,2,"a"*40,"start")
        self.assertEqual(admit({"total_count":0,"jobs":[]},42,2,"a"*40,"start"),"pending")
        with self.assertRaises(QualificationError): admit(self.jobs(marker="failure"),42,2,"a"*40,"start")

if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    modes=parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--self-test",action="store_true")
    modes.add_argument("--await-host",choices=("start","final"))
    modes.add_argument("--host-stage",choices=("compile","host"))
    args=parser.parse_args()
    if args.self_test:unittest.main(argv=[__file__])
    else:
        try:
            if args.await_host:await_host(args.await_host)
            else:run_host_stage(pathlib.Path(__file__).resolve().parents[2],
                                pathlib.Path(os.environ["RUNNER_TEMP"])/"nuvio-host-milestone",args.host_stage)
        except (QualificationError,OSError,subprocess.SubprocessError,ValueError,KeyError):
            parser.exit(1,"Host milestone qualification failed; fixed stage diagnostics above.\n")
