# skyboxblock 26.2 / 1.21.1：shaderpack 与性能复核（2026-12-04）

## 范围与测试包

26.2 目标为 Minecraft 26.2 / Fabric Loader 0.20.1 / Fabric API 0.161.0 / Iris 1.11.4 / Sodium 0.9.2 / OpenGL 3.3；隔离机为 RTX 4060 Ti。光影源自用户指定的目录，复制到 `mc26.2/build/render-regression/tri-packs-final-r1/game/shaderpacks/`，sha256 与源相同：

- Bliss v2.1.2 (Chocapic13 edit)：`F41DB92ACC585FE9FFE0CC124D6ECAEA27CEF9DED91129EBC2A8E60226947B2C`
- BSL v10.1.5：`DBA1203E5FFFD13258A80C76A5DC6F42D0D682590B5893A6E915A13F8D4D314E`
- Complementary Reimagined r5.9.3：`FED6C879E732CF7FC7BC6570EBB1DEF43235AA7E96F62859FBDBDBFA0B484B38`

没有改 shaderpack 本体、原版客户端、PCL 实例或用户存档；场景只存在于隔离的 `build/render-regression` 游戏目录。

## 修改摘要

### 通用 Iris shaderpack 的 late overlay

此前天空窗在 Iris opaque pass 直接写 pack 的颜色/深度目标，pack 随后的 AO、阴影和 deferred/composite 可把天空块当普通不透明面处理；最终再用同一套早期深度/coverage 恢复颜色，可能造成角接缝暗边，且依赖不同 pack 的深度和合成时序。

现在仅在 ITRP 材质 bridge **未验证**的 Iris 路径中：

1. opaque 阶段不向 shaderpack GBuffer 绘写 sky face，而是在模组私有 coverage FBO 记录天空材质 owner 和反 Z 深度。
2. 经过 Iris final pass 后，在其最终颜色目标上重绘天空窗；以私有 sky-depth owner 与当前 world depth 做遮挡比较，并用 Iris 同一 translucent FBO 的前后快照保护真实透明/粒子内容。
3. 已审计的 ITRP 桥继续用原材质 MRT 与 scene-input 路径；原生 renderer / DH 路径不切换。

