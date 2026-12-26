#!/usr/bin/env python3
"""Admit benchmark computation only at exact host milestones; gate all APK outputs."""
import argparse
import json
import os
import pathlib
import re
import subprocess
import time
import urllib.error
import urllib.request

HOST_NAME="Run Android host regression suite / Android host regression suite"
COMPILE_STEP="Cold main compiler milestone verified"
BASELINE_STEP="Enforce no new Android host regression failures"

class AdmissionError(RuntimeError):
    pass

def step_state(job,name):
    steps=job.get("steps")
    if not isinstance(steps,list): return None
    matches=[x for x in steps if isinstance(x,dict) and x.get("name")==name]
    if len(matches)>1:raise AdmissionError("Ambiguous milestone step")
    if not matches:return None
    result=matches[0]
    return result.get("conclusion") if result.get("status")=="completed" else None


def admit(payload,run,attempt,head,mode):
    if not isinstance(payload,dict):raise AdmissionError("Invalid exact attempt inventory")
    jobs=payload.get("jobs")
    if not isinstance(jobs,list) or len(jobs)>100 or payload.get("total_count")!=len(jobs):
        raise AdmissionError("Incomplete exact attempt job inventory")
    matches=[job for job in jobs if isinstance(job,dict) and job.get("name")==HOST_NAME]
    if not matches:return "pending"
    if len(matches)!=1: raise AdmissionError("Ambiguous owning host job")
    job=matches[0]
    if (job.get("run_id")!=run or job.get("run_attempt")!=attempt or job.get("head_sha")!=head):
        raise AdmissionError("Stale host job identity")
    marker=step_state(job,COMPILE_STEP)
    baseline=step_state(job,BASELINE_STEP)
    if job.get("status")=="completed":
        if job.get("conclusion")!="success" or baseline!="success":
            raise AdmissionError("Full exact host baseline did not succeed")
        return "host_success"
    if marker not in (None,"success","skipped"):
        raise AdmissionError("Actual compiler milestone failed")
    if baseline not in (None,"success"):
        raise AdmissionError("Fresh host baseline failed")
    if mode=="start" and job.get("status")=="in_progress" and marker=="success":
        return "cold_marker"
    return "pending"


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,req,fp,code,msg,headers,newurl):
        return None


def await_host(mode):
    if os.environ.get("GITHUB_EVENT_NAME")!="push" or os.environ.get("GITHUB_REF")!="refs/heads/main-build-testing":
        raise AdmissionError("Benchmark admission requires the trusted integration push")
    repo=os.environ.get("GITHUB_REPOSITORY","")
    head=os.environ.get("GITHUB_SHA","")
    run_s=os.environ.get("GITHUB_RUN_ID","")
    attempt_s=os.environ.get("GITHUB_RUN_ATTEMPT","")
    token=os.environ.get("MILESTONE_READ_TOKEN","")
    if (not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+",repo) or
            not re.fullmatch(r"[0-9a-f]{40}",head) or not re.fullmatch(r"[1-9][0-9]*",run_s) or
            not re.fullmatch(r"[1-9][0-9]*",attempt_s) or not token):
        raise AdmissionError("Missing exact run identity or read authorization")
    run,attempt=int(run_s),int(attempt_s)
    url=f"https://api.github.com/repos/{repo}/actions/runs/{run}/attempts/{attempt}/jobs?per_page=100"
    opener=urllib.request.build_opener(NoRedirect())
    start=time.monotonic(); deadline=start+2700
    transient=0
    while time.monotonic()<deadline:
        req=urllib.request.Request(url,headers={"Authorization":"Bearer "+token,
            "Accept":"application/vnd.github+json","X-GitHub-Api-Version":"2022-11-28",
            "User-Agent":"nuvio-benchmark-host-admission"})
        try:
            with opener.open(req,timeout=15) as result:
                data=result.read(4*1024*1024+1)
            if len(data)>4*1024*1024: raise AdmissionError("Job inventory exceeds bounds")
            payload=json.loads(data);transient=0
        except urllib.error.HTTPError as error:
            if error.code not in (429,500,502,503,504):raise AdmissionError("Exact run metadata request rejected")
            transient+=1
        except (urllib.error.URLError,TimeoutError):
            transient+=1
        else:
            state=admit(payload,run,attempt,head,mode)
            if attempt>1 and state=="pending" and time.monotonic()-start>180 and not any(
                    isinstance(job,dict) and job.get("name")==HOST_NAME for job in payload["jobs"]):
                raise AdmissionError("Partial rerun lacks a fresh host job; rerun all jobs")
            if state!="pending":
                print(json.dumps({"mode":mode,"observed":state,
                                  "wait_ms":round((time.monotonic()-start)*1000)},sort_keys=True),flush=True)
                return
        if transient>=4:raise AdmissionError("Exact run metadata unavailable")
        time.sleep(10 if mode=="start" and time.monotonic()-start<360 else 20)
    raise AdmissionError("Exact host milestone wait expired")


