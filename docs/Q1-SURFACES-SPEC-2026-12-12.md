# Q1 独立天空表面执行规格（2026-12-12）

## 用户已确认
- 1.21.1 与仓内 mc26.2 同步；保留旧天空方块与已有 Q3/用户改动。
- 首期：平面、静态圆柱弧面、球面片/完整球面；自由控制点、动态形变不属于本轮。
- 完整编辑物品、预览、精确参数、正反面、列表管理、分组、阵列、模板、撤销重做；物品界面与指令功能对等。
- 纳入经回归验证的低风险优化，先验证主线前景历史失效键。
- 游戏/GPU 测试前用已有 VBS 工具通知并等待清场确认，之后双线串行；本文件不是清场确认。
- 不提交/推送 git。

## 产品语义
- 独立、零厚度、无碰撞、按世界持久化的对象；参考方块只用于定位，不绑定方块/锚点区块生命周期。
- 世界坐标以 double 保存；面身份 UUID 与渲染材质 owner 分离；名称在当前世界文档内唯一。
- 中心为几何原点。平面局部 XY，正面 +Z；圆柱绕局部 Y，正面向外；球面正面向外。角度单位为度。
- 旋转采用 R_y(-yaw) * R_x(pitch) * R_z(roll)，与 MC 的 yaw/pitch 朝向约定协调。
- cylinder: x=r*sin(t), y∈[-height/2,height/2], z=r*cos(t)，t∈[-arc/2,arc/2]。
- sphere: (r*sin(t)*cos(lat), r*sin(lat), r*cos(t)*cos(lat))；t 同 arc，lat 为 latitudeMin..latitudeMax。
- 完整球面为 arc=360, latitudeMin=-90, latitudeMax=90；显式处理极点退化与接缝端点一致。
- 单面 front/back 或 both；backStyle=same 跟随正面，可选不同样式。曲面每片三角形按几何面向决定正/背，不只按曲面中心判断。
- 样式按面选；天气/时钟暂沿用现有世界/玩家环境，不创建每面独立时钟。
- 适度静态细分，低/中/高预设和自定义 segments/rings；网格按几何参数缓存，不因天空时间重新生成。
- 尺寸上限、面数和三角形总量显式预算；无 NaN/Inf、零负尺寸、无限分配。大面按 bounds 判距，不按中心点错误剔除；不强制加载地形。
- 相交面按几何深度；共面不同材质应采用稳定顺序并给出编辑提示，不依赖 HashMap 顺序。所有 pass 一致。

## 公共纯 Java 核心 API（两线完全相同；核心负责人创建）
包 dev.yg.skyboxblock.surface。仅 Java21 + 已有 Gson，不依赖 MC 客户端或游戏类型。

### SurfaceModel
- public static final String DEFAULT_STYLE = 实际的 skyboxblock:sky_block（核心须核对 SkyStyle 原值）
- public static Spec create(Map<String,String> properties)
- public static Spec patch(Spec source, Map<String,String> properties)
- public static Mesh mesh(Spec spec)
- public static String encodeSnapshot(long revision,List<Spec> surfaces,Map<String,List<Spec>> templates)
- Spec 必须提供 public getters: id()/name()/dimension()/shape()/x()/y()/z()/yaw()/pitch()/roll()/width()/height()/radius()/arc()/latitudeMin()/latitudeMax()/segments()/rings()/frontStyle()/backStyle()/sides()/enabled()/locked()/group()/tags()/revision()，以及 properties():Map<String,String>。id 与 shape 均返回 String，tags 返回 Set<String>。
- properties 的规范键名等于上述 getters；create 自动给出 UUID、默认值；patch 除 id 以外按键更新，不更改其他字段；未知字段拒绝，不静默忽略。
- Mesh 提供 positions():double[]、bounds():Bounds、triangles():int。positions 是旋转后的局部 XYZ 三角形序列（尚未加中心），正面 CCW，调用方只读；Bounds 为世界空间，提供 minX/minY/minZ/maxX/maxY/maxZ 与 distanceSquared(double x,double y,double z)。
- 若增加实现内部 helper/构造器可以，不删除以上约定。

