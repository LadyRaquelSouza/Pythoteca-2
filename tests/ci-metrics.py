#!/usr/bin/env python3
"""Read-only Actions timing report. No logs, secrets or external services."""
import collections
import datetime as dt
import json
import os
from pathlib import Path
import sys
import urllib.request
import unittest

def seconds(start, end):
    if not start or not end:
        return None
    a, b = (dt.datetime.fromisoformat(x.replace("Z", "+00:00")) for x in (start, end))
    return max(0, (b - a).total_seconds())

def summarize(attempts, current, run_id, commit, scope, cache_mode):
    rows = []
    seen = set()
    for attempt, jobs in sorted(attempts.items()):
        for job in jobs:
            if job["name"] == "performance-metrics" or job["id"] in seen:
                continue
            seen.add(job["id"])
            steps = [{"name": s["name"], "conclusion": s.get("conclusion"),
                      "seconds": seconds(s.get("started_at"), s.get("completed_at"))}
                     for s in job.get("steps", [])]
            rows.append({"attempt": attempt, "id": job["id"], "name": job["name"],
                         "status": job["status"], "conclusion": job.get("conclusion"),
                         "started_at": job.get("started_at"), "completed_at": job.get("completed_at"),
                         "seconds": seconds(job.get("started_at"), job.get("completed_at")),
                         "sdk_cache_verified": any(s["name"] == "Verify restored SDK image" and s["conclusion"] == "success" for s in steps),
                         "steps": steps})
    latest = {}
    for row in rows:
        latest[row["name"]] = row
    active = [r for r in rows if r["conclusion"] != "skipped" and r["seconds"] is not None]
    current_rows = [r for r in active if r["attempt"] == current]
    def span(items):
        if not items:
            return None
        return seconds(min(r["started_at"] for r in items), max(r["completed_at"] for r in items))
    return {"schema": 1, "run_id": run_id, "commit": commit, "attempt": current,
            "scope": scope, "cache_policy": cache_mode,
            "observed_attempt_span_seconds": span(current_rows),
            "observed_run_span_seconds": span(active),
            "observed_job_minutes_all_attempts": round(sum(r["seconds"] for r in active)/60, 2),
            "latest_conclusions": dict(collections.Counter(r["conclusion"] or "unknown" for r in latest.values())),
            "failed_job_executions": sum(r["conclusion"] == "failure" for r in rows),
            "jobs": rows}

def report(data):
    lines = ["## CI performance metrics", "",
             f"Run {data['run_id']} / attempt {data['attempt']} / scope {data['scope']}",
             f"Cache policy: {data['cache_policy']} (not proof of a hit).",
             f"Observed attempt span: {data['observed_attempt_span_seconds']} s; "
             f"observed job minutes across attempts: {data['observed_job_minutes_all_attempts']}.",
             f"Latest conclusions: {data['latest_conclusions']}; failed job executions: {data['failed_job_executions']}.",
             "", "| Attempt | Job | Result | Seconds |", "|---:|---|---|---:|"]
    for row in data["jobs"]:
        name = row["name"].replace("|", "&#124;").replace("\n", " ")
        lines.append(f"| {row['attempt']} | {name} | {row['conclusion']} | {row['seconds']} |")
    lines += ["", "Excludes collector and initial queue; spans include gaps between jobs.",
              "Emulator action step includes SDK setup, boot, tests and teardown.",
              "Cache restore step duration and successful SDK integrity check are available in JSON; Gradle hit/miss requires separate evidence.",
              "Job minutes are observed wall durations, not billed minutes.", ""]
    return "\n".join(lines)

def main():
    base = os.environ["GITHUB_API_URL"].rstrip("/") + "/repos/" + os.environ["GITHUB_REPOSITORY"]
    run_id = int(os.environ["GITHUB_RUN_ID"])
    current = int(os.environ["GITHUB_RUN_ATTEMPT"])
    def get(path):
        req = urllib.request.Request(base + path, headers={
            "Authorization": "Bearer " + os.environ["GH_TOKEN"],
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28"})
        with urllib.request.urlopen(req, timeout=25) as response:
            return json.load(response)
    attempts = {}
    for attempt in range(1, current+1):
        jobs = []
        for page in range(1, 101):
            batch = get(f"/actions/runs/{run_id}/attempts/{attempt}/jobs?per_page=100&page={page}")["jobs"]
            jobs.extend(batch)
            if len(batch) < 100:
                break
        else:
            raise RuntimeError("Too many jobs to report accurately")
        attempts[attempt] = jobs
    data = summarize(attempts, current, run_id, os.environ["GITHUB_SHA"],
                     os.environ["CI_SCOPE"], os.environ["CI_CACHE_POLICY"])
    out = Path("ci-metrics")
    out.mkdir(exist_ok=True)
    (out/"metrics.json").write_text(json.dumps(data, indent=2)+"\n")
    md = report(data)
    (out/"summary.md").write_text(md)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as stream:
        stream.write(md)

class Tests(unittest.TestCase):
    def test_attempts(self):
        def job(id, name, result, start, end):
            return dict(id=id,name=name,status="completed",conclusion=result,started_at=start,completed_at=end)
        a="2026-01-01T00:00:00Z"
        b="2026-01-01T00:01:00Z"
        c="2026-01-01T00:02:00Z"
        d="2026-01-01T00:03:00Z"
        data=summarize({1:[job(1,"build","success",a,b),job(2,"runtime","failure",a,b),
                           job(3,"pilot","skipped",None,None)],
                        2:[job(1,"build","success",a,b),job(4,"runtime","success",c,d),job(5,"performance-metrics","success",c,d)]},
                       2,123,"abc","full","enabled")
        self.assertEqual(data["observed_job_minutes_all_attempts"],3)
        self.assertEqual(data["observed_attempt_span_seconds"],60)
        self.assertEqual(data["observed_run_span_seconds"],180)
        self.assertEqual(data["failed_job_executions"],1)
        self.assertEqual(data["latest_conclusions"],{"success":2,"skipped":1})
        self.assertIn("runtime",report(data))

if __name__ == "__main__":
    if sys.argv[1:] == ["--test"]:
        unittest.main(argv=[sys.argv[0]])
    else:
        main()
