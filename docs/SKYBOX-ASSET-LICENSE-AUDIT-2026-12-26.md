# skyboxblock 天空盒素材出处与开源许可复核

复核日期：**2026-12-26**。范围：模组内置的六张第三方静态天空贴图（`kloppenheim`、`syferfontein`、`dusk`、`galaxy`、`lush`、`apocalypse`）及其派生方块贴图、物品图标、署名声明的证据链。纯白／纯黑和运行时原版天空不属于这六套第三方素材。

## 一、结论

1. **六套素材的上游身份与许可证大类均可核验**：五套为 CC0 1.0，只有银河 `galaxy.png` 为必须署名并说明改动的 CC BY 4.0。项目 MIT 没有覆盖或改写这些第三方素材的许可，这一点标注正确；复古包作者写法另见下文更正。
2. **原声明有 6 类需要更正的不准确处**：两张 HDR 的天空仍写早期 1K／1024×512 输入输出；复古包作者写作上游查无依据的 “VertexZero”；银河的 CC BY 声明缺作品名、官方页面直链及后续接缝／极点改动；CC0 致谢误列未参与本模组素材的 Dimitrios Savva；素材清单对定稿范围不完整且“逐文件”表述过强；`mc26.2` 的声明副本存在失效相对链接。
3. 上述问题已在**源码侧文档、证据副本和 Modrinth 文案**中更正。`output/` 中已冻结的 JAR／ZIP 没有重写，其内仍带旧版声明文本；需下一次重新构建才会带入更正。

## 二、逐件核验结果

以下 PNG 的 SHA-256 已同时对比 `skybox-mod/src/main/resources`、`skybox-mod/mc26.2/src/main/resources` 和 `output/skyboxblock-1.0.8-test.22-editor/` 的主 JAR、源码 JAR、mc26.2 JAR，五处一致。当前 SHA-256 也已写入 [r31-material-assets.json](evidence/r31-material-assets.json)。

