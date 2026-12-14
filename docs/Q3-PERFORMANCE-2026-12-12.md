# Q3 性能优化：第一阶段报告（2026-12-12）

**第一批低风险 CPU 热路径优化已完成。** 1.21.1 主线两轮同轨对照中，运动帧 `SUPPLEMENT` CPU P50 和帧尾间隔 P50 均下降，但幅度随运行漂移。26.2 两轮严格同轨对照中，`SUPPLEMENT` CPU P50 均下降约 8–9%，整帧中位数无稳定提升，尾部耗时也未普遍改善。这是隔离夹具结果，不是稳定 33% 的承诺、普遍 FPS 提升或发布验收。

## 生产改动

两线候选版本均为 **`1.0.8-test.19-q3-perf`**。1.21.1 的 section mesh 追加直接使用 `0..16` 的整数局部端点，去掉逐顶点的 `floor` 拆分；开启 combined 缓冲时，每个非空 range 只做一次整段 `arraycopy`。26.2 每个非空 slice 一次预留容量，再用局部游标按 XYZ 顺序写入。两版保持先形成绝对网格端点、再减相机、最后转 float；未改可见性／侧剔除规则、面数、材质、深度或 shader，也未改贴图。Q1 自定义大面、Q2 固定禁面仍是备选，未实现。

新增及更新的测量设施与生产写入改动分开看待：主线加入固定根帧数的采集工具和 probe，26.2 加入 opt-in 帧锁观察，Windows 运行时响应文件 I/O 修复通过 1,500 轮测试。

## 已完成的对照

单位均为 **ms**。变化量为 `(候选 − 基线) / 基线`，负值表示耗时下降。`SUPPLEMENT` 是 CPU 阶段耗时。根帧间隔在 1.21.1 指相邻根帧结束之间的间隔（根帧尾），在 26.2 指相邻根帧开始之间的间隔（`rootBeginInterval`）；两者均非 GPU 计时，只做同版本 A/B 对照，不跨版本横比或合并统计。

| 版本 / 运动阶段 | `SUPPLEMENT` CPU P50：基线 → 候选 | 根帧间隔 P50：基线 → 候选 | 本轮边界 |
| --- | ---: | ---: | --- |
| 1.21.1 第一轮 | 9.4181 → 6.3041（−33.1%） | 16.1804 → 12.4076（−23.3%） | 首轮的幅度不是稳定收益 |
| 1.21.1 第二轮 | 6.608201 → 6.2045（−6.1%） | 12.7314 → 11.528（−9.45%） | `SUPPLEMENT` CPU P99 略差 |
| 26.2 严格帧锁第一轮 | 2.1584 → 1.9647（−8.974%） | 15.4419 → 15.8001（+2.320%） | `SUPPLEMENT` CPU P99 略差；根帧开始间隔 P50 上升 |
| 26.2 严格帧锁第二轮（反序） | 2.1665 → 1.9894（−8.174%） | 16.7538 → 16.6810（−0.435%） | CPU P95/P99 下降，根帧开始间隔 P95/P99 上升 |

26.2 反序轮的尾部数据：

| 指标 | P95：基线 → 候选 | P99：基线 → 候选 |
| --- | ---: | ---: |
| `SUPPLEMENT` CPU | 2.8801 → 2.6112（−9.336%） | 3.2395 → 3.1210（−3.658%） |
| 根帧开始间隔 | 20.4959 → 21.0519（+2.713%） | 22.8929 → 23.7156（+3.594%） |

