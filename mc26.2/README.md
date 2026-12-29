# skyboxblock — Minecraft 26.2

项目作者：**Bing6512**；代码与原创资源采用 **MIT**，第三方素材与法定归属见 [NOTICE](<NOTICE>) 和 [THIRD_PARTY_NOTICES.md](<THIRD_PARTY_NOTICES.md>)。

**AI署名**：**GPT-6.1-terra**、**GPT-6.1-sol**、**GPT-6.2-sol**、**GPT-6.2-astra**、**GPT-6.3-astra**、**DeepSeek-V4.1-Flash-1017**、**DeepSeek-V4.1-Flash-1214**。两版共用的贡献者名单见 [AUTHORS.md](<../AUTHORS.md>)；署名不构成独立版权主张。

## 天空面编辑辅助（开发版）

手持天空面编辑器，准星移开所有天空面，按住左 Shift 点一次右键切换编辑/移动模式。编辑模式下对空处右键进入概览和设置；移动模式下按住右键拖动天空面，松开提交。也可从「模组菜单 → Sky Box Block → 配置」进入设置。参见[拖动方向、编辑辅助与验收场景](<../docs/EDITOR-ASSIST.md>)。

## 天空面编辑器 test.22（2026-12-14）

`1.0.8-test.22-editor` 与 1.21.1 同步。新建与修改中的草稿离开时会提示确认。底栏提供创建或保存、放弃草稿和当前表面的删除确认。朝向使用六向下拉菜单，右上角箭头可撤销或重做本地草稿修改。

在「模组菜单 → Sky Box Block → 配置」或编辑器主页的「辅助网格设置」选择显示时机。默认仅编辑时显示，选择「瞄准时」即可在手持编辑器对准表面时显示网格。详见[操作说明和双版验收](<../docs/EDITOR-TEST22-2026-12-14.md>)。

## Q3 性能优化第一阶段（2026-12-12）

第一批低风险 CPU 热路径优化已完成。两轮严格同轨对照中，`SUPPLEMENT` CPU 中位数下降约 8–9%，整帧无稳定提升，尾部耗时也未普遍改善。见 [Q3 阶段报告](<../docs/Q3-PERFORMANCE-2026-12-12.md>)。

## 大型建筑性能修复（2026-11-29）

针对 120×68×120 建筑的逐方块 BER 热路径，新增邻接 epoch 面掩码、primitive `seen`、材质批次缓冲复用，以及静止根视图网格缓存。test.14 在 60,216 块壳体 Kloppenheim 回归中，test.9 P50 为 62.15 ms，test.14 为 22.00 ms；cache hit 后索引扫描为 0。针对历史“帧率提升、状态更新不及时”问题，test.14 加入客户端 LevelChunk 写入 epoch Mixin、chunk load/unload 失效及 Minecraft 游戏视距缓存键；天空墙切除/恢复和普通遮挡物加入/移除均有隔离实测，变化立即可见，恢复后像素完全相同。性能边界及复现方式见[根因与验证报告](<../docs/SKYBOX-PERFORMANCE-ROOT-CAUSE-2026-11-29.md>)。

- [test.14 epoch invalidation JAR](<build/libs/skyboxblock-1.0.8-test.14-epoch-invalidation-mc26.2.jar>)；SHA-256：`cc839ab06ac53c1a9b9a388684906bb8992d2fe6f097a8a78201b20d4c72e4b9`。

## 渲染距离与缺面兜底（2026-11-26）

```mcfunction
/skyboxcustom renderdistance            # 查询
/skyboxcustom renderdistance set 512    # 16..4096
/skyboxcustom renderdistance reset      # 恢复 256
```

默认 **256** 格、上限 **4096** 格，只影响本机；也可用 `-Dskyboxblock.skyboxRenderDistance=512`。服务器权威天空设置不会锁住本机距离，改完无需重启。

遮挡后快速显露时可能短暂缺面：本版在不透明绘制前遍历本模组维护的已加载天空盒实体索引补收漏掉的方块，不依赖原版可见区块列表，也不受 Sodium 接管方块实体提取的影响。详见[渲染距离与缺面复查](<../docs/RENDER-DISTANCE-2026-11-26.md>)。

## 天空盒性能与可见性（2026-11-22）

26.2 与主线同步 `/skyboxblock env render_skybox <true|false>` 和 `/skyboxblock player <目标> render_skybox <true|false>`，均使用原版布尔参数。默认显示，关闭仅使天空盒方块在世界中不可见，不影响碰撞。无光影/DH 合成需求时跳过两次透明缓冲复制；符合相同投影和尺寸的视图可复用天空画布。构建下载及 Iris 光影回归见 [性能与可见性报告](<../docs/SKYBOX-PERFORMANCE-2026-11-22.md>)。

## OpenEXR PIZ 导入修复（2026-11-22）