# Permit ordinary shared production Kotlin edits with accompanying tests,
# variant source and documentation, without admitting build/packaging inputs.
KOTLIN_NAME=rb"(?:[A-Za-z0-9_]+/)*[A-Za-z0-9_]+(?:\.[A-Za-z0-9_]+)*\.kt"
SOURCE_PATH=re.compile(rb"composeApp/src/(?:commonMain|androidMain)/kotlin/"+KOTLIN_NAME)
TEST_PATH=re.compile(rb"composeApp/src/(?:commonTest|androidHostTest|androidFullHostTest)/kotlin/"+KOTLIN_NAME)
VARIANT_PATH=re.compile(rb"composeApp/src/(?:androidFull|androidPlaystore|fullCommonMain)/kotlin/"+KOTLIN_NAME)
DOC_PATH=re.compile(rb"docs/(?:engineering|superpowers)/(?:[A-Za-z0-9_.-]+/)*[A-Za-z0-9_.-]+\.(?:md|png|jpg|jpeg|webp)")
RECORD=re.compile(rb":(000000|100644) (000000|100644) ([0-9a-f]{40}) ([0-9a-f]{40}) ([AMD])")

def source_only(raw):
    if not raw or len(raw)>1024*1024 or not raw.endswith(b"\0"):return False
    fields=raw[:-1].split(b"\0")
    if len(fields)%2:return False
    paths=set();source=False;zero=b"0"*40
    for header,path in zip(fields[::2],fields[1::2]):
        match=RECORD.fullmatch(header)
        if not match or path in paths or any(part in (b".",b"..") for part in path.split(b"/")):return False
        old_mode,new_mode,old_sha,new_sha,status=match.groups()
        if old_sha==new_sha:return False
        if status==b"M" and (old_mode,new_mode)!=(b"100644",b"100644"):return False
        if status==b"M" and (old_sha==zero or new_sha==zero):return False
        if status==b"A" and (old_mode,new_mode,old_sha)!=(b"000000",b"100644",zero):return False
        if status==b"D" and (old_mode,new_mode,new_sha)!=(b"100644",b"000000",zero):return False
        if not any(pattern.fullmatch(path) for pattern in (SOURCE_PATH,TEST_PATH,VARIANT_PATH,DOC_PATH)):return False
        source=source or SOURCE_PATH.fullmatch(path) is not None;paths.add(path)
    return source

def git(*args):
    p=subprocess.run(["git",*args],capture_output=True,check=False,timeout=15)
    return p.stdout if p.returncode==0 else b""

def eligible_source_push():
    before=os.environ.get("BEFORE","");head=os.environ.get("GITHUB_SHA","")
    if (os.environ.get("GITHUB_EVENT_NAME")!="push" or os.environ.get("GITHUB_REF")!="refs/heads/main-build-testing"
        or os.environ.get("PUSH_FORCED")!="false" or os.environ.get("GITHUB_RUN_ATTEMPT")!="1"
        or not re.fullmatch(r"[0-9a-f]{40}",before) or not re.fullmatch(r"[0-9a-f]{40}",head)):
        return False
    # Require the exact single first-parent push. Multi-commit, unknown and
    # workflow/input changes stay on the ordinary host-complete admission path.
    if git("rev-parse","HEAD").strip()!=head.encode() or git("rev-parse","HEAD^1").strip()!=before.encode():return False
    return source_only(git("diff","--raw","-z","--no-renames","--no-abbrev",before,head,"--"))

def write_bool(path,name,value):
    with pathlib.Path(path).open("a",encoding="utf-8") as out:out.write(name+"="+("true" if value else "false")+"\n")

def compiler_outcome(path):
    p=pathlib.Path(path)
    if not p.is_file() or p.is_symlink() or p.stat().st_size>64*1024*1024:raise AdmissionError("Missing compiler finish evidence")
    states=re.findall(r"(?m)^NUVIO_COMPILER_OUTCOME=:composeApp:compileAndroidMain=(EXECUTED|FROM-CACHE|UP-TO-DATE|FAILED|SKIPPED|UNKNOWN)$",p.read_text(encoding="utf-8",errors="replace"))
    if len(states)!=1 or states[0] not in ("EXECUTED","FROM-CACHE","UP-TO-DATE"):
        raise AdmissionError("Missing, ambiguous or unsuccessful compiler completion")
    return states[0]=="EXECUTED"

if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode",choices=("classify","record","start","final"));parser.add_argument("--log");parser.add_argument("--output")
    a=parser.parse_args()
    try:
        if a.mode=="classify":write_bool(a.output,"eligible",eligible_source_push())
        elif a.mode=="record":write_bool(a.output,"executed",compiler_outcome(a.log))
        else:await_host(a.mode)
    except (AdmissionError,OSError,ValueError,TypeError,subprocess.SubprocessError) as error:
        parser.exit(1,"Benchmark host admission failed: "+(str(error) if isinstance(error,AdmissionError) else "invalid evidence or command failed")+"\n")