### SurfaceRepository
- public SurfaceRepository(java.nio.file.Path file) throws java.io.IOException
- public synchronized List<SurfaceModel.Spec> list()
- public synchronized SurfaceModel.Spec find(String idOrName)
- public synchronized long revision()
- public synchronized Map<String,List<SurfaceModel.Spec>> templates()
- public synchronized String snapshotJson()
- public synchronized Change apply(String actor,String action,String target,Map<String,String> values,long expectedRevision) throws IOException
- expectedRevision=-1 供已授权服务端指令使用；GUI 使用客户端文档 revision，冲突不覆盖，服务端回传新快照。actor 是玩家 UUID 或稳定控制台标记。
- Change 提供 revision():long、message():String、json():String（可供客户端 applyJson 的增量）、affected():int。提交先原子持久化再发布内存状态；失败不污染当前状态。
- action: create/update/delete/duplicate/array/transform/template_save/template_place/undo/redo。
- target: UUID 或 name，#group 选择组，tag:xxx 选标签，all 选全部；空 target 仅适合 create/undo/redo。
- create/update values 使用 Spec properties；多选更新作为一次事务。锁定对象须先显式 update locked=false，其他修改报错。
- transform: dx/dy/dz 与 yaw/pitch/roll 相对变换，可选 pivotX/Y/Z，组围绕统一支点旋转，朝向一致更新。
- duplicate: dx/dy/dz，可选 name；所有副本新 UUID，自动处理默认重名。
- array: countX/countY/countZ（均含原始位置）、gapX/gapY/gapZ，(0,0,0)不重复原件；一次事务且先做总预算检查。
- template_save: name 必填，将 target 对象组相对第一对象中心保存，更新同名模板可撤销。
- template_place: name 指模板，x/y/z 必填，可选 yaw/pitch/roll/group；新 UUID、相对布局保留。
- undo/redo 按 actor 至少保存最近32次可变更操作，检查被修改对象版本避免覆盖其他编辑者；模板也涵盖。
- 新文件缺失则默认空文档；损坏文件保留原文件并显式报错；格式版本可验证，禁止加载未识别未来版本。

### SurfaceClientState
- public static final SurfaceClientState INSTANCE
- synchronized public boolean applyJson(String json)（支持 snapshot 与 Change.json 增量，陈旧更新忽略，跳号抛错触发重同步）
- public clear()/revision()/list()/templates()
- public setPreview(Spec spec)/preview()（null 清空）；select(String id)/selectedId()
- public List<Spec> effective(String dimension)：启用的持久对象，加本地预览；预览同 UUID 替换持久对象，不画两遍。稳定排序。
- 客户端断线必须 clear；预览不持久化、不发每帧网络请求。

## 游戏端适配分工与入口（负责人仅改自有文件，公共入口由 lead 集成）
- 服务端负责人：两线新增 surface/server、surface/network 与 SurfaceItems；入口 dev.yg.skyboxblock.surface.server.SurfaceServer.register()。不得编辑公共 SkyboxBlockMod/SkyboxNetworking/SkyboxServerCommands。
- 客户端负责人：两线新增 client/surface；入口 dev.yg.skyboxblock.client.surface.SurfaceEditorClient.register()。不得编辑公共 SkyboxBlockClient。
- 渲染负责人：两线现有 renderer/相关索引与回归、新增 client/SurfaceRenderBridge；可在 renderer 内调用桥接；不得编辑公共 initializer。
- lead：集成公共 initializer、构建配置、语言与物品资源、版本、文档、全局审查及验收。