- **1.21.1：** Sodium 隔离夹具。每轮 A/B 各有 720/720 个目标帧，采样期 section 重建均为 0；A/B 逐行轨迹及几何记录一致，每轮 11 张对应 PNG 像素一致，60,216 个天空盒方块实体无缺失。两轮基线中位数本身有明显漂移，故分别列出，不取首轮幅度外推。证据：[第一轮](<../../artifacts/skybox-q3-20261212-1517/comparison-r1.json>)、[第二轮](<../../artifacts/skybox-q3-20261212-1517/comparison-r2-main.json>)。这两份文件内附的早期 26.2 tick 驱动对照不是下述严格同轨结果。
- **26.2：** Iris + Sodium、光影关闭；固定／转动／关闭天空控制各采 720 个根帧。每轮 A/B 各有 720/720 个目标帧，逐行同轨、同几何、零 section 重建，三张对应 PNG 像素完全一致。上表仅引用严格同轨的转动阶段；此前的 tick 驱动预跑轨迹不同，不作为收益依据。第二轮按候选 `q3-fl-candidate-r2-opt` 在先、基线 `q3-fl-baseline-r2-opt` 在后。证据：[严格帧锁第一轮](<../../artifacts/skybox-q3-20261212-1517/comparison-frame-locked-r1.json>)、[最终对照：主线第二轮与 26.2 反序第二轮](<../../artifacts/skybox-q3-20261212-1517/comparison-final-r2.json>)；最终对照两线的 `evidenceChecks` 均为 `true`，表示本次夹具证据检查通过，不等于发布验收。
- **样本边界：** 只测同机隐藏夹具内有限的根帧样本。固定、转动和关闭天空控制用于校验比较条件；轨迹、几何和像素一致并不消除 JIT 状态或运行间漂移。反序有助于检查运行顺序影响，但两轮结果不足以推定用户原场景帧率或普遍尾延迟收益。
- **26.2 基线出处：** [观测适配包](<../../artifacts/skybox-q3-20261212-1517/test18-q3-observed-mc26.2.jar>)仅用于测量，不发布，并非原冻结 JAR；SHA-256：`19086E7B513FA7F199CC7DBD8A7F97C20770D737B602900713E1910B5CAAA661`。它保留 test18 原 `SkyWindowRenderer.class` 的字节，只换入与候选同字节的 `Fixture262Client`、`SkyRenderPerf` 及其嵌套观察类，并更新 Fabric 版本／测试元数据；基线不含优化 writer，shader、贴图和其余生产资源不变。类级差异、输入与输出 SHA-256 见[基线适配审计](<../../artifacts/skybox-q3-20261212-1517/test18-q3-observed-mc26.2.audit.json>)。

## 验证范围与候选指纹

- 1.21.1 完整 `build` / `check` 通过，section 回归 3,810 checks，remap 审计通过；26.2 完整 `build` / `regAll` 通过，section 43 checks，核心 1,385 checks。跨线 localization reference 仍 skipped，是既有验证缺口。
- 本轮游戏/GPU 对照使用隐藏的隔离夹具并串行运行。用户指定的 VBS 已弹窗确认清理高显存程序；全部 GPU 实测结束、所有任务结果已收取、无残留夹具客户端后，已再次通过 VBS 通知用户可恢复程序。未改用户 PCL 实例、原存档或 shader ZIP。`HEAD` 仍为 `a375e9c`，未 commit 或 push；三份既有脏文件的 SHA-256 逐项不变，见[保留审计](<../../artifacts/skybox-q3-20261212-1517/preservation-audit-final.json>)。未知的特定漏剔现象未宣称修复，Iris、Distant Horizons、Immersive Portals 的广泛兼容与用户原场景性能未在本轮完整重验。

正常 Gradle 构建产物与以下两份最终留存候选的 SHA-256 分别相同。

| `candidate-jars-r2` 留存件 | SHA-256 |
| --- | --- |
| [1.21.1 候选](<../../artifacts/skybox-q3-20261212-1517/candidate-jars-r2/skyboxblock-1.0.8-test.19-q3-perf.jar>) | `8B2BF9115D58B27679A93833619FE796136A47AEFFFDF795ECA3859F24C6E554` |
| [26.2 候选](<../../artifacts/skybox-q3-20261212-1517/candidate-jars-r2/skyboxblock-1.0.8-test.19-q3-perf-mc26.2.jar>) | `31C952B4773E4429B92DEDE218979AF429B595CC2A9C8BEB343339C910E6771C` |

原冻结包保留在 `baseline-jars`：[1.21.1 test18](<../../artifacts/skybox-q3-20261212-1517/baseline-jars/skyboxblock-1.0.8-test.18-credits.jar>)、[26.2 test18](<../../artifacts/skybox-q3-20261212-1517/baseline-jars/skyboxblock-1.0.8-test.18-credits-mc26.2.jar>)，均未改动。证据链接指向当前工作区留存件；单独克隆源码并不包含这些运行产物。

## 复现命令（PowerShell）