与 1.21.1 同步，自定义天空的 `.exr` 和以 OpenEXR 为容器的 `.tx` 现支持 **PIZ（压缩编号 4）**，并保留 NONE、ZIPS、ZIP。纯 Java 解码；原有 `.conf`、HDR 和 4096×2048 上限不变。将配置和它引用的图片放在同一 `config/skyboxblock/skyboxes/` 目录，重启游戏即可。仍只支持单部件、非 deep 的 RGB/RGBA 或 Y 图片，通道采样率须为 1×1；DWAA、DWAB 等其他压缩暂未支持。

两版构建与实样验证见 [PIZ 修复记录](<../docs/EXR-PIZ-IMPORT-2026-11-22.md>)。

## HTML 网页全景实验（2026-11-14）

26.2 同步支持 `.html` / `.htm` 静态全景快照，客户端默认关闭；服务端不启动浏览器并保留同一方块注册 ID。参数、性能额度、4K 截图回归与回退步骤见 [HTML-PANORAMA-EXPERIMENT-2026-11-14.md](<../docs/HTML-PANORAMA-EXPERIMENT-2026-11-14.md>)。

- 动态实验构建：[skyboxblock-1.0.8-test.2-html-dynamic-mc26.2.jar](<build/libs/skyboxblock-1.0.8-test.2-html-dynamic-mc26.2.jar>)；SHA-256 `566D4ABFE7222FE45E620C2C5D7A3BBE588B6F4FC73F15CB7DBA47171F88A84D`。默认动态开关关闭；详见实验说明。

## 多格式图片导入（2026-11-13）

1.21.1 主线的 EXR/TX/JPG/JPEG 图片导入、无图片字节限制与 ImageIO 临时缓存修正已同步到本目录；像素尺寸仍为 4096×2048，配置文件限制保持不变。当前最终包已用 Java25 构建并通过 `build regAll`。

- [最终多格式 JAR](<build/libs/skyboxblock-1.0.7-test.3-formats-port.1-mc26.2.jar>)；[多格式交付报告](<../docs/FORMATS-IMPORT-DELIVERY-2026-11-13.md>)；[上一轮 owner 修复报告](<../docs/CUSTOM-OWNER-FIX-2026-11-08.md>)。## 自定义材质归属修复（1.0.7-test.2-owner-port.1）

修复 HDR 与 PNG 自定义天空在 ITRP 下的后排互相透视，给每个 custom ID 分配独立的有效 coverage owner，生产 shader 和深度容差保持原样。

- [修复包](<build/libs/skyboxblock-1.0.7-test.2-owner-port.1-mc26.2.jar>)；[报告与复现](<../docs/CUSTOM-OWNER-FIX-2026-11-08.md>)；[修复前后实拍](<../docs/evidence/custom-owner-20261108/before-after.png>)。
- 以下 HDR 导入与 port.2 条目保留为历史基础。

## HDR 素材导入（1.0.7-test.1-hdr-port.1，2026-11-08，历史基础）

1.21.1 主线的 Radiance RGBE `.hdr` 解码器与回归原样移植到本目录。HDR 在启动阶段转换为适用于现有渲染链的 sRGB 显示纹理，尺寸上限 4096×2048、文件上限 40 MiB；PNG 保留 16 MiB。客户端打开目录指令与服务端帮助/反馈均提供中英文。

- [本地构建 JAR](<build/libs/skyboxblock-1.0.7-test.1-hdr-port.1-mc26.2.jar>)；[交付报告](<../docs/HDR-IMPORT-DELIVERY-2026-11-08.md>)；[最终包与四环境证据](<../docs/evidence/hdr-import-20261108/acceptance.json>)。
- 仍以 26.2 / Java 25 / OpenGL 为目标，沿用下述 port.2 渲染基础；不是原生浮点 HDR 输出或 EXR 支持。用户实例未自动替换。

## port.2 历史基线

本项目是[1.21.1 主线](<../README.md>)的 **26.2 Fabric 移植**，位于同一仓库的 `mc26.2/` 目录。`port.2` 重做了首版移植的天空渲染路径，并修复物品名称的描述键来源。

