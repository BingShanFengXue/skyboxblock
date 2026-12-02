# 1.21.1 大型天空盒掉帧：同型根因、静态网格修复与 A/B 验证

日期：2026-11-29（Asia/Shanghai）  
对象：仓库根目录 `skybox-mod` 的 Minecraft 1.21.1 主线；不是 `mc26.2` 子工程。

## 结论

**1.21.1 也有相同的规模型 CPU 热路径，主要架构问题与 26.2 相同。** 旧版对 60,216 块完整壳体测得 23.39 FPS（整帧 P50 40.1748 ms）。test.13 静态网格缓存版测得 193.94 FPS（P50 4.9200 ms），P95 从 52.6725 ms 降到 6.0825 ms。八阶段的新版与旧版截图、相机及两组矩阵均逐项相同；Anvil 中的 60,216 个天空盒实体位置精确匹配。切除 132 块会产生 14,732 个像素变化，补回后与切除前像素差为 0，证明块更新会失效并重建缓存。

所以这不是 26.2 才有的问题。主要成本来自每帧枚举天空盒方块实体、检查六个邻面、重建材质顶点批次与补扫完整空间索引；在静止的大建筑中，这些几何数据多数帧完全不变。

## 1.21.1 用户可复核的 A/B

相同隔离压测工具、相同探针、同一机器与配置：Minecraft 1.21.1、Sodium 0.6.7、Fabric API 0.116.15、Iris/DH/IP 未加载、1920×1009、固定机位、60,216 个天空盒方块。测试窗口保持隐藏，因而用帧时间比较，不将隐藏窗口 OFF FPS 当作用户可见窗口上限。

| 指标 | test.9-f3 原版 | test.13-static-mesh | 改善 |
|---|---:|---:|---:|
| 天空开启平均 FPS | 23.39 | 193.94 | 约 8.3× |
| 开启帧时间 P50 | 40.1748 ms | 4.9200 ms | 降低约 87.8% |
| 开启帧时间 P95 | 52.6725 ms | 6.0825 ms | 降低约 88.4% |
| 开启帧时间 P99 | 97.6792 ms | 6.9593 ms | 降低约 92.9% |
| 同场景关天空 P50 | 3.8945 ms | 3.1937 ms | 基线有运行间波动 |

独立阶段 on-a：P50/P95 从 39.5850/55.9431 ms 降到 4.7915/5.9681 ms；普通引擎 BER 收集数从 50,360 变成 45,579，但 RGB 截图逐像素相同，说明被略去的是该视角最终图像不受影响的重复候选。稳态 on-b 两版收集数都是 50,360，P50/P95 仍从 40.5980/52.3910 ms 降到 5.0293/6.1898 ms，确认收益不是单由候选数量差异造成。

- 旧版同场景 pooled：746 个 on 间隔，P50/P95/P99 = 40.1748/52.6725/97.6792 ms；off = 3.8945/5.4214/6.3601 ms。
- 新版同场景 pooled：6,204 个 on 间隔，P50/P95/P99 = 4.9200/6.0825/6.9593 ms；off = 3.1937/4.1104/4.8627 ms。
- 测试断言：60,216 个预期壳体实体，磁盘实际正好 60,216，无缺失、额外或重复；两组 on 截图、移位前后参数和 9 个 sentinel 均一致；编辑/恢复测试通过。
- 帧阶段探针没有记录 root spatial-index entry 数，所以报告不声称已直接量出新版本每帧索引条目。BE-distance 快捷路径和测试图像/实体结果、八阶段累计帧时间共同证明了静态复用路径。

跨版本机器报告：[cross-version-comparison.json](../build/render-regression/shell-1211-test13-static-mesh-r1/cross-version-comparison.json)。旧/新原始结果在 `build/render-regression/shell-1211-test9-r1/` 与 `build/render-regression/shell-1211-test13-static-mesh-r1/`：两边各保留 `shell-report.json`、`r30-results/run-summary.json`、逐帧 `.bin/.csv`、PNG、客户端日志及完整隔离实例。旧/新 run-summary SHA-256 分别为 `85deeb41fb2f7f896ff9d6583763eab030f2f37d437e61bdb42a8ff448126b4c` 和 `f80b64ab4d419f798ae61f3703b7d4cbc4d44864d14ad3ee50bafbd96e7fb507`。

