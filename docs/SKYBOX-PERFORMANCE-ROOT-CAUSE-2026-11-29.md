# 26.2 大型天空盒建筑掉帧：根因与修复验证

日期：2026-11-29（Asia/Shanghai）  
目标线：`skybox-mod/mc26.2`，截图中的 `test.9-f3`；`skybox-mod-26.2` 是 11 月 3 日的 port.2 历史副本，不是当前带 F3 诊断与 `/skyboxblock env render_skybox` 的活版本。

## 结论

主要开销是大量天空盒方块实体的 CPU 收集，而不是全屏 GPU 着色器：静止的 120×68×120 场景中，原实现每帧扫描数万条空间索引、反复检查方块邻面并重新拼装材质批次。用户 F3 已显示 **45,350 条索引实体／帧、31,660 个收集实体、79,356 个绘制面**，整帧 P50 **43.1659 ms**。在工作区同机同尺寸的大型壳体回归中，静态根视图网格缓存把全景场景的 P50 从 **45.822 ms 降至 22.915 ms**，SUPPLEMENT 阶段从 **20.722 ms 降至 0.001 ms**；截图像素保持完全一致。

## 用户截图中的直接证据

第三张 F3 截图显示：

| 指标 | 观测值 |
|---|---:|
| Minecraft / 分辨率 | 26.2 / 1920×1009 |
| 即时帧率、天空开启 | 约 22 FPS；用户图1读数约 25 FPS |
| 模组帧间隔 P50 / P95 / P99 | 43.1659 / 47.3015 / 49.7441 ms |
| BER 实体 | 2,162 常规 + 29,498 补漏 |
| 面 | 79,356 绘制 / 116,694 剔除 |
| 空间索引 | 33 列 / 386 桶 / 45,350 条目 |
| 目标与兼容 | 1920×1009；Sodium 启用，Iris shader pack 未运行，DH/IP 关闭 |
| 几何批次 | 2 次 draw，约 5.07 MiB 上传 |

关闭天空盒后约 118 FPS（约 8.47 ms/帧）。F3 的 45,350 索引条目与 31,660 个已收集实体，是每帧 O(N) 工作的直接规模证据。窗口仅 2 次绘制、约 5 MiB 上传，且没有活动 Iris/DH 合成链；这与数万实体的 CPU 收集/提交负载相符，和“单个复杂 shader 或多次无用整屏拷贝”不相符。

## 根因链路

1. `SkyBlockEntityRenderer.extractRenderState` 对每个实体调用 6 次 `shouldRenderFace`；原实现每面都会读取邻居方块状态并构造相邻 `BlockPos`。按截图的 31,660 个实体计，最多约 **189,960 次邻居查询/帧**。
2. `SkyWindowRenderer.collectSkippedSkyBlocks` 每个根视图遍历整个已加载实体索引，执行距离/视锥分类和补漏几何构建。截图中每帧有 45,350 条索引记录，29,498 个实体走补漏路径。
3. 每个视图都会重新构建位置批次；旧 `HashSet<Long>` 对位置键装箱，批次扩容后每帧释放大数组；每次 draw 又把完整位置数组传给 `GL_STREAM_DRAW`。
4. 旧 11 月 22 日性能矩阵最大只有 1,323 块墙，不能代表这类 6 万块规模；其分段计时也没有覆盖普通 BER 抽取部分。

## 修复