- 发布产物：[`skyboxblock-1.0.6-test.1-port.2-mc26.2.jar`](<https://github.com/BingShanFengXue/skyboxblock/releases/download/v1.0.6-test.1-port.2-mc26.2/skyboxblock-1.0.6-test.1-port.2-mc26.2.jar>)（Release 附件），SHA-256 `45c256728cdac6a75f3e71b1a1b6af1335de53e753702aa3dee79aa450c5daa8`。
- 本目录许可与 1.21.1 主线相同：代码 MIT（`LICENSE`），第三方归属见 `NOTICE` 与 `THIRD_PARTY_NOTICES.md`。

## 安装

- 产物：`output/skyboxblock-1.0.6-test.1-port.2-mc26.2.jar`；替换旧包，不要同时保留两个同 id 的模组。
- Minecraft **26.2**、Java **25**、Fabric Loader **0.20.1+**、对应的 Fabric API。
- 当前渲染实现针对 **OpenGL**；本轮不把 Vulkan、26.1 或 26.3 标记为已适配。
- Iris/Distant Horizons 为可选依赖；具体版本、实测项目和边界见[验证记录](<docs/PORT2-VALIDATION.md>)。
- 原 PCL 实例的模组、选项及光影配置不由回归工具覆盖；测试使用项目 `build/render-regression/` 下的隔离实例。

## 本轮修复

- 注册 `BlockItem` 时显式使用 `useBlockDescriptionPrefix()`，沿用与 1.21.1 一致的中英 `block.*` 语言键，不以重复 `item.*` 翻译掩盖注册问题。
- 撤掉 `START_MAIN` 中重入原版 `SkyRenderer` 的做法，不再让私有天空触发 Iris 的天空 phase 或未注册管线覆盖。
- 方块实体仅收集几何；在所属视图的不透明阶段写入天空颜色与真实深度，在 Iris final 后按 **材质归属 + 当前世界深度**恢复窗口颜色，保留前景及透明叠加。
- 全景在片元中通过完整逆 VP 的两个有限深度点重建无限远方向，避免逐顶点 UV 的透视拉伸、分块和走动摇晃错误。
- 使用原生天空状态/资源及独立场景绘制日月星、晨昏、雾与体积云；恢复云贴图 ARGB、透明裁剪、smoothstep 淡出及原生月纹 UV。
- 恢复 256 格可见距离与共享网格端点的 double-before-float 精度；恢复服务端/逐玩家环境与私有时钟消费，修正“锁定当前时间”的 ticks/相位单位混用。
- Iris 不透明目标获取失败、缺少颜色/深度附件或尺寸无效时，仅发一次告警并跳过该帧天空盒；GL 目标与状态仍由作用域恢复，不中断世界渲染。
- 对已审计的 ITRP 0.8.31/Iris 1.11.4，按包哈希、程序和纹理归属校验补齐真实 HDR 折射 scene input；暗风格只替换测光采样 atlas，原曝光 compute 和场景/泛光 RGB 保持不变。
- 新增可选的 DH 当前视图深度观察与门户视图隔离；不以“检测到模组”替代实机兼容性结论。

## 构建与回归

在项目目录中，使用已安装的 JDK 25：

```powershell
$env:JAVA_HOME = '<JDK 25 安装目录>'          # 本机需自备 JDK 25；无需改仓库文件
$env:GRADLE_USER_HOME = "$PWD\.gradle-home"
.\gradlew.bat build regAll --offline --console=plain
```

`--offline` 适用于已有完整依赖缓存的情况；首次构建去掉它让 Gradle 拉依赖。原生 GPU 验证另走[隐藏窗口 GL 回归](<tools/run-native-gl-regression.py>)；本机 GPU/运行库前置和结果在验证记录中列出。

### 实机验收工具

- [隔离实例与文件控制入口](<tools/runtime-regression.py>)：不操作原实例，记录正在使用的光影、真实机位、名称、窗口焦点和鼠标抓取状态。
- [五环境视觉矩阵](<tools/run-live-matrix.py>)：独立 CPU 全景 oracle、前后深度连续性、真实移动/旋转及非零 bob 变换。
- [原生高级回归](<tools/advanced-runtime-regression.py>)：自定义全景、日月、彩色/透明云重载、服务器时钟及首次登录快照。
- [GPU 输入取证](<tools/temporal-debug.py>)：仅显式测试开关启用时读取本模组的归属/深度/透明快照。

测试进程通过 `-Dskyboxblock.fixture.control=...` 明确启用夹具；普通游戏不启动文件控制、不隐藏窗口，也不阻止正常鼠标抓取。夹具进程在创建窗口时取消焦点请求、持续保持隐藏，并禁止鼠标抓取。

## 文档

- **当前结论**：[PORT2-VALIDATION.md](<docs/PORT2-VALIDATION.md>)。
- [本地化根因及负向回归](<docs/LOCALIZATION-26.2.md>)。
- [1.21.1 与 26.2 语义复核及误判纠正](<docs/CORE-SEMANTICS-REVIEW.md>)。
- [前景 TAA 轮廓与天空内部连续性的判据区分](<docs/TEMPORAL-ROOT-CAUSE.md>)。
- [旧 port.1 交付历史](<docs/DELIVERY.md>)保留供追溯，不作为 port.2 的验收证据；旧固定帧 `sky-frame.png`/`world-frame.png` 不参与本轮判定。

`src/legacy-1.21.1/` 和旧多版本分支保留为历史参照。本轮的准确目标版本由模组元数据限定为 26.2。