| 内置贴图 | 当前 SHA-256／尺寸 | 实际定稿输入 | 上游核验 | 协议与作者结论 |
|---|---|---|---|---|
| `textures/sky/kloppenheim.png` | `2c5d4846dfa9a57063401b4d257807e5b9e06187e8b4ac8a9b02f082720302b4`；4096×2048 | `kloppenheim_06_puresky_4k.hdr`，SHA-256 `1bebd7cb…b3053` | Poly Haven 官方 API 标为 “Kloppenheim 06 (Pure Sky)”，作者 **Greg Zaal（Original）／Jarod Guest（Sky edits）**；本地上游 4K HDR 与官方下载字节哈希一致，`prepare-r31-materials.py` 从该 4K 输入重算出的 PNG 哈希与内置件一致 | **CC0 1.0，正确**。旧说明写 1K／1024×512，错误，已改为 4K／4096×2048 |
| `textures/sky/syferfontein.png` | `4f80b5d28a54bb29dc5135782f38ffb5b2b486facc3d03b0344a2fa3f2b4b0f9`；4096×2048 | `syferfontein_6d_clear_puresky_4k.hdr`，SHA-256 `902e85dc…a206c` | Poly Haven API 标为 “Syferfontein 6d Clear (Pure Sky)”，作者 **Greg Zaal（Original）／Jarod Guest（Sky Edits）**；4K 官方档哈希一致并由生成器复现内置 PNG | **CC0 1.0，正确**。旧说明写 1K／1024×512，错误，已改为 4K／4096×2048 |
| `textures/sky/dusk.png` | `cc73e3d5efaf1ff23eaa537d932bd51ee33ecebf50e15d85c1fdac8b3f853caa`；4096×2048 | `天空_04_黄昏_qwantani_dusk_2_4096x2048.jpg`，SHA-256 `400fee5c…f2ab41` | Poly Haven API 标为 “Qwantani Dusk 2 (Pure Sky)”，作者 **Greg Zaal（Photography）／Jarod Guest（Processing）**；官方下载为 8192×4096 tonemapped JPG（SHA-256 `9c2936a3…55b32a`），用素材库脚本的 Lanczos＋JPEG q92 参数可字节级重建本地 4096 输入，生成器再复现 `dusk.png` | **CC0 1.0，作者与来源正确** |
| `textures/sky/galaxy.png` | `f2b9d4f424b844b01d48bd59c0af8ea7b65398ef38a68ee8e1c7465e95e7073e`；4096×2048 | `宇宙_01_银河全景_SolarSystemScope_8192x4096_提亮版.jpg`，SHA-256 `9803ca40…9f18a1` | Solar System Scope 官方下载 `8k_stars_milky_way.jpg`（页面名 “Stars + Milky Way”，8192×4096，SHA-256 `1fd005dd…1eafaf`）；素材库脚本对其执行 `uint8(pow(v/255, 0.55)×255)` 与 JPEG q92 保存，可字节级重建本地 8192 提亮版；项目再缩放并周期化得到 `galaxy.png` | **CC BY 4.0，正确且必须署名**。旧署名已补作品名、官方页面直链与完整改动链 |
| `textures/sky/lush.png` | `b58137ce860a1d4f4af12975e98bd6c9237ea21694b1855e0da02b768a7856fc`；2048×1024 | `行星_Lush_02.png`，SHA-256 `c64491db…ae6e7c` | OpenGameArt `planet-surface-skyboxes` 页面作者 **Screaming Brain Studios**、许可 CC0；官方全景包内 `Panorama_Lush_02-2048x1024.png` 与本地输入**解码像素逐点一致**（上游文件因压缩编码不同，哈希为 `63cf6a88…0439ac`）；生成器复现内置 PNG | **CC0 1.0，正确** |
| `textures/sky/apocalypse.png` | `2f652782dc8ca5c1278072a3ed30eaa15099b5053338cf473fcd4d59ac0be109`；2048×1024 | `16_末日陆地_ApocalypseLand/末日陆地_{front,back,left,right,up,down}.png` | OpenGameArt `retro-skyboxes-pack` 页面列作者 **vladislavzh**（账号姓名 **Vladislav Zharkov**）；官方 ZIP 内 `Apocalypse Land/vz_apocalypse_land_*.png` 六面与本地输入**解码像素逐点一致**；生成器复现内置 PNG | **CC0 1.0，正确**。作者名不应写 “VertexZero”，已更正 |

`lush` 与 `apocalypse` 的本地输入经 Pillow 重编码，所以文件 SHA-256 与官方 ZIP 内条目不同，但解码后的 RGB 像素完全一致；这不影响出处结论。

## 三、官方来源与当时页面口径

