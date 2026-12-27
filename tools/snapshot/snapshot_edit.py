#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""迅流下载 · 快照扫描与改写器（在 GitHub Actions 里跑，也可本地跑）。

做三件事：
  1) scan    扫描指定 tag 快照：远程调用清单、硬编码密钥、文件统计，产出 scan-report.md
  2) apply   按 edits JSON 或 unified diff 改写快照文件（不提交、只改工作区）
  3) pack    把（改写后的）快照打成源码 zip，内含 SNAPSHOT-META.txt 记录基线提交与改动摘要

设计约束：不碰 git 历史，只产出"基于某 tag 的可复现快照包"，因此第三方工具/AI
可以反复对同一 tag 迭代改源码，而主线提交不受影响。
"""
import argparse
import base64
import hashlib
import json
import os
import re
import subprocess
import sys
import zipfile

EXCLUDE_DIRS = {".git", ".gradle", "build", "app/build", "captures", ".idea"}
EXCLUDE_FILE_SUFFIX = (".apk", ".aab", ".hprof", ".iml")
EXCLUDE_FILE_NAMES = {".DS_Store", "Thumbs.db", "local.properties", "local.properties.bak"}

SECRET_PATTERNS = [
    ("github_token", re.compile(r"gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}")),
    ("private_key", re.compile(r"BEGIN (RSA|EC|OPENSSH|PRIVATE) KEY")),
    ("hardcoded_password", re.compile(r"(?i)(storePassword|keyPassword|password|passwd)\s*[:=]\s*[\"'][^\"']{4,}[\"']")),
    ("password_fallback", re.compile(r"(?i)(storePassword|keyPassword)[^\n]*\?:\s*[\"'][^\"']+[\"']")),
    ("bearer_literal", re.compile(r"[\"']Bearer\s+[A-Za-z0-9._-]{20,}[\"']")),
]

HOST_RE = re.compile(r"https?://([A-Za-z0-9._-]+)")
CODE_SUFFIX = (".java", ".kt", ".xml", ".gradle", ".properties", ".json")


def is_excluded(rel: str) -> bool:
    parts = rel.split("/")
    for i in range(len(parts) - 1):
        if "/".join(parts[: i + 1]) in EXCLUDE_DIRS or parts[i] in {".gradle"}:
            return True
    if any(p in EXCLUDE_DIRS for p in parts[:-1]):
        return True
    name = parts[-1]
    if name in EXCLUDE_FILE_NAMES or name.endswith(EXCLUDE_FILE_SUFFIX):
        return True
    return False


def iter_files(root: str):
    for base, dirs, files in os.walk(root):
        dirs[:] = [d for d in dirs if d not in EXCLUDE_DIRS]
        for f in files:
            full = os.path.join(base, f)
            rel = os.path.relpath(full, root).replace(os.sep, "/")
            if is_excluded(rel):
                continue
            yield rel, full


def scan(root: str) -> tuple:
    hosts = {}
    secrets = []
    total = 0
    code_files = 0
    for rel, full in iter_files(root):
        total += 1
        if rel.lower().endswith((".jks", ".keystore", ".p12", ".pfx")):
            secrets.append(("keystore_file", rel, 0, os.path.basename(rel)))
            continue
        if not rel.endswith(CODE_SUFFIX):
            continue
        code_files += 1
        try:
            text = open(full, "r", encoding="utf-8", errors="ignore").read()
        except OSError:
            continue
        for host in HOST_RE.findall(text):
            hosts[host] = hosts.get(host, 0) + 1
        for kind, pat in SECRET_PATTERNS:
            for m in pat.finditer(text):
                line = text[: m.start()].count("\n") + 1
                secrets.append((kind, rel, line, m.group(0)[:60]))
    return hosts, secrets, total, code_files


def write_report(root: str, tag: str, out: str) -> dict:
    hosts, secrets, total, code_files = scan(root)
    try:
        commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=root,
                                         text=True, stderr=subprocess.DEVNULL).strip()
    except Exception:
        commit = os.environ.get("GITHUB_SHA", "unknown")
    lines = []
    lines.append("# 快照扫描报告 · %s" % tag)
    lines.append("")
    lines.append("- 基线提交：`%s`" % commit)
    lines.append("- 文件总数：%d（代码/配置 %d）" % (total, code_files))
    lines.append("- 明文密钥命中：%d" % len(secrets))
    lines.append("")
    lines.append("## 明文密钥")
    if secrets:
        for kind, rel, line, hit in secrets:
            lines.append("- `%s` %s:%d  `%s`" % (kind, rel, line, hit.replace("\n", " ")))
    else:
        lines.append("- 无")
    lines.append("")
    lines.append("## 远程主机调用（按出现次数）")
    for host, n in sorted(hosts.items(), key=lambda kv: -kv[1]):
        lines.append("- `%s` × %d" % (host, n))
    lines.append("")
    text = "\n".join(lines)
    with open(out, "w", encoding="utf-8") as f:
        f.write(text)
    return {"commit": commit, "secrets": len(secrets), "hosts": len(hosts), "files": total}


def apply_edits(root: str, edits: list) -> list:
    applied = []
    for e in edits:
        rel = e.get("path", "").strip()
        if not rel or rel.startswith("/") or ".." in rel.split("/"):
            raise SystemExit("非法路径：%r" % rel)
        full = os.path.join(root, rel)
        if e.get("delete"):
            if os.path.isfile(full):
                os.remove(full)
                applied.append("删除 %s" % rel)
            continue
        content = ""
        if e.get("content_b64") is not None:
            content = base64.b64decode(e["content_b64"]).decode("utf-8")
        elif e.get("content") is not None:
            content = e["content"]
        elif e.get("replace") is not None and e.get("with") is not None:
            if not os.path.isfile(full):
                raise SystemExit("要替换的文件不存在：%s" % rel)
            old = open(full, "r", encoding="utf-8").read()
            if e["replace"] not in old:
                raise SystemExit("替换锚点未命中：%s" % rel)
            content = old.replace(e["replace"], e["with"])
        else:
            raise SystemExit("edit 缺少 content/content_b64/replace/delete：%s" % rel)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w", encoding="utf-8") as f:
            f.write(content)
        applied.append("写入 %s（%d 字节）" % (rel, len(content.encode())))
    return applied


def apply_patch(root: str, patch_file: str) -> str:
    r = subprocess.run(["patch", "-p1", "--no-backup-if-mismatch", "-i", patch_file],
                       cwd=root, capture_output=True, text=True)
    if r.returncode != 0:
        raise SystemExit("补丁应用失败：\n%s\n%s" % (r.stdout, r.stderr))
    return r.stdout.strip()


def pack(root: str, tag: str, out_zip: str, meta_extra: dict):
    prefix = "%s/" % (meta_extra.get("prefix") or ("xunliu-%s-snapshot" % tag.lstrip("v")))
    prefix = prefix.rstrip("/") + "/"
    meta = dict(meta_extra)
    entries = []
    with zipfile.ZipFile(out_zip, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for rel, full in iter_files(root):
            z.write(full, prefix + rel)
            entries.append(rel)
        meta_text = json.dumps(meta, ensure_ascii=False, indent=2)
        z.writestr(prefix + "SNAPSHOT-META.json", meta_text)
        meta["entry_count"] = len(entries) + 1
    sha = hashlib.sha256(open(out_zip, "rb").read()).hexdigest()
    return {"sha256": sha, "bytes": os.path.getsize(out_zip), "entries": len(entries) + 1, "prefix": prefix}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=".")
    ap.add_argument("--tag", required=True)
    ap.add_argument("--edits", help="edits JSON 文件（数组）或含 edits 字段的对象")
    ap.add_argument("--patch", help="unified diff 文件")
    ap.add_argument("--report", default="scan-report.md")
    ap.add_argument("--result", default="", help="机器可读结果 JSON 输出路径；留空不写")
    ap.add_argument("--zip", dest="zip_path", required=True)
    ap.add_argument("--asset-name", default="")
    ap.add_argument("--prefix", default="")
    ap.add_argument("--source", default="github-actions")
    args = ap.parse_args()

    root = os.path.abspath(args.root)
    info = write_report(root, args.tag, os.path.join(root, args.report))
    print("扫描完成：文件 %(files)d，密钥命中 %(secrets)d，远程主机 %(hosts)d 个" % info)

    applied, patch_out = [], ""
    if args.patch:
        patch_out = apply_patch(root, args.patch)
        applied.append("unified diff 已应用")
    if args.edits:
        with open(args.edits, "r", encoding="utf-8") as f:
            data = json.load(f)
        edits = data.get("edits", data) if isinstance(data, dict) else data
        applied += apply_edits(root, edits)
    for line in applied:
        print("· " + line)

    meta = {
        "tag": args.tag,
        "base_commit": info["commit"],
        "source": args.source,
        "applied": applied,
        "patch_output": patch_out[:2000],
        "scan": {"files": info["files"], "secrets": info["secrets"], "hosts": info["hosts"]},
        "generated_at": subprocess.check_output(["date", "-u", "+%Y-%m-%dT%H:%M:%SZ"], text=True).strip(),
        "asset_name": args.asset_name,
        "prefix": args.prefix,
        "note": "此包由远程快照流水线基于 tag 提交生成，可能包含对源码的改写；与 tag 原始树不完全一致。",
    }
    packed = pack(root, args.tag, args.zip_path, meta)
    print("打包完成：%s（%d 字节，%d 项，sha256 %s）" % (args.zip_path, packed["bytes"], packed["entries"], packed["sha256"]))
    if args.result:
        with open(args.result, "w", encoding="utf-8") as f:
            json.dump({"packed": packed, "applied": applied, "scan": info}, f, ensure_ascii=False, indent=2)


if __name__ == "__main__":
    sys.exit(main())