从 `skybox-mod` 仓库根执行。使用同一 Windows 隔离夹具及其本地依赖、同一机器和运行配置；不要替换日常实例的 JAR。下面两个 Java 路径为本机实测路径，其他机器按实际安装位置修改。以下标签和输出路径用于新复现，若已存在则选新名称。逐条串行执行，发现非零退出即停止当前对照。

```powershell
$env:JAVA_HOME = 'D:\Program Files\Eclipse Adoptium\jdk-21'
$env:SKYBOX_JAVA25_EXE = 'D:\Program Files\Eclipse Adoptium\jdk-25\bin\java.exe'

$A = (Resolve-Path '../artifacts/skybox-q3-20261212-1517').Path
$MainBase = Join-Path $A 'baseline-jars/skyboxblock-1.0.8-test.18-credits.jar'
$MainOpt = Join-Path $A 'candidate-jars-r2/skyboxblock-1.0.8-test.19-q3-perf.jar'
$Probe = Join-Path $A 'skybox-validation-probe-q3-r1.jar'
$PortFrozen = Join-Path $A 'baseline-jars/skyboxblock-1.0.8-test.18-credits-mc26.2.jar'
$PortOpt = Join-Path $A 'candidate-jars-r2/skyboxblock-1.0.8-test.19-q3-perf-mc26.2.jar'
$PortBase = Join-Path $A 'test18-q3-observed-mc26.2-repro.jar'
$Audit = [IO.Path]::ChangeExtension($PortBase, '.audit.json')

python tools/run-shell-perf.py --label q3-repro-main-base --jar $MainBase --probe $Probe --warmup 6 --sample 8 --build-warmup 30 --edit-sample 3 --q3-motion --q3-sample-frames 720 --q3-yaw-step 0.5 --q3-perf-capture
python tools/run-shell-perf.py --label q3-repro-main-opt --jar $MainOpt --probe $Probe --warmup 6 --sample 8 --build-warmup 30 --edit-sample 3 --q3-motion --q3-sample-frames 720 --q3-yaw-step 0.5 --q3-perf-capture

python mc26.2/tools/make-q3-observed-baseline.py --frozen $PortFrozen --observed-opt $PortOpt --output $PortBase --observer-prefix dev/yg/skyboxblock/client/Fixture262Client --observer-prefix dev/yg/skyboxblock/client/SkyRenderPerf
python mc26.2/tools/run-skybox-perf.py --jar $PortBase --label q3-repro-port-base --variants opt --sodium --q3-frame-locked --frames 720 --size 1920 1009
python mc26.2/tools/run-skybox-perf.py --jar $PortOpt --label q3-repro-port-opt --variants opt --sodium --q3-frame-locked --frames 720 --size 1920 1009

python tools/analyze-q3-comparison.py --main-base build/render-regression/q3-repro-main-base --main-opt build/render-regression/q3-repro-main-opt --port-base mc26.2/build/render-regression/q3-repro-port-base-opt --port-opt mc26.2/build/render-regression/q3-repro-port-opt-opt --port-adapter-audit $Audit --output (Join-Path $A 'comparison-repro.json')
python mc26.2/tools/test-runtime-io.py --rounds 1500
```

26.2 两侧都显式用 `--variants opt`，避免在 test18 侧打开旧路径基线开关；`--sodium` 在该脚本中是 Iris + Sodium 且不启用光影。反序复测使用新标签，先跑候选，再跑观测基线；比较参数仍按包角色填写，而非运行顺序。构建回归先分别设置对应的 `JAVA_HOME`（主线 Java 21、移植线 Java 25），再在对应项目目录执行 `./gradlew.bat build check`（1.21.1）和 `./gradlew.bat build regAll`（26.2）。

[主线夹具](<../tools/run-shell-perf.py>)、[26.2 帧锁夹具](<../mc26.2/tools/run-skybox-perf.py>)、[观测适配器](<../mc26.2/tools/make-q3-observed-baseline.py>)、[比较脚本](<../tools/analyze-q3-comparison.py>)、[Windows I/O 回归](<../mc26.2/tools/test-runtime-io.py>)。比较脚本退出码 0 只表示分析完成；逐项读取 `evidenceChecks`、轨迹／几何、P50/P99 和画面结果。JSON 的 `releaseAccepted: false` 不会因分析成功而自动变为通过。
