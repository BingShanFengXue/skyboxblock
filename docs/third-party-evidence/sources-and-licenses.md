# 来源与协议（素材库记录与 skyboxblock 项目侧校订）

本文件源自工作区素材库的 `来源与协议.md`，保留全素材库的来源记录，并加入 **2026-12-26 skyboxblock 项目侧复核**：
本模组实际只采用 `04-定稿` 的六套素材（见 §8）；其余条目是素材库记录，未作为本模组已采用素材的来源声明。
`asset-manifest.csv` 按资产／素材集登记代表文件，不表示一个立方体套的六个面各占一行。

> 就本模组实际采用的六套而言：五套为 **CC0 1.0**，可商用、可改作、无强制署名；银河一套为 **CC BY 4.0**，可商用、可改作，但**必须署名并说明改动**。
> - CC0 1.0 部分（Poly Haven、Screaming Brain Studios、Vladislav Zharkov 复古包）：无署名义务。
> - CC BY 4.0 部分（Solar System Scope）：**必须署名**，本项目使用 §2 与 §8 中经补充的署名文本。

---

## 1. Poly Haven — CC0 1.0

- 站点授权页：<https://polyhaven.com/license>
- 协议：**CC0 1.0 Universal（公有领域贡献）** —— 官方明确「所有资产均为 CC0，可免费用于任何用途，无需署名」。
- 收录：`01-天空` 全部 8 张（源自各资产的 *pure sky* 变体）+ 对应 8 个立方体 zip。
- 原始资产页（逐个）：
  - <https://polyhaven.com/a/kloofendal_48d_partly_cloudy_puresky>
  - <https://polyhaven.com/a/kloppenheim_03_puresky>
  - <https://polyhaven.com/a/kloppenheim_05_puresky>
  - <https://polyhaven.com/a/qwantani_dusk_2_puresky>
  - <https://polyhaven.com/a/belfast_sunset_puresky>
  - <https://polyhaven.com/a/kloppenheim_06_puresky>
  - <https://polyhaven.com/a/kloofendal_overcast_puresky>
  - <https://polyhaven.com/a/kloppenheim_02_puresky>
- 摄影 / 修图：
  - Greg Zaal（多数原始拍摄与处理）
  - Jarod Guest（pure sky 纯天空修图）
  - Dimitrios Savva（belfast_sunset 拍摄）
- 署名模板（**非强制**，建议写）：
  `Sky HDRI panoramas from Poly Haven (polyhaven.com), CC0 1.0. Photographers: Greg Zaal, Dimitrios Savva; sky edits: Jarod Guest.`

> 说明：下载的是 Poly Haven 官方提供的 **Tonemapped JPG**（不是 .hdr），已由官方做过色调映射，
> 因此不需要再自行 tonemap；原始分辨率高于本包内的 4096×2048，本包做了等比缩放到游戏友好的尺寸。

---

## 2. Solar System Scope — CC BY 4.0（需署名）

- 素材页：<https://www.solarsystemscope.com/textures/>
- 协议：**Creative Commons Attribution 4.0 International（CC BY 4.0）**
- 版权文本：<https://creativecommons.org/licenses/by/4.0/>
- 收录：`02-宇宙`
  - `宇宙_01_银河全景_SolarSystemScope_8192x4096.jpg`（原始 8k 星图 `8k_stars_milky_way.jpg`）
  - `宇宙_02_深空星野_SolarSystemScope_8192x4096.jpg`（`8k_stars.jpg`）
  - 以及同名的两张 `_提亮版.jpg`（gamma 0.55 派生，同属 CC BY 4.0）
- 署名模板（**必须**）：
  `“Stars + Milky Way” texture (8k_stars_milky_way.jpg) by Solar System Scope (solarsystemscope.com), licensed under CC BY 4.0 — https://creativecommons.org/licenses/by/4.0/`

  项目采用时的来源链接：<https://www.solarsystemscope.com/textures/>。需一并说明下游对素材的改动（本项目见 §8）。

> 注意：这两张是给 HDR 管线做的，8bit 下极暗（全图均值 0.24 / 1.44 每 255）。
> 素材库工具 `重建素材包.py` 额外生成了 `_提亮版`（gamma 0.55，均值提到可用范围）；改动已标注，仍受同一协议约束。skyboxblock 项目实际使用的是银河 `8k_stars_milky_way.jpg` 的提亮派生，见 §8。

---

## 3. ESO（欧洲南天天文台）— CC BY 4.0（需署名）

