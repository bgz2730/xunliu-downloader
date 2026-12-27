#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""迅流下载 · 远程快照客户端（给第三方工具 / AI 调用）。

用法（token 从环境变量 GITHUB_TOKEN 或 --token 取，需要 Actions 写 + Contents 读）：

  # 1) 只扫描审查，不改代码
  python3 tools/snapshot/remote_snapshot.py scan --tag v2.19.5

  # 2) 按改动重新生成快照包（本地下载，不动 Release）
  python3 tools/snapshot/remote_snapshot.py apply --tag v2.19.5 --edits edits.json --out /tmp/new.zip

  # 3) 改写并覆盖 Release 同名资产
  python3 tools/snapshot/remote_snapshot.py apply --tag v2.19.5 --edits edits.json --publish

edits.json 格式（三选一，可混用）：
  {"edits":[
    {"path":"app/src/main/res/values/strings.xml","content":"<完整新内容>"},
    {"path":"README.md","content_b64":"<base64>"},
    {"path":"app/src/main/java/com/xunliu/downloader/Mirrors.java","replace":"旧片段","with":"新片段"},
    {"path":"路径/要删的文件","delete":true}
  ]}
或 --patch 传 unified diff 文件。
"""
import argparse
import base64
import json
import os
import sys
import time
import urllib.error
import urllib.request

API = "https://api.github.com"
REPO_DEFAULT = "bgz2730/xunliu-downloader"
WORKFLOW = "snapshot-source.yml"


def token(args):
    t = args.token or os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")
    if not t:
        raise SystemExit("缺少 token：请设 GITHUB_TOKEN 或传 --token")
    return t.strip()


def call(args, method, path, body=None, raw=False):
    url = path if path.startswith("http") else API + path
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Authorization", "Bearer " + token(args))
    req.add_header("Accept", "application/vnd.github+json")
    req.add_header("X-GitHub-Api-Version", "2022-11-28")
    req.add_header("User-Agent", "xunliu-snapshot-client")
    if data:
        req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            payload = r.read()
            return payload if raw else (json.loads(payload or b"{}"))
    except urllib.error.HTTPError as e:
        detail = e.read().decode("utf-8", "ignore")[:500]
        raise SystemExit("HTTP %d %s %s\n%s" % (e.code, method, url, detail))


def b64_file(path):
    with open(path, "rb") as f:
        return base64.b64encode(f.read()).decode()


def trigger(args):
    inputs = {"tag": args.tag, "publish": "true" if args.publish else "false"}
    if args.edits:
        with open(args.edits, "r", encoding="utf-8") as f:
            json.load(f)  # 先校验 JSON
        inputs["edits_b64"] = b64_file(args.edits)
    if args.patch:
        inputs["patch_b64"] = b64_file(args.patch)
    if args.asset_name:
        inputs["asset_name"] = args.asset_name
    if args.prefix:
        inputs["prefix"] = args.prefix
    since = int(time.time())
    call(args, "POST",
         "/repos/%s/actions/workflows/%s/dispatches" % (args.repo, WORKFLOW),
         {"ref": args.ref, "inputs": inputs})
    print("已触发：%s（ref=%s, tag=%s, publish=%s）" % (WORKFLOW, args.ref, args.tag, args.publish))
    return since


def find_run(args, since):
    deadline = time.time() + args.timeout
    while time.time() < deadline:
        runs = call(args, "GET",
                    "/repos/%s/actions/workflows/%s/runs?event=workflow_dispatch&per_page=10"
                    % (args.repo, WORKFLOW))
        for r in runs.get("workflow_runs", []):
            if r.get("created_at") and r["created_at"] >= time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(since - 120)):
                if r["status"] == "completed":
                    print("任务完成：%s（%s）" % (r["html_url"], r["conclusion"]))
                    return r
                print("运行中… %s" % r["html_url"])
        time.sleep(args.interval)
    raise SystemExit("等待超时，请到 Actions 页面查看")


def download_artifact(args, run):
    arts = call(args, "GET", "/repos/%s/actions/runs/%s/artifacts" % (args.repo, run["id"]))
    items = arts.get("artifacts", [])
    if not items:
        return None
    url = items[0]["archive_download_url"]
    out = args.out or "/tmp/snapshot-%s.zip" % args.tag
    data = call(args, "GET", url, raw=True)
    with open(out, "wb") as f:
        f.write(data)
    print("已下载：%s（%d 字节，内含源码 zip 与 scan-report.md）" % (out, len(data)))
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("mode", choices=["scan", "apply"])
    ap.add_argument("--tag", required=True)
    ap.add_argument("--edits")
    ap.add_argument("--patch")
    ap.add_argument("--publish", action="store_true")
    ap.add_argument("--asset-name", default="")
    ap.add_argument("--prefix", default="")
    ap.add_argument("--repo", default=REPO_DEFAULT)
    ap.add_argument("--ref", default="main")
    ap.add_argument("--out", default="")
    ap.add_argument("--token", default="")
    ap.add_argument("--timeout", type=int, default=900)
    ap.add_argument("--interval", type=int, default=10)
    args = ap.parse_args()
    if args.mode == "apply" and not (args.edits or args.patch):
        raise SystemExit("apply 模式需要 --edits 或 --patch")
    since = trigger(args)
    run = find_run(args, since)
    if run["conclusion"] != "success":
        raise SystemExit("流水线失败：%s" % run["html_url"])
    download_artifact(args, run)
    if args.publish:
        print("Release 资产已覆盖：https://github.com/%s/releases/tag/%s" % (args.repo, args.tag))


if __name__ == "__main__":
    sys.exit(main())
