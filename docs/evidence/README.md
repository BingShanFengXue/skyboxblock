# 来源核对证据（脱敏副本与复核更新）

这里保存 `THIRD_PARTY_NOTICES.md` §6／§7 引用的公开证据副本，使仓库内链接仍可复核。`source-provenance-20261019-r1.json` 为历史记录的脱敏副本；`r31-material-assets.json` 在 **2026-12-26** 按当前生成器与实际内置贴图重新核对后更新。

| 文件 | 原始生成位置 | 改动 |
|---|---|---|
| `source-provenance-20261019-r1.json` | `build/reports/source-provenance-20261019-r1.json` | `references.*.localRoot` 由本机绝对路径改为 `reference/literal-sky-block`、`reference/shadered`；`note` 末尾补一句脱敏说明。命中结论（`exactByteMatches` / `pixelMatches` / `longCommonCodeBlocks` 全空）与两张图的像素哈希未改。 |
| `r31-material-assets.json` | 当前 `tools/prepare-r31-materials.py` 的同等算法复算；原报告输出到 `build/reports/r31-material-assets.json` | `sourceDirectory` 脱敏为 `skyboxblock-materials/04-final`。2026-12-26 按实际 4K 输入重算曝光、接边与哈希；`outputSha256` 与当前 `src/main/resources/assets/skyboxblock/textures/sky/*.png` 实测一致。 |

两份文件都仍是合法 JSON，且不含任何盘符绝对路径、本机账号名或 DSH 运行时路径。

## 读这两份文件时要注意的两件事

1. **`r31-material-assets.json` 的当前事实是 4K HDR 输入**：`kloppenheim`、`syferfontein` 的 `source` 均为 `…_4k.hdr`，`sourceSha256` 与 Poly Haven 官方 4K 原档一致，输出为 `4096×2048`。2026-10-24 曾记录“JSON 写 1K、脚本写 4K、声明写 1K”的口径冲突；2026-12-26 实测两种输入，只有 4K 重算得到的输出 SHA-256 与当前源码、Gradle 资源和已构建 `1.0.8-test.22-editor` JAR 内 PNG 一致（1K 只对应 2026-10-23 的早期 1024×512 产物）。因此已统一采用 4K／4096×2048，并同步更正声明、证据映射与本 JSON。详见 [素材出处与许可复核](../SKYBOX-ASSET-LICENSE-AUDIT-2026-12-26.md)。
2. **`source-provenance` 只能证明“没有整份同字节复制”**，不能证明创作历史；`THIRD_PARTY_NOTICES.md` §2／§6 已按这个限度表述，不要把它读成“完全独立”。

## 冻结产物的边界

已经构建并交付的 `output/skyboxblock-1.0.8-test.22-editor/` JAR、源码 JAR 和源码与证据 ZIP 不重写。它们实际包含的六张天空 PNG 与当前源码一致，但包内 `THIRD_PARTY_NOTICES.md`、该证据 JSON 是本次复核前的旧文本；下一次从当前源码构建时才会带入更正后的内容。