## 服务端与网络契约（负责人落实并与客户端对接）
- 两个普通物品 skyboxblock:surface_editor、skyboxblock:surface_template。SurfaceItems public static Item EDITOR,TEMPLATE；register() 在 SurfaceServer.register 内调用，templateName(ItemStack) 与 templateStack(String) 供卡片引用已保存模板。
- 权威服务端 repository 按存档分离，存档根 serverconfig/skyboxblock-surfaces.json。按需建立，停服释放；维度为对象属性。
- /skyboxblock surface ...（plane 可作别名），包括 create/list/show/set/transform/delete/duplicate/array/group/template/undo/redo、发编辑器/模板卡；可另有 root /skyboxsurface 便于 alias。
- 两端共享操作语义/错误；权限沿用现有管理权限（2）并在反馈中显示；普通玩家获得编辑权限的可配置拓展不应绕过现有规则。
- C2S SurfaceRequestPayload(requestId:long,expectedRevision:long,action:String,target:String,json:String)，json为Map<String,String>；action=resync 不变更数据。
- S2C SurfaceSyncPayload(transferId:long,index:int,total:int,json:String)，大文档分片，每片≤16000字符且限制总UTF8字节和分片数，快照/增量重组后交给 SurfaceClientState.applyJson。
- S2C SurfaceResultPayload(requestId:long,success:boolean,message:String)。
- payload 位于 dev.yg.skyboxblock.surface.network，提供 TYPE/CODEC，循项目现有网络注册方式。
- 服务端成功提交广播增量，JOIN 发送完整快照；失败/版本冲突发送结果及重同步快照；检查真实连接与包体/参数预算。
- 客户端命名入口：SurfaceEditorClient.open()、openAt(double x,double y,double z,double yaw,double pitch)、request(String action,String target,Map<String,String> values)。服务端负责人向客户端负责人通报任何必要 API 细节。

## 界面要求
- 单编辑物品右键进入专用编辑；普通界面按钮覆盖全部功能，快捷键仅加速。
- 快速创建与两点建面；悬空定位；平面/圆柱/球面预设；实时预览，数字编辑+吸附，低中高/自定义网格精度。
- 管理列表支持名称/组/标签/维度筛选、隐藏/锁定对象、当前选中、批量对象、精确变换、分组/阵列/模板/撤销重做。
- 所有属性均有可见输入与帮助，不以“输入一段指令”代替图形功能。不同功能可分多个子页/模态页，避免挤满屏幕。
- GUI 每次操作基于服务器快照 revision；失败保留输入并显示错误，不假报成功。
- 无碰撞表面用解析/三角形 ray hit 选取，不依赖原版方块碰撞；背面/隐藏对象始终可从列表选择。
- 正面箭头、选中/预览轮廓与尺寸提示由渲染/客户端负责人协调；不得通过截图冒充实时预览。

## 渲染接入与边界
- 新面与旧方块共存，在根几何缓存检查之前考虑独立 surface revision；根缓存键/历史键必须纳入面变更，预览也须使缓存正确失效。
- 先将网格按 SkySkin 追加现有材质批次；使用同一几何参与 opaque/coverage/ITRP/final pass，保持两线深度与透明保护契约；不移除已存在的正确性保护。
- 两线单面规则必须显式实现，不能假设26.2已开启面剔除；镜像/曲面/正反不同材质要一致。
- 网格缓存与逐帧相机相对数据区分；不按曲面包围盒中心错误剔除，不逐格分解大面。
- 对用户自有 tools/render-regression.py、tools/analyze-contact-jitter.py、docs/CONTACT-EDGE-JITTER-2026-12-05.md 保持字节不变。

## 验收与交付
- CPU几何测试：三形状、法线/绕序、极点/360接缝、旋转、负坐标/远坐标、AABB、非法输入、预算、重复调用稳定性。
- 操作测试：原子持久化/损坏文件、增量/重连、权限/冲突、锁定、组变换/阵列、模板、撤销重做、多编辑者。
- 双线构建及已有回归；不得只靠新测试通过掩盖旧回归。
- 游戏内检查无旧天空块时新面仍绘制、预览/提交/列表编辑、三形状/双面、世界重进保存、透明前景/原生/Iris分支；未实测组合明确列出。
- 观测性能时逐项记录候选量/检查量/顶点/上传字节与pass，先等价再比较；不宣称未经测量的FPS收益。
