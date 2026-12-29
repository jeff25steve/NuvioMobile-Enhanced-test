#!/usr/bin/env python3
"""Select the exact Full/Play Store profile and R8 build matrix."""
import argparse
import json

VARIANTS = (
    ("profile-capture", "profile-capture", "NonMinifiedRelease"),
    ("r8-benchmark", "R8 benchmark", "BenchmarkRelease"),
)

def selected_flavors(event, ref, requested):
    if ref != "refs/heads/main-build-testing":
        raise ValueError("Benchmark builds must target main-build-testing")
    if event == "push" and not requested:
        return ("full",)
    if event == "workflow_dispatch":
        if requested in ("full", "playstore"):
            return (requested,)
        if requested == "both":
            return ("full", "playstore")
    raise ValueError("Invalid benchmark event or explicit distribution scope")

def build_matrix(flavors):
    result = []
    for flavor in flavors:
        title = "full" if flavor == "full" else "Play Store"
        prefix = "Full" if flavor == "full" else "Playstore"
        for variant, label, build_type in VARIANTS:
            task = f"assemble{prefix}{build_type}"
            result.append({"id": f"{flavor}-{variant}", "title": f"{title} {label} APK pair",
                           "distribution": flavor, "tasks": f":androidApp:{task} :baselineProfile:{task}"})
    return {"include": result}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--event", required=True)
    parser.add_argument("--ref", required=True)
    parser.add_argument("--requested", default="")
    parser.add_argument("--github-output", required=True)
    args = parser.parse_args()
    flavors = selected_flavors(args.event, args.ref, args.requested)
    scope = "both" if len(flavors) == 2 else flavors[0]
    with open(args.github_output, "a", encoding="utf-8") as output:
        print(f"scope={scope}", file=output)
        print("matrix=" + json.dumps(build_matrix(flavors), separators=(",", ":")), file=output)

if __name__ == "__main__":
    main()