- Poly Haven：[许可页](https://polyhaven.com/license)明确所有资产为 CC0 1.0，可商用、可再分发、无需署名；[kloppenheim_06_puresky](https://polyhaven.com/a/kloppenheim_06_puresky)、[syferfontein_6d_clear_puresky](https://polyhaven.com/a/syferfontein_6d_clear_puresky)、[qwantani_dusk_2_puresky](https://polyhaven.com/a/qwantani_dusk_2_puresky) 的作者字段由公开 API 读取，并与官方原档哈希互证。
- Solar System Scope：[Solar Textures](https://www.solarsystemscope.com/textures/)页面列出 “Stars + Milky Way”及 `8k_stars_milky_way.jpg`，写明 “Distributed under Attribution 4.0 International license: You may use, adapt, and share these textures for any purpose, even commercially”，链接到 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)。因此本项目必须保留作者／来源、许可链接并说明改动，不能把银河标成 CC0 或项目原创。
- Screaming Brain Studios：[Planet Surface Skyboxes](https://opengameart.org/content/planet-surface-skyboxes)页面标 CC0，正文说明可商用、可非商用、署名可选；官方全景包中的 `Lush_02` 与本地像素互证。
- Vladislav Zharkov：[OpenGameArt 作品页](https://opengameart.org/content/retro-skyboxes-pack)显示作者 `vladislavzh`、许可 CC0；[作者账号页](https://opengameart.org/users/vladislavzh)显示姓名 Vladislav Zharkov 和站点 vladislavzh.net。官方 ZIP 内 `README.txt` 只列该站点及 CC0，不含 “VertexZero” 字样；上游没有依据把 VertexZero 当作作者别名。

## 四、已更正事项

| 编号 | 旧情况 | 处理 |
|---|---|---|
| 1 | `THIRD_PARTY_NOTICES.md`、素材证据映射、`HDR-SUPPORT-TEST-2026-11-07.md` 和 `r31-material-assets.json` 写 1K HDR、1024×512；生成器已经使用 4K；`docs/evidence/README.md` 记录了“三处口径未统一” | 以实际内置 PNG 和 JAR 为准：只有 4K 输入能复现当前 SHA-256。声明、技术说明、证据 README、JSON 统一为 4K／4096×2048；1K 记录只属于早期产物 |
| 2 | 多处把复古包作者写作 VertexZero | 改为上游可核验的 **Vladislav Zharkov（vladislavzh）**；仅保留旧证据文件名的历史说明 |
| 3 | 银河旧署名只有泛称 “Night sky textures”，未写作品名和官方页面 URL，改动说明漏掉周期接缝／极点平滑 | `README.md` §8、`THIRD_PARTY_NOTICES.md` §7.1、Modrinth 文案及来源协议统一补全作品名、官方链接、许可链接和“提亮 → 缩放 → 周期平滑 → 32×32 派生”的改动链 |
| 4 | `THIRD_PARTY_NOTICES.md` 的 CC0 致谢列出 Dimitrios Savva | 他只在素材库其他项目 `belfast_sunset_puresky` 的作者字段出现，不是本模组采用的三套 Poly Haven 素材作者；已从本模组致谢移除 |
| 5 | 证据清单只按代表文件记录，`04-定稿` 没有银河提亮版和末日陆地两行，部分定稿直链为空，却被描述成“每个文件单独记录” | 项目侧清单补两行至 59 条、补官方直链并校准作者；来源文档说明“按资产／素材集登记”，并新增 §8 只列六套实际采用范围；上游素材库原件保留不改 |
| 6 | `mc26.2/THIRD_PARTY_NOTICES.md` 与根声明同文，但 `AUTHORS.md`、`tools/`、`docs/` 相对链接在 `mc26.2/` 下失效；`mc26.2/NOTICE` 的证据目录链接也失效 | `mc26.2` 两文件的共享文件链接改为 `../`，逐条验证本地目标存在 |

## 五、构建产物与复核边界

- 本次复核只改源码侧声明、证据文档、Modrinth 文案，没有改任何上游素材、贴图或已交付构建产物，也没有提交或推送 Git。
- `output/skyboxblock-1.0.8-test.22-editor/` 的 JAR 实测包含**当前正确的六张 PNG**，但其 `THIRD_PARTY_NOTICES.md` 仍是旧文本（SHA-256 `ab0a077950d9147b51e8de7ffeaa3328fd154d4e2565cfbf24b87cb430dab3c0`），证据 ZIP 中 JSON 也仍是旧版。冻结历史不静默覆盖；下次构建／打包后才更新包内声明。
- 素材库原目录 `skyboxblock素材/` 保留此前第三方整理文案（含 VertexZero 旧称呼、通用“逐文件”表述）；它们不是当前模组构建读取的声明来源。当前有效口径以本仓库文档和本报告为准。
- 核验基于 2026-12-26 当时可访问的官方页面、API、下载包及本地二进制哈希；许可证与页面信息以后可能变化，本次只确认当时标注事实与来源链。