- 作品页：<https://www.eso.org/public/images/eso0932a/>
- 协议：**CC BY 4.0**（ESO 公开图像自 2018 年起统一为 CC BY 4.0）
- 收录：`宇宙_03_银河全景_ESO_6000x3000.jpg`（原始 `eso0932a.jpg`，6000×3000，7.2 MB）
- 署名模板（**必须**）：
  `ESO/S. Brunier — "The Milky Way panorama", CC BY 4.0, https://www.eso.org/public/images/eso0932a/`

> 下载时本机 schannel 无法完成证书吊销检查（`CRYPT_E_REVOCATION_OFFLINE`），
> 用 `curl --ssl-no-revoke` 取回，文件本身是 ESO 官方 CDN 原件。

---

## 4. Screaming Brain Studios（SBS）— CC0 1.0

- 作品页：
  - 多云：<https://opengameart.org/content/cloudy-skyboxes-0>
  - 行星地表：<https://opengameart.org/content/planet-surface-skyboxes>
- 协议：**CC0 1.0**，包内自带 `License.txt` 原文（已存为 `ScreamingBrainStudios-CC0-License.txt`）：
  > "All Screaming Brain Studios assets have been released under the CC0/Public Domain License.
  > You are free to use these assets in any and all projects, commercial or non-commercial,
  > with no restrictions, and can be released with or without credit."
- 收录：`03-老式游戏天空盒/B-多云全景`（25 张）、`C-行星地表全景`（32 张），均为 2048×1024 等距圆柱。
- 署名模板（**非强制**）：`Skybox panoramas by Screaming Brain Studios, CC0 1.0.`

---

## 5. Vladislav Zharkov（OpenGameArt：vladislavzh）— CC0 1.0（复古立方体）

- 作品页：<https://opengameart.org/content/retro-skyboxes-pack>
- 上游署名：OpenGameArt 作品页作者为 **vladislavzh**，其账号资料姓名为 **Vladislav Zharkov**，项目站点为 <https://vladislavzh.net>；包内 `README.txt` 只列站点，未出现 “VertexZero”。素材库文件 `VertexZero-RetroSkyboxes-README.txt` 沿用旧本地文件名，不是上游作者署名；项目文档统一改用 **Vladislav Zharkov（vladislavzh）**。
- 协议：**CC0 1.0**。包内原文：
  > "License CC0: https://creativecommons.org/publicdomain/zero/1.0/
  > You are free to use these skyboxes in personal and commercial projects."
- 收录：`03-老式游戏天空盒/A-复古立方体` 共 **20 套**（原包 19 套 + 附赠 Techno），每套 6 面 512×512 PNG。
- 署名模板（**非强制**）：`Retro skyboxes by Vladislav Zharkov (vladislavzh / vladislavzh.net), CC0 1.0.`

---

## 6. OpenGameArt 其余 CC0 作品

| 收录目录 | 作品页 | 协议 | 备注 |
|---|---|---|---|
| `03-.../D-太空立方体`（蓝1/绿1/橙0/青1） | <https://opengameart.org/content/space-skyboxes> | CC0 1.0 | 1024×1024×6 面，低分辨率复古太空 |
| `03-.../E-云层立方体` | <https://opengameart.org/content/clouds-skybox-1> | CC0 1.0 | 原为 BMP，已无损转 PNG |
| `03-.../F-阴天全景` | <https://opengameart.org/content/overcast-skybox> | CC0 1.0 | 512×256 等距圆柱，原包另有 EXR |

> 这三页的作者字段在 OpenGameArt 现行页面结构里抓不到稳定值（页面上的用户名同时包含评论区用户），
> 因此按「作品页链接」署名。**CC0 本身不要求署名**，若你仍想写，直接引用上面表格里的作品页链接即可。

---

## 7. 未收录 / 已剔除（附原因，方便你复核）

| 候选 | 原因 |
|---|---|
| OpenGameArt `space-skyboxes` 里的 `blue0` 组 | 只有 5 个面（缺 `up`），且多出的 `back.png` 与其它 5 面边缘都对不上（差值 13~15/255），无法作为立方体贴图使用，整组剔除 |
| ambientCG `NightSkyHDRI001/008`（CC0） | `ambientcg.com/get?file=NightSkyHDRI001_8K_HDR.zip`、`_4K_HDR.zip`、`NightSkyHDRI001_4K.zip` 等端点全部 404，API 查不到该 ID，放弃 |
| NASA SVS 4851 «Deep Star Maps 2020» | 高分辨率只提供 EXR/TIF（`starmap_2020_4k.exr` 34 MB、8k 124 MB），本机 Pillow 不能解码 EXR；它自带的 `_print.jpg` 只有 1024×512，做天空盒太糊。属于公有领域，需要的话可以另行转换（`oiiotool` / `imageio` 读 EXR 后转 PNG） |
| OpenGameArt `night-skyboxes`（Humus） | 标注 CC BY 3.0 且要求署名 Humus，画质与 CC0 方案重复，未收录 |
| OpenGameArt `skiingpenguins' skybox pack` | CC BY-SA 3.0（传染性协议），为避免给商用带来额外约束，未收录 |

