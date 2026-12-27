把这个文件复制到仓库的 `.github/workflows/release.yml`，推送带 v* 的 tag 就会自动编译并发 Release。

注意：推送 workflow 文件需要 token 带 `workflow` 权限（gh 默认的 OAuth token 只有 repo/gist/read:org）。
补齐方式：`gh auth refresh -s workflow` 后重新授权一次。