源码位置：[`SkyWindowRenderer.java`](../mc26.2/src/main/java/dev/yg/skyboxblock/client/SkyWindowRenderer.java#L575-L630)、[`window.fsh`](../mc26.2/src/main/resources/assets/skyboxblock/shaders/isolated/window.fsh#L42-L86)、[`SkyIrisTransparentMixin.java`](../mc26.2/src/main/java/dev/yg/skyboxblock/mixin/SkyIrisTransparentMixin.java#L10-L17)、[`SkyWindowRenderer` late pass](../mc26.2/src/main/java/dev/yg/skyboxblock/client/SkyWindowRenderer.java#L772-L857)。

### 静止大窗性能

两版的 CPU root geometry cache 现在也服务于普通 Iris shaderpack root view；位置/material batch 以 revision 持有 GPU VBO，几何未重建时只发 draw、不重复 `glBufferData`；变化视图继续 stream。资源在 renderer close / client teardown 释放。baseline 开关明确关闭这项新增缓存，因此能以同一 JAR 做 A/B。

- 26.2：[`SkyWindowRenderer.java`](../mc26.2/src/main/java/dev/yg/skyboxblock/client/SkyWindowRenderer.java#L91-L140)、[`SkyGlProgram.java`](../mc26.2/src/main/java/dev/yg/skyboxblock/client/SkyGlProgram.java#L14-L108)。
- 1.21.1：[`SkyWorldRenderer.java`](../src/main/java/dev/yg/skyboxblock/client/SkyWorldRenderer.java#L73-L110)、[`SkyMesh.java`](../src/main/java/dev/yg/skyboxblock/client/SkyMesh.java#L14-L117)。

这项优化只在静止、key 命中根视图上免重复顶点上传；相机/矩阵变化、实体或 chunk 变化、secondary/portal/shadow 等场景按旧路径重建，不能泛化成活动 pack 下所有帧都有同等收益。

### F3

两线的 F3 现在为内置风格显示简短中英译名，并翻译 `pack/Iris not verified` 状态；动态未知错误仍保持短原文。两线 `en_us.json` 与 `zh_cn.json` 当前各有 139 个键且集合一致。格式/语言回归见两版 `SkyF3DiagnosticsRegression`。

## 验证记录

### 构建与逻辑回归

- 1.21.1：`gradlew build --offline --no-daemon --console=plain --rerun-tasks`，BUILD SUCCESSFUL；`SkyGeometryRegression` 389,482 assertions、F3 46 checks、环境渲染 42,257、command 979、clock 68,012、section 19 等通过。
- 最终同步版 1.21.1：[skyboxblock-1.0.8-test.17-render-compat.jar](../build/libs/skyboxblock-1.0.8-test.17-render-compat.jar)，SHA-256 `4282959F0D9BD213B438500228FB088F6F26725EDE5B29B069487DC2880EBC25`；26.2：[skyboxblock-1.0.8-test.17-render-compat-mc26.2.jar](../mc26.2/build/libs/skyboxblock-1.0.8-test.17-render-compat-mc26.2.jar)，SHA-256 `884A877C77C1DFB47ECA60F9B54C5AABA1CF7C627360A3B69DE877AD97D309C0`。大型壳体 A/B 用的是 test.16 checkpoint JAR (`AD728600…`)；最终 test.17 另外完成了全量 build/check（26.2 含 regAll），本报告不把 test.16 样本称为 test.17 的直接长测成绩。
- 工作树 `git diff --check` 通过；没有 commit。
- 测试 JAR SHA-256：`AD728600A883ED13A24330CED6BA8121AB5CD2A1E031D4EAB065BDAF80E841C1`（base/opt 两个 process 使用同一 JAR）。perf CSV 与最终隔离截图位于 `mc26.2/build/render-regression/tri-pack-perf-final-{base,opt}/control/`。
- 压测程序先用近景 sandstone/blue-concrete 背板稳定相机；该 CSV 场景下 sky shell 被背板挡住，且 opt 的候选 face 数比 base 少（58,896 vs 69,108）。故该轮能佐证巨大静态候选/补扫工作下降，不能单独证明所有 60k 几何像素完全等价。
- 另将两边同一世界的近景背板移除，在相同晴天、time=30000、位姿上再次捕获实际可见壳体：两版图像 mean RGB delta **0.424/255**，通道 P99 **4/255**，最大 **177/255**（少量边缘/天空时序像素）；图像保存为 `tri-pack-perf-final-{base,opt}/control/visible-shell-final.png`。测试方式仍为 960×600 隐藏窗口，dither/TAA 不承诺逐像素全等。
### 三包 26.2 截图烟雾验证

同一隔离版 L/顶板天空窗几何、相机与 960×600 隐藏窗口，三包均成功载入（Iris `shadersActive=true`、`irisError=Optional.empty`），截图保存在 `build/render-regression/tri-packs-final-r1/control/`：

- `final-clean-bliss.png`
- `final-clean-bsl.png`
- `final-clean-complementary.png`

- 透明守护修正后补做纯白窗口 probe：同一 Bliss scene、全屏覆盖位置，窗口中间 sample 仍呈自然天空色，说明真实透明块分支未被 paint-over；三包正式 L-shape smoke 同样呈现正确 sky viewport 与边缘。未将一次场景截图夸大为数学意义的零接缝结论。

### 60,216 方块 Bliss 静止窗同机 A/B

由 [`run-skybox-perf.py`](../mc26.2/tools/run-skybox-perf.py) 同一最终 JAR 运行 base（关闭几何/VBO cache）和 opt（开启），Iris+Sodium、Bliss v2.1.2、960×600、静止大 panorama shell、60 samples。创建的 6 个 `fill` 总计 60,216 个天空盒实体；CSV 明确记录每个样本的 `index_entries`。

| 统计 | base | opt |
|---|---:|---:|
| frame interval P50/P95/P99 | 51.57 / 58.46 / 63.07 ms | 16.49 / 17.91 / 18.53 ms |
| SUPPLEMENT CPU P50 | 19.55 ms | 0.0004 ms |
| opaque CPU P50 | 1.67 ms | 0.88 ms |
| index entries/sample | 60,216 | 0（cache hit） |
| faces/sample | 69,108 | 58,896 |

base / opt 中心墙被前景 sandstone 遮住，所以这一对 PNG **不作为天空窗 pixel-equality oracle**。两图最大通道差 15，99% 通道差不超过 4；主要用于确认场景时序没有整体颜色大幅漂移，不代替天空窗渲染 correctness 验收。GPU pipeline 的历史噪声/无效区也使逐像素 A/B 需用稳定同视图 fixture 单独判读。此数据是隔离隐藏窗口测试值，不可当作用户可见 FPS 保证；未在 2560×1440 实机直接测试。

## 保留事项

- Bliss ZIP 有明确 TAA jitter、蓝噪声与 dither pass；烟雾测试成功加载且较用户截图没有大块噪声破坏，但没有在与截图完全相同的 2560×1440 实际大场景/profile 进行时序 A/B。
- BSL v10.1.5 的 HIGH profile 会启用 TAA；Complementary 默认 profile 中 TAA 与 FXAA 是独立选项。它们对锯齿/噪声有影响，不能只依据 pack 版本名判定接缝根因。
- 仍建议在用户保存的 2560×1440 大墙机位依次切 Bliss、BSL、CR，并对每包做静止、转向、移动和 TAA/jitter 切换截图；核对角缝是否消失，再按同机窗口报告帧耗时。此最后实机复验未运行。