**同一会话的历史关切：**用户引用的 QQ 实测原话是“**修了帧数提升了但是更新不及时了**”，而任务目标写明“**遮挡后快速显露缺面**”。[旧会话输入摘录](<C:\Users\Chamu\.dsh\storages\session_projcache\sessions\session-2e1da98c-74f3-4376-9566-ac1b96224772.json#L291-L299>)。test.13 A/B 除性能外也做了静态视角下 cut 132 blocks / restore 以及 moved 对照：切除改变 14,732 像素，恢复图像与开场壳体 0 像素差；这直接验证 1.21.1 的客户端区块写入 epoch 与 position cache 失效生效。报告详见下面的 test.13 cut/restore 结果。它覆盖本次复现几何和一类实际世界编辑，不声称穷举所有网络 chunk 负载与 Sodium 列表时序。

## 根因与迁移的优化

现有 [SkyWorldRenderer 收集路径](../src/main/java/dev/yg/skyboxblock/client/SkyWorldRenderer.java#L376-L451)：

1. 每个有效天空盒实体逐帧检查六个面；原 [SkyBlockEntity.shouldRenderFace](../src/main/java/dev/yg/skyboxblock/SkyBlockEntity.java#L47-L53) 对每个面查询邻方块并建立相对 `BlockPos`。
2. 每个根视图再遍历附近已加载天空盒实体的空间索引；对每个候选项做距离/视锥判定、`seen` 去重和实时归属验证。
3. `HashSet<Long>` 将 packed block position 装箱；每帧建立新的 `Frame`/`MaterialBatch` 并重写位置数组。`SkyMesh` 的 VBO 虽跨帧复用，但仍对每个材质批次调用 `FloatBuffer.put` 和 `glBufferData(GL_STREAM_DRAW)` 全量上传。
4. 主线早已跳过原生无光影路径的不必要 world color 拷贝、coverage、透明和重复 canvas；这些固定项不是此处 60k 方块的主要成本。

本次在 [SkyBlockEntity](../src/main/java/dev/yg/skyboxblock/SkyBlockEntity.java#L9-L88) 加入按 geometry epoch 缓存的六面掩码；[SkyChunkGeometryMixin](../src/main/java/dev/yg/skyboxblock/mixin/SkyChunkGeometryMixin.java#L15-L25) 在客户端 `LevelChunk.setBlockState` 开始时失效 epoch，客户端 Fabric `CHUNK_LOAD`/`CHUNK_UNLOAD` 事件也使 epoch 前进；实体装载/卸载/状态变化同样使其前进。因此缓存覆盖的是 block state 改变的真实写入点，而非仅依赖 `sendBlockUpdated` 或天空方块自己的回调。

[SkyWorldRenderer](../src/main/java/dev/yg/skyboxblock/client/SkyWorldRenderer.java#L28-L125) 还加入每-view primitive `LongOpenHashSet` 与可复用的材质批次数组。静止根视图缓存键包含弱引用 world/renderer 身份、精确相机坐标、view/projection、天空方块距离、游戏 renderDistance 和 epoch。命中时通过 renderer distance=0 跳过 BER 提取及整次空间索引补扫，仍把缓存的材质批次按当前帧深度和天空环境正常绘制。失配时使用完整索引路径重建。

保守边界：几何缓存限定到 root/main 相机视图，并避开 Iris 活动、DH、Immersive Portals、镜像/portal/shadow、legacy、seam capture 和回归捕获；环境天空画布、深度、光影与其他逐帧输入仍各帧生成。移动/转向、距离变化、方块编辑、chunk 替换/卸载都会使 mesh 缓存失配；任何未覆盖的客户端 `LevelChunk` 写入也会因 Mixin 在方法入口失效。

F3 单独标记 `CACHED` / “网格缓存复用”；相关回归覆盖中英文 F3 标签、稳定命中视图键、坐标/矩阵/世界/距离/epoch 失配、六面规则与实体失效钩子。

## 构建、测试与交付

- `JAVA_HOME=D:\Program Files\Eclipse Adoptium\jdk-21`，项目 `.gradle-home`；`gradlew.bat build --offline --no-daemon --console=plain` 完成，包含 `remapJar` 与完整 `check`。
- 全部检查通过：主 render math/环境回归 389,473 assertions、server 命令 979、server backend 130、时钟 68,012、F3 40 项和剩余 test suites；另通过 `tools/verify-remap.ps1 -Target 1.21.1`，mixins/refmap 正确，named 引用 0，intermediary 引用 29。
- 新增 F3 缓存阶段中英文标签回归随 `environmentRenderTest` 执行；常规完整 `build/check` 已通过。运行期旧/新版 PNG 与 Anvil 对照如上。
- JAR：[skyboxblock-1.0.8-test.13-static-mesh.jar](../build/libs/skyboxblock-1.0.8-test.13-static-mesh.jar)，SHA-256 `128020b0052a2b20d7c7ac8f205966ea27fff9d592c685e00f2b110b463b632c`。
- 复现入口：[大型壳体 A/B 脚本](../tools/run-shell-perf.py)。测试工作树使用独立 `build/render-regression/<label>/` 游戏目录与本地测试 world，用户存档与 PCL 安装不替换。

**硬件/显示边界：**本次 1.21.1 运行通过 RTX 4060 Ti、Sodium 0.6.7；旧/新版都用隐藏窗口。因此可以可靠比较主线程负载和固定 root-frame interval，但它不是 GTX 1050 Ti 原生窗口可见的复现数字，也不承诺每台机器都到 194 FPS。26.2 的用户截图为 GTX 1050 Ti；结论只说明旧 1.21.1 同样有大规模 CPU 热路径，且已在隔离 1.21.1 主线下获得强正收益。