---

## 8. skyboxblock 实际采用范围与 2026-12-26 项目侧复核

本模组只把 `skyboxblock素材/04-定稿` 的下列六套转换为内置贴图与方块图标。原始 HDR/JPG/PNG 不随模组 JAR 分发；五套 CC0 不要求署名，但本项目仍在上游记录中致谢。

| 内置贴图（均为 RGB PNG） | 实际采用的定稿输入 | 上游作品与作者 | 协议 | 本项目改动 |
|---|---|---|---|---|
| `kloppenheim.png`（4096×2048） | `kloppenheim_06_puresky_4k.hdr` | Poly Haven `kloppenheim_06_puresky`；Greg Zaal（原片）、Jarod Guest（天空修图） | CC0 1.0 | Radiance RGBE → 全局 Reinhard/sRGB，周期经度／极点平滑，32×32 方块贴图与图标 |
| `syferfontein.png`（4096×2048） | `syferfontein_6d_clear_puresky_4k.hdr` | Poly Haven `syferfontein_6d_clear_puresky`；Greg Zaal（原片）、Jarod Guest（天空修图） | CC0 1.0 | 同上 |
| `dusk.png`（4096×2048） | `天空_04_黄昏_qwantani_dusk_2_4096x2048.jpg` | Poly Haven `qwantani_dusk_2_puresky`；Greg Zaal（摄影）、Jarod Guest（处理） | CC0 1.0 | 官方 tonemapped JPG 缩至 4096×2048 后做周期经度／极点平滑，32×32 派生 |
| `galaxy.png`（4096×2048） | `宇宙_01_银河全景_SolarSystemScope_8192x4096_提亮版.jpg` | Solar System Scope“Stars + Milky Way”（`8k_stars_milky_way.jpg`） | **CC BY 4.0** | 素材库工具 gamma 0.55 提亮；Lanczos 缩至 4096×2048；周期经度／极点平滑；32×32 派生。署名与改动说明见仓库 `README.md` §8 和 `THIRD_PARTY_NOTICES.md` §7.1 |
| `lush.png`（2048×1024） | `行星_Lush_02.png` | Screaming Brain Studios `planet-surface-skyboxes`（`Panorama_Lush_02-2048x1024.png`） | CC0 1.0 | 解码像素与上游全景一致；周期经度／极点平滑，32×32 派生 |
| `apocalypse.png`（2048×1024） | `16_末日陆地_ApocalypseLand/末日陆地_{front,back,left,right,up,down}.png` | Vladislav Zharkov `retro-skyboxes-pack` 的 `Apocalypse Land/vz_apocalypse_land_*.png` | CC0 1.0 | 六面解码像素与上游一致；核对 12 条接边、约 3 像素窄带融合为等距圆柱，再做周期经度／极点平滑，32×32 派生 |

2026-12-26 更正了三处会影响“准确标注”的旧口径：

1. `kloppenheim.png` 与 `syferfontein.png` 的当前实际输入是 **4K HDR**，输出为 **4096×2048**；旧说明和旧证据 JSON 中的 1K/1024×512 是早期产物记录。`tools/prepare-r31-materials.py` 与当前源码、内置 PNG 和已构建 JAR 中的 PNG 哈希一致，均指向 4K。
2. 复古包作者不再写作无上游依据的 “VertexZero”，改为 OpenGameArt 页面可核验的 **Vladislav Zharkov（vladislavzh）**。
3. 银河署名补入作品名、官方素材页与完整改动链；仅 `galaxy.png` 及其 32×32 衍生贴图/图标需要 CC BY 4.0 署名。`Dimitrios Savva` 只参与素材库其他 Poly Haven 天空，不属于本模组实际使用的三套 Poly Haven 素材，已从本模组致谢名单移除。

逐件上游哈希、源文件像素比对、当前贴图复现与遗留构建产物说明见 [skyboxblock 天空盒素材出处与许可复核](<../SKYBOX-ASSET-LICENSE-AUDIT-2026-12-26.md>)。
