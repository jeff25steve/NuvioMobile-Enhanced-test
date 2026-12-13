#!/usr/bin/env python3
"""Wrap kt-affected's proposal in exact source and tool identity metadata."""

from __future__ import annotations

import argparse
import json
import re
from pathlib import Path
from typing import Any

_SHA_PATTERN = re.compile(r"^[0-9a-fA-F]{40}$")


def _required(metadata: dict[str, Any], key: str) -> str:
    value = str(metadata.get(key, "")).strip()
    if not value:
        raise ValueError(f"Missing required shadow report metadata: {key}")
    return value


def build_report(plan: Any, metadata: dict[str, Any]) -> dict[str, Any]:
    """Return a versioned report that binds a selector plan to immutable inputs."""
    if not isinstance(plan, dict):
        raise ValueError("kt-affected output must be a JSON object")
    if not isinstance(plan.get("changedFiles"), list):
        raise ValueError("kt-affected output must contain a changedFiles array")
    if not isinstance(plan.get("groups"), list):
        raise ValueError("kt-affected output must contain a groups array")

    revisions = {}
    for key in ("base_sha", "head_sha", "workflow_sha", "tool_commit"):
        value = _required(metadata, key)
        if not _SHA_PATTERN.fullmatch(value):
            raise ValueError(f"{key} must be a full 40-character Git SHA")
        revisions[key] = value.lower()

    pull_request = int(_required(metadata, "pull_request"))
    run_id = int(_required(metadata, "run_id"))
    run_attempt = int(_required(metadata, "run_attempt"))
    if pull_request <= 0 or run_id <= 0 or run_attempt <= 0:
        raise ValueError("PR number, workflow run ID and attempt must be positive integers")

    tool_version = _required(metadata, "tool_version")
    return {
        "schema_version": 1,
        "selection_mode": "shadow-only",
        "source": {
            "pull_request": pull_request,
            "base_sha": revisions["base_sha"],
            "head_sha": revisions["head_sha"],
            "workflow_sha": revisions["workflow_sha"],
            "run_id": str(run_id),
            "run_attempt": run_attempt,
        },
        "selector": {
            "name": "kt-affected",
            "version": tool_version,
            "commit": revisions["tool_commit"],
        },
        "gradle_args": str(metadata.get("gradle_args", "")),
        "proposal": plan,
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--plan", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--pull-request", required=True)
    parser.add_argument("--base-sha", required=True)
    parser.add_argument("--head-sha", required=True)
    parser.add_argument("--workflow-sha", required=True)
    parser.add_argument("--run-id", required=True)
    parser.add_argument("--run-attempt", required=True)
    parser.add_argument("--tool-version", required=True)
    parser.add_argument("--tool-commit", required=True)
    parser.add_argument("--gradle-args", default="")
    args = parser.parse_args(argv)

    plan = json.loads(args.plan.read_text(encoding="utf-8"))
    report = build_report(plan, {
        "pull_request": args.pull_request,
        "base_sha": args.base_sha,
        "head_sha": args.head_sha,
        "workflow_sha": args.workflow_sha,
        "run_id": args.run_id,
        "run_attempt": args.run_attempt,
        "tool_version": args.tool_version,
        "tool_commit": args.tool_commit,
        "gradle_args": args.gradle_args,
    })
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print(f"Wrote identity-bound shadow report for PR #{report['source']['pull_request']} "
          f"head {report['source']['head_sha']} (run {report['source']['run_id']}, "
          f"attempt {report['source']['run_attempt']}).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
