# 素材授权证据（随仓库分发）

这里保存 **R31 / 1.0.3 六套全景素材的授权证据与项目侧校订文本**。上游素材库仍位于工作区 `skyboxblock素材/`，本轮未改动其原件；下表中的项目副本不再是全部“逐字副本”，差异均在此明示。

| 本地文件 | 原始位置 | 项目侧改动（2026-12-26） |
|---|---|---|
| `sources-and-licenses.md` | 素材库 `来源与协议.md` | 保留全库记录；注明本模组只采用六套；把复古包作者从无上游依据的 “VertexZero” 更正为 **Vladislav Zharkov（vladislavzh）**；补全银河署名、来源链接与改动链；新增第 8 节实际采用清单 |
| `asset-manifest.csv` | 素材库 `素材清单.csv` | 20 行复古包作者同步更正；补齐定稿 HDR／Lush 的官方直链；追加定稿银河提亮版与“末日陆地”六面套两行，共 59 条记录 |
| `ScreamingBrainStudios-CC0-License.txt` | 素材库 `来源与协议/ScreamingBrainStudios-CC0-License.txt` | 逐字副本（上游包自带 CC0 声明原文） |
| `VertexZero-RetroSkyboxes-README.txt` | 素材库 `来源与协议/VertexZero-RetroSkyboxes-README.txt` | 逐字副本（上游包内 `README.txt`；文件名沿用旧本地称呼，原文仅署 vladislavzh.net，不含 “VertexZero”） |
| `hdr-acquisition-note.txt` | 素材库 `04-定稿/##.hdr文件来源.txt` | 逐字副本（53 字节，只是获取渠道附注，不是授权证明） |

上游许可正文、官方页面与下载件的核验结果见 [素材出处与许可复核](../SKYBOX-ASSET-LICENSE-AUDIT-2026-12-26.md)；转换参数与当前输出哈希见 [r31-material-assets.json](../evidence/r31-material-assets.json)。

## 与当前源码、内置贴图的对应关系

| 方块贴图（RGB PNG） | 实际定稿输入 | 输出尺寸 | 上游与协议 |
|---|---|---|---|
| `textures/sky/kloppenheim.png` | `kloppenheim_06_puresky_4k.hdr` | 4096×2048 | Poly Haven `kloppenheim_06_puresky` — CC0 1.0 |
| `textures/sky/syferfontein.png` | `syferfontein_6d_clear_puresky_4k.hdr` | 4096×2048 | Poly Haven `syferfontein_6d_clear_puresky` — CC0 1.0 |
| `textures/sky/dusk.png` | `天空_04_黄昏_qwantani_dusk_2_4096x2048.jpg` | 4096×2048 | Poly Haven `qwantani_dusk_2_puresky` — CC0 1.0 |
| `textures/sky/galaxy.png` | `宇宙_01_银河全景_SolarSystemScope_8192x4096_提亮版.jpg` | 4096×2048 | **Solar System Scope“Stars + Milky Way” — CC BY 4.0（必须署名并说明改动）** |
| `textures/sky/lush.png` | `行星_Lush_02.png` | 2048×1024 | Screaming Brain Studios `planet-surface-skyboxes` — CC0 1.0 |
| `textures/sky/apocalypse.png` | `16_末日陆地_ApocalypseLand/末日陆地_{front,back,left,right,up,down}.png` | 2048×1024 | Vladislav Zharkov `retro-skyboxes-pack` — CC0 1.0 |

CC BY 4.0 的署名与改动说明见仓库根目录 `THIRD_PARTY_NOTICES.md` §7.1、`README.md` §8 及 `output/modrinth/body.md`。

## 2026-12-26 复核后的事实口径

- `kloppenheim` 与 `syferfontein` 由 `tools/prepare-r31-materials.py` 从 **4K HDR** 生成 **4096×2048** PNG；4K 输入重算的输出 SHA-256 与当前源码、`1.0.8-test.22-editor` 主版及 mc26.2 版 JAR 内 PNG 完全相符。旧说明中的 1K/1024×512 和旧 JSON 是早期产物，不是当前内置素材。
- `galaxy.png` 的官方上游是 Solar System Scope `8k_stars_milky_way.jpg`；素材库工具以 gamma 0.55 提亮，项目再缩放至 4096×2048 并作周期经度／极点平滑。方块贴图与物品图标均由其派生，保留同一 CC BY 4.0 署名。
- `lush` 的 `Panorama_Lush_02-2048x1024.png`、`apocalypse` 的六个立方体面均与官方包**解码像素一致**；本地只是重编码与全景处理。复古包作者以 OpenGameArt 页面 `vladislavzh`／账号姓名 **Vladislav Zharkov** 为准。
- `Dimitrios Savva` 只参与素材库中未用于本模组的 `belfast_sunset_puresky`，不再列入本模组的 CC0 致谢。
- **已构建的冻结产物不改写**：`output/skyboxblock-1.0.8-test.22-editor/` 的 JAR 与证据 ZIP 仍内嵌旧版说明（旧 `THIRD_PARTY_NOTICES.md` SHA-256 `ab0a0779…`）。源码与文档已更正；重新构建后才会进入新的包内说明。
