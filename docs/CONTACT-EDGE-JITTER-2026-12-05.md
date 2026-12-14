# 天空盒接触边抖动验证（2026-12-05）

## 结论

在隔离的 Minecraft 1.21.1/Fabric 夹具中，复现了**只在天空盒下边缘与地面相接的约 1 像素带内，最终帧随实际 TAA/FSR jitter 增加变化**。同一 JAR、同一相机、同一批实际 jitter 的负对照关闭 `SkySurfaceLayer` 私有 4× MSAA 后，这项额外变化基本消失。另在4×层保持开启时关闭 `SkyTemporalEdgeMask`，额外变化从接触线转移为邻近天空侧的大范围强烈闪动；因此单独关闭历史保护不是修复。

现有证据把问题定位到 **skyboxblock 末段 4× 覆盖层与抖动世界深度/前景保护分支的交互**。默认历史分支以 3×3 抖动深度建立并延续前景 mask；历史关闭时改走当前帧 3×3 深度 guard。两种分支都会在混合深度接触边上随 jitter 改变片元归属；本轮 A/B 将这类边界判定定位为根因范围。仍未导出每个屏幕像素实际采用的深度样本和历史 mask，故不将具体单个 depth tap 宣称为最终唯一触发项。

## 夹具与运行身份

- 客户端：Minecraft 1.21.1、Fabric；Iris 1.8.1、Sodium 0.6.7、iterationRP Alpha 0.8.31。
- 隔离光影设置：`FSR2_SCALE=2`、`MOTION_BLUR=false`。输出 1280×800；实际有效光栅 752×470，scale 为 0.5875×0.5875。
- 运行 JAR：`skyboxblock-1.0.8-test.18-credits.jar`，SHA-256 `1b028b8fe26a81f0e609d0db75e56bfb4adb0e9dddaa2a1b1cf14756f8f79d2208`。与 test.17 render-compat JAR 对照时，生产 class/shader 条目相同；差异仅作者/NOTICE、manifest 与版本元数据。
- 4×组：91 个静态/斜视/步行等场景全部结束，0 ERROR、0 fatal、0 render-thread violation；32 个固定相机采样记录 `surfaceLayerUsed=true`、`surfaceLayerSamples=4`、`itrpMaterialWrites=true`、`itrpBackgroundInjected=true`。
- 关闭私有4×层负对照：相同 JAR 只启用回归开关 `negativeSurfaceLayer`，运行 setup + 32 个固定相机采样，33/33 结束，0 ERROR、0 fatal、0 render-thread violation；私有层为 `false/0`。
- 关闭跨帧历史对照：保持私有4×层，添加 `--disable-edge-history`，setup + 32 个固定相机采样33/33结束；元数据记录 `edgeHistoryEnabled=false`，每帧仍 `surfaceLayerSamples=4`。
- 三组固定相机的 camera、worldView 和 inverse display VP 均各自恒定；raster scale 相同；各记录到 23 个不同 jitter，且三组的 23 个 float jitter 向量集合完全相同。A/B 因此不是“关掉光影”或换场景比较。
- 夹具使用自动场景命令及相机锁定；没有发送鼠标事件或点击。

## 接触线定位与量测

用捕获帧的实际相机矩阵，将 fixture 中天空窗下边缘 `(-13,140,16)..(13,140,16)` 独立投影至屏幕，接触线约从 `(1085.84,637.30)` 到 `(257.70,635.23)`。按与线距离分带，统计32帧每像素 RGB 时间标准差；另将重复 jitter 向量合并平均，再对 23 个实际 jitter 相位计算，结果如下：

| 到投影接触线的垂距 | 4×默认最终图 | 4×默认 pre-resolve | 4×关闭历史最终图 | 4×关闭历史 pre-resolve | 关闭4×层最终图 |
|---|---:|---:|---:|---:|---:|
| -1..+1 px（接触线） | **3.2068**（p95 13.534） | 1.4722（p95 4.767） | 1.4800（p95 4.768） | 1.4800（p95 4.768） | 1.4521（p95 4.685） |
| -3..-1 px（天空侧） | 0.3052 | 0.3042 | **12.3074**（p95 20.482） | 0.3057 | 0.2966 |
| +1..+3 px（地面侧） | 0.2763 | 0.2763 | 0.2743 | 0.2743 | 0.2778 |
| +3..+6 px（地面侧） | 0.2780 | 0.2780 | 0.2825 | 0.2825 | 0.2771 |

接触线 ±1 px 带内，正常历史分支最终图 range>15 有573像素，pre-resolve有293像素；关闭4×层负对照最终图有287像素。关闭历史的4×组在这一带回到 pre-resolve 水平（range>15均为293），但其天空侧 -3..-1 px 带有 **1311/1658** 像素 range>15，默认历史只有19/1658。换言之，关闭历史只把闪动从接触线移到了邻近天空，且大幅恶化，不能当成修复。

单位为每像素、每 RGB 通道的23个实际 jitter 相位均值之标准差。32帧中重复的 jitter 向量先合并平均。表中 p95 为像素 temporal-SD 的95分位；range>15 为至少一个颜色通道在23个 jitter 相位均值间最大值减最小值超过15的像素数。