- 在 [SkyBlockEntity](../mc26.2/src/main/java/dev/yg/skyboxblock/SkyBlockEntity.java#L41-L110) 中缓存六面掩码；`setLevel`、`setRemoved`、自身状态变化，以及 [SkyBlock](../mc26.2/src/main/java/dev/yg/skyboxblock/SkyBlock.java#L29-L38) 的放置/邻接回调会推进几何 epoch。
- **test.13 后复核的缓存失效缺口**：26.2 主 mixin 清单没有 `LevelChunk#setBlockState` hook，原 test.13 的 epoch 主要从天空方块/BE 生命周期递增。为覆盖普通方块遮挡变更及完整区块替换，test.14 加入客户端 [SkyChunkGeometryMixin](../mc26.2/src/main/java/dev/yg/skyboxblock/mixin/SkyChunkGeometryMixin.java#L15-L26)、Fabric `CHUNK_LOAD/CHUNK_UNLOAD` epoch 事件，并把游戏 effective render distance 纳入 [GeometryKey](../mc26.2/src/main/java/dev/yg/skyboxblock/client/SkyWindowRenderer.java#L114-L132)。
- 在 [SkyBlockEntityRenderer](../mc26.2/src/main/java/dev/yg/skyboxblock/client/SkyBlockEntityRenderer.java#L20-L45) 中一次读取整个位掩码。
- 在 [SkyWindowRenderer](../mc26.2/src/main/java/dev/yg/skyboxblock/client/SkyWindowRenderer.java#L22-L27) 及其视图批次逻辑中改用按 slot 复用的 `LongOpenHashSet`、`PositionBatch` 数组，减少装箱、数组扩容和逐帧垃圾。
- 对无 Iris shader、无 DH/IP 的静止根视图，按世界身份、精确相机位置、view/projection、渲染距离和几何 epoch 复用完整批次。每帧校验后端的世界 epoch；命中时 BER 距离降为 0、渲染状态早退并跳过空间索引扫描。相机/投影/距离/世界发生变化时回退重建；其他视图与 Iris/DH/IP 路径不复用。缓存使用世界弱引用，资源释放时清空。
- **epoch 失效补强（test.14）**：此前 test.13 主 mixin 清单中没有 LevelChunk 写入 hook，geometry epoch 主要由天空方块实体生命周期及 SkyBlock 邻接回调推进。这能处理挖除天空实体，但不足以把所有普通方块/服务端批量 block update 直接确认为失效源。现在的 [SkyChunkGeometryMixin](../mc26.2/src/main/java/dev/yg/skyboxblock/mixin/SkyChunkGeometryMixin.java#L15-L26) 在客户端 `LevelChunk#setBlockState` 入口推进 epoch，并监听 Fabric chunk load/unload；[GeometryKey](../mc26.2/src/main/java/dev/yg/skyboxblock/client/SkyWindowRenderer.java#L114-L130) 同时纳入 skybox render distance 与游戏 effective render distance。于是普通邻接/遮挡写入、天空面写入、区块整体替换和距离更改都会令缓存失配。
- F3 阶段增加 `CACHED` / `网格缓存复用` 标记；[性能夹具](../mc26.2/tools/run-skybox-perf.py#L24-L61) 新增 60,216 块壳体及 Kloppenheim 全景，并加入 edit/cut/restore 对照。

## 同机性能回归

使用隐藏隔离客户端、固定机位（yaw 97° / pitch −36.5°）、1920×1009、VSync 关闭、Sodium 开启/Iris shaders 关闭、DH/IP 关闭、clouds OFF；每个场景预热 180 帧并采样 300 帧（首个无前序间隔样本剔除）。壳体由 6 条未超过 `/fill` 体积上限的命令生成，共 **60,216 个天空盒方块**；不复制既有区块或用户存档。

| 构建 / 场景 | 帧间隔 P50 / P95 / P99 (ms) | SUPPLEMENT CPU P50 (ms) | 索引条目/采样帧 |
|---|---:|---:|---:|
| test.9 原实现 / Kloppenheim 壳体 | 62.145 / 66.908 / 68.455 | 31.029 | 60,216 |
| test.10 面掩码与缓冲池 / Kloppenheim 壳体 | 45.822 / 54.636 / 62.249 | 20.722 | 60,216 |
| test.12 静止网格复用 / Kloppenheim 壳体 | 24.537 / 27.671 / 31.215 | 0.001 | 0 |
| **test.13 原静态缓存 / Kloppenheim 壳体** | **22.915 / 29.905 / 37.015** | **0.001** | **0** |
| **test.14 epoch-hardening / Kloppenheim 壳体** | **22.002 / 28.217 / 32.224** | **0.001** | **0** |
| test.13 静态缓存 / 原版天空壳体 | 22.590 / 26.340 / 29.613 | 0.001 | 0 |
| test.14 epoch-hardening / 同壳体关闭渲染 | 7.203 / 9.057 / 9.764 | 0 | 0 |

test.9→test.14 的 Kloppenheim 壳体 P50 从 62.145 ms 降到 22.002 ms（约 **65%**），P95 从 66.908 ms 降到 28.217 ms（约 **58%**）。test.13 隔离测试的 299 个有效命中帧中索引访问为 0。test.10 与 test.13 的 Kloppenheim 静态缓存截图逐像素一致（1920×1009，RGB 平均差 0、最大差 0）；test.14 编辑/恢复像素结果见下表。

### test.14 编辑/遮挡更新阶段

| 场景 | P50 / P95 / P99 (ms) | 绘制面数 | RGB 差异（与全景基线） |
|---|---:|---:|---:|
| 初始原版壳体 | 24.085 / 30.851 / 34.581 | 61,938 | 基准 |
| 全景壳体 | 22.002 / 28.217 / 32.224 | 69,032 | 全景基线 |
| 移除 132 个天空方块 | 21.974 / 27.131 / 31.864 | 68,814 | 18,117 像素变化 |
| 恢复天空方块 | 22.682 / 27.255 / 29.002 | 69,032 | 与全景基线 0 差 |
| 放置 132 个普通石块遮挡物 | 22.386 / 26.879 / 29.518 | 68,900 | 19,938 像素变化 |
| 移除普通石块 | 23.377 / 29.197 / 33.512 | 69,032 | 与恢复图 0 差 |
| 同壳体关闭渲染 | 7.203 / 9.057 / 9.764 | 0 | 不适用 |

所有修改在固定相机下执行；切换后截图立即出现新内容，恢复天空面或移除遮挡物后 PNG 均逐像素回到全景基线。测试使用隔离世界，不更改用户存档。

## 更新及时性与当前验证边界

在 `session-2e1da98c-74f3-4376-9566-ac1b96224772` 的 QQ 反馈中，用户明确写道：**“修了帧数提升了但是更新不及时了”**；会话目标还提及“遮挡后快速显露缺面”。[用户反馈摘录](<C:\Users\Chamu\.dsh\storages\session_projcache\sessions\session-2e1da98c-74f3-4376-9566-ac1b96224772.json#L291-L299>)。test.13 只提供静止网格性能 A/B，test.14 动态阶段则单独验证天空方块删/补与普通遮挡物加/移除会即时刷新视图。

## test.14 构建、回归与复现

- 最终构建：`gradlew.bat build regAll --offline --console=plain`，**BUILD SUCCESSFUL**。
- 26.2 test.14 JAR：[skyboxblock-1.0.8-test.14-epoch-invalidation-mc26.2.jar](../mc26.2/build/libs/skyboxblock-1.0.8-test.14-epoch-invalidation-mc26.2.jar)，SHA-256：`cc839ab06ac53c1a9b9a388684906bb8992d2fe6f097a8a78201b20d4c72e4b9`。
- test.13 静止性能数据：[panorama CSV](../mc26.2/build/render-regression/r60-static-mesh-opt/control/perf-large-shell-panorama.csv)、[off CSV](../mc26.2/build/render-regression/r60-static-mesh-opt/control/perf-large-shell-off.csv)；test.14 最终动态更新数据：[panorama CSV](../mc26.2/build/render-regression/r64-epoch-update-final-opt/control/perf-large-shell-panorama.csv)、[cut CSV](../mc26.2/build/render-regression/r64-epoch-update-final-opt/control/perf-large-shell-cut.csv)、[restore CSV](../mc26.2/build/render-regression/r64-epoch-update-final-opt/control/perf-large-shell-restore.csv)、[occluder CSV](../mc26.2/build/render-regression/r64-epoch-update-final-opt/control/perf-large-shell-occluder.csv)、[occluder removal CSV](../mc26.2/build/render-regression/r64-epoch-update-final-opt/control/perf-large-shell-occluder-remove.csv)。
- 默认运行器所用 PCL `saves/flat262` 在本机没有存档模板；测试通过 `SKYBOX_TEMPLATE_WORLD` 只读引用工作区已有 `perf4-262-base` 的 `level.dat/data`，而新 case 仍在 `build/render-regression/` 内建立空区块 world。

```powershell
$env:SKYBOX_JAVA25_EXE = 'D:\Program Files\Eclipse Adoptium\jdk-25\bin\java.exe'
$env:SKYBOX_TEMPLATE_WORLD = 'E:\DSHworkspace\DSHminecraft\skybox-mod\mc26.2\build\render-regression\perf4-262-base\game\saves\fixture'
python tools\run-skybox-perf.py --jar build\libs\skyboxblock-1.0.8-test.14-epoch-invalidation-mc26.2.jar `
  --label reproduce-static-cache --variants opt --frames 180 --size 1920 1009 `
  --sodium --scenes large-shell large-shell-panorama large-shell-cut large-shell-restore `
            large-shell-occluder large-shell-occluder-remove large-shell-off
```

## 使用范围

test.13 只复用同一 world、精确同一相机坐标及投影的静止根视图；移动玩家/改变观察方向时缓存失效并重建，面掩码缓存与 primitive/pool 优化仍保留。用户原始 TheBackrooms 存档和 PCL JAR 未替换；将 test.13 安装到实际客户端/服务器后，还需在原建筑机位验证 F3 的 `网格缓存复用` 与 P50/P95。