# 远程快照流水线（tag 源码在线审查 / 改写 / 重新出包）

目的：让**任何第三方工具或 AI** 不依赖本地环境，就能对某个 tag 的源码快照做「审查 → 改代码 → 重新生成源码包」，并把结果覆盖回 Release 同名资产。

GitHub 的 Release 资产是不可变的二进制，网页上不能编辑；所以这里用 **GitHub Actions 当远程执行端**，把「取快照 / 扫描 / 改写 / 打包 / 覆盖资产」做成一次可参数化的 workflow 调用。

## 组成

| 文件 | 作用 |
|---|---|
| `.github/workflows/snapshot-source.yml` | 远程流水线，`workflow_dispatch` 触发 |
| `tools/snapshot/snapshot_edit.py` | 在 runner 上跑：扫描密钥/远程主机、应用改写、重打 zip、写 `SNAPSHOT-META.json` |
| `tools/snapshot/remote_snapshot.py` | 调用端：触发、轮询、下载产物，任何语言都可照抄其 HTTP 调用 |

## 令牌要求

- **classic PAT**：`repo` + `workflow`（触发 workflow_dispatch 需要 Actions 写权限）
- **fine-grained PAT**：目标仓库授予 `Actions: write`、`Contents: read and write`

## 调用方式（HTTP，任意语言）

```bash
# 1) 触发（只扫描，不改代码，产物在 Actions artifact 里）
curl -sS -X POST \
  -H "Authorization: Bearer $GITHUB_TOKEN" \
  -H "Accept: application/vnd.github+json" \
  https://api.github.com/repos/bgz2730/xunliu-downloader/actions/workflows/snapshot-source.yml/dispatches \
  -d '{"ref":"main","inputs":{"tag":"v2.19.5","publish":"false"}}'

# 2) 改写并覆盖 Release 资产
curl -sS -X POST \
  -H "Authorization: Bearer $GITHUB_TOKEN" \
  https://api.github.com/repos/bgz2730/xunliu-downloader/actions/workflows/snapshot-source.yml/dispatches \
  -d "{\"ref\":\"main\",\"inputs\":{\"tag\":\"v2.19.5\",\"publish\":\"true\",\"edits_b64\":\"$(base64 -w0 edits.json)\"}}"

# 3) 查运行结果
curl -sS -H "Authorization: Bearer $GITHUB_TOKEN" \
  "https://api.github.com/repos/bgz2730/xunliu-downloader/actions/workflows/snapshot-source.yml/runs?per_page=5"
```

## 输入参数

| 参数 | 说明 |
|---|---|
| `tag` | 基线 tag，如 `v2.19.5`；流水线 checkout 该 tag 的快照 |
| `edits_b64` | `base64(edits JSON)`，见下 |
| `patch_b64` | `base64(unified diff)`，先打补丁再逐文件改写 |
| `asset_name` | 要覆盖的资产名，留空按 `xunliu-<版本>-tag-source.zip` 推导 |
| `publish` | `true` 覆盖 Release 资产；`false` 只产出 artifact |
| `prefix` | zip 内顶层目录名，留空为 `xunliu-<版本>-snapshot` |

edits JSON 三种写法可混用：

```json
{"edits":[
  {"path":"app/src/main/res/values/strings.xml","content":"<完整新内容>"},
  {"path":"README.md","content_b64":"<base64>"},
  {"path":"app/src/main/java/com/xunliu/downloader/Mirrors.java","replace":"旧片段","with":"新片段"},
  {"path":"keystore/xunliu.jks","delete":true}
]}
```

## 产物

- `xunliu-<版本>-tag-source.zip`：改写后的源码包，根目录含 `SNAPSHOT-META.json`（基线 commit、已应用改动清单、扫描统计、生成时间、sha256 由 job 日志给出）
- `scan-report.md`：密钥命中（GitHub token / 私钥 / 明文口令 / Bearer 字面量 / keystore 文件）与远程主机调用次数
- `snapshot-result.json`：机器可读的打包结果

## 注意

1. **不改 git 历史**：流水线只产出快照包，主线提交与 tag 指向不变；同 tag 可以反复迭代改写。
2. **包内自带元数据**：使用方拿到的不是「tag 原样树」，`SNAPSHOT-META.json` 里写明了基线 commit 与改了什么，便于追溯。
3. **覆盖资产会改变下载内容**：`publish=true` 后原下载链接的字节会变（CDN 有缓存延迟）。
4. **令牌即权限**：能触发本 workflow 的令牌等价于能改发布资产的令牌，只发给你信任的工具或 AI。
5. 公开仓库的 Actions 用量计入免费额度；本流水线单次约 1–2 分钟。