接触线由实际相机矩阵投影得到；分析脚本自动验证三组 JAR SHA相同、相机及显示 VP固定、23个 jitter向量集合相同，并重算表格：[`analyze-contact-jitter.py`](<../tools/analyze-contact-jitter.py>)，输出[`contact-edge-jitter-analysis-r1.json`](<../build/reports/contact-edge-jitter-analysis-r1.json>)。默认分析：`python tools/analyze-contact-jitter.py`。

判别结果：**末段深度/前景保护分支导致接触边归属受 jitter 影响**，且跨帧历史路径与当前帧3×3回退路径会把变化放在不同空间位置。4×候选与 single-sample 负对照的 pre-resolve 接触带方差近似（1.4722 对 1.4521），默认 4×最终 resolve 在接触线抬升到3.2068；关闭历史则该处回到1.4800，却在天空侧增加到12.3074。抖动来源因此定位到 final resolve 的遮挡归属分支，不是天空图像原始输入或地面整个表面的普遍闪动。

## 源码对应关系

1. 最终 resolve 在 scale/jitter 有效时启用 `ForegroundEdgeGuard`，并把 scale/jitter 写入 `DepthUvTransform`；随后渲染私有覆盖层：[SkyWorldRenderer.java:808–864](<../src/main/java/dev/yg/skyboxblock/client/SkyWorldRenderer.java#L808-L864>)。
2. 私有层以显示分辨率的 4× MSAA FBO 绘制天空几何并解析覆盖率：[SkySurfaceLayer.java:55–93](<../src/main/java/dev/yg/skyboxblock/client/SkySurfaceLayer.java#L55-L93>)。
3. 最终 fragment 仍按变换后的 `depthUv` 读取世界深度，并由邻域前景保护执行 `discard`：[sky_resolve.fsh:39–79](<../src/main/resources/assets/skyboxblock/shaders/core/sky_resolve.fsh#L39-L79>)。
4. 前景历史本身也从 jitter 后世界深度的 3×3 邻域推断遮挡：[SkyTemporalEdgeMask.java:24–77](<../src/main/java/dev/yg/skyboxblock/client/SkyTemporalEdgeMask.java#L24-L77>)、[sky_edge_history.fsh:12–32](<../src/main/resources/assets/skyboxblock/shaders/core/sky_edge_history.fsh#L12-L32>)。

因此，4× MSAA 只能平滑私有天空几何的采样覆盖；世界遮挡仍通过抖动后的单采样深度选择前景归属。源码有两条互斥保护路径：启用历史时用 3×3 深度推导并延续前景 mask；关闭历史时改为当前帧 3×3 深度 guard。实验中默认历史分支把附加变化集中到接触线，关闭后则在相邻天空侧放大；这与“混合深度边缘的归属随 jitter 切换”相符。

## 复现命令

在仓库根目录运行；每次必须用全新 label：

```powershell
$scenes = @('joint-coplanar-setup') + (0..31 | ForEach-Object { 'joint-coplanar-static-{0:D2}' -f $_ })
python .\tools\render-regression.py --profile iris --suite joints --scenes ($scenes -join ',') `
  --shader 'iterationRP Alpha 0.8.31.zip' --shader-settings instance `
  --shader-option FSR2_SCALE=2 --shader-option MOTION_BLUR=false `
  --jar .\build\libs\skyboxblock-1.0.8-test.18-credits.jar `
  --timeout 900 --label UNIQUE_LABEL
```

关闭私有4×层负对照在同一命令增加 `--negative-surface-layer`；4×层但关闭跨帧历史则使用 `--disable-edge-history`。本轮仅改测试/分析工具：给 [`render-regression.py`](<../tools/render-regression.py>) 暴露 `joints` 套件、冻结该套件 shader time，并把 `skyboxblock.edgeHistory` 配置记录入 fixture；新增 [`analyze-contact-jitter.py`](<../tools/analyze-contact-jitter.py>) 做离线量测。**未修改任何生产渲染源码或 shader**。

## 保留事项与下一步

- 当前结论针对 1.21.1、Iris 1.8.1/Sodium 0.6.7、指定 ITRP、FSR2_SCALE=2 和该共面 fixture；尚未复现用户原始 2560×1440 存档/机位。
- 根因范围已从“方块纹理或普通 AO”收窄到“skyboxblock final resolve 的 4×覆盖层与 jitter 深度/前景归属交互”；历史 on/off 对照已完成。若继续拆分唯一触发项，下一步需在同帧导出 private-layer alpha、world depth、coverage owner/history、当前帧 guard 分类，并核对变化像素的 discard 归属。
- 暂不关闭 TAA、放宽深度容差或删除透明/地面保护作为修复；本次只做验证，没有改生产渲染逻辑。

## 原始证据位置

- 4×候选完整运行：`build/render-regression/contact-jitter-20261205-coplanar-fsr2-r2/`（91场景）。
- 关闭私有4×层负对照：`build/render-regression/contact-jitter-20261205-coplanar-fsr2-negative-r1/`（33场景）。
- 关闭跨帧前景历史：`build/render-regression/contact-jitter-20261205-coplanar-fsr2-no-history-r1/`（33场景）。
- 首次试跑因命令误选 `suite=all` 且旧 runner 未暴露 `joints` 而在 fixture 初始化时退出，没有截图或有效样本；失败批次保存在 `contact-jitter-20261205-coplanar-fsr2-r1/`，不计入以上结果。
