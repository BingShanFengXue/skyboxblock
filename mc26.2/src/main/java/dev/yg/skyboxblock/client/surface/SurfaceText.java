package dev.yg.skyboxblock.client.surface;

import net.minecraft.network.chat.Component;

import java.util.HashMap;
import java.util.Map;

/** UI translations. Catalog columns are semantic suffix, en_us fallback, zh_cn resource handoff. */
final class SurfaceText {
    static final String PREFIX="gui.skyboxblock.surface.";
    private static final String CATALOG="""
        title|Sky surfaces|天空表面
        header|Sky surfaces / %s · rev %s|天空表面 / %s · 版本 %s
        nav.home|Home|主页
        nav.list|Surfaces|表面
        nav.templates|Templates|模板
        nav.close|Close|关闭
        nav.previous_rows|Previous rows|上一页
        nav.next_rows|Next rows|下一页
        page.overview|Overview|概览
        page.manage|Manage|管理
        page.new|New surface|新建表面
        page.edit|Edit surface|编辑表面
        page.actions|Selection actions|选中项操作
        home.world_tools|World tools · %s|世界工具 · %s
        home.pick|Pick at crosshair|准星选面
        home.two_point|Two-point plane|两点建平面
        home.floating|Floating surface|悬空建面
        home.groups|Surfaces and groups|表面与分组
        home.give_editor|Get editor tool|领取编辑工具
        home.refresh|Refresh document|刷新世界数据
        home.use|Use the editor on a visible surface to open its properties.|对可见表面使用编辑器，即可打开其属性。
        home.sneak_use|Edit: Use off a surface or Sneak + Use on it for overview. Left Shift + Use off a surface switches modes.|编辑模式下，点空处或潜行点面打开概览；空处左 Shift + 使用键切换模式。
        home.permission|Server permission level 2 is required to edit.|编辑需要服务器权限等级 2。
        edit.create_heading|Create a standalone surface|创建独立表面
        edit.create|Create on server|在服务器创建
        edit.save_changes|Save changes|保存修改
        edit.preview_show|Show preview|显示预览
        edit.preview_hide|Hide preview|隐藏预览
        edit.aim_point|Aim at point|瞄准取点
        edit.aim_air|Aim in air|悬空取点
        edit.two_corners|Two corners|选取两角
        edit.aim_distance|Aim: %s blocks|取点距离：%s 格
        edit.snap|Snap: %s|吸附：%s
        edit.snap_xyz|Snap XYZ|吸附 XYZ
        edit.off|Off|关闭
        edit.shape_hint|Shape: %s · The guide arrow marks the front.|形状：%s · 导向箭头指向正面。
        edit.center|Center and orientation|中心与朝向
        edit.dimensions|Dimensions · blocks / degrees|尺寸 · 方块 / 度
        edit.static_mesh|Static mesh quality|静态网格精度
        edit.front_back|Front and back materials|正反面材质
        edit.full_sphere|Full sphere|完整球面
        edit.sides|Sides: %s|显示面：%s
        edit.front_style|Next front style|下一种正面样式
        edit.back_style|Next back style|下一种背面样式
        edit.style_search|Style ID search|搜索样式 ID
        edit.style_search_tip|Filter the Next style buttons by any part of the style ID|「下一种样式」按钮仅切换 ID 匹配项
        edit.style_no_match|No installed style matches the search.|没有匹配的已安装样式。
        edit.same|Back = front|背面跟随正面
        edit.save|Save|保存
        edit.discard|Discard draft|放弃草稿
        edit.locked_hint|Locked: unlock via Selection actions before changing geometry.|此表面已锁定；请在选中项操作中解锁后再编辑几何。
        edit.no_changes|No properties have changed.|属性没有变化。
        edit.no_grid|Choose a grid size first.|请先选择吸附间距。
        edit.deleted|The surface was removed on the server.|该表面已被服务器删除。
        shape.plane|Plane|平面
        shape.cylinder|Cylinder|圆柱弧面
        shape.sphere|Sphere|球面
        axis.north|North|北
        axis.south|South|南
        axis.west|West|西
        axis.east|East|东
        axis.up|Up|上
        axis.down|Down|下
        axis.north_tip|Set the front toward −Z|让正面朝向 −Z
        axis.south_tip|Set the front toward +Z|让正面朝向 +Z
        axis.west_tip|Set the front toward −X|让正面朝向 −X
        axis.east_tip|Set the front toward +X|让正面朝向 +X
        axis.up_tip|Set the front toward +Y|让正面朝向 +Y
        axis.down_tip|Set the front toward −Y|让正面朝向 −Y
        step.value|Step: %s|步长：%s
        step.cycle|Cycle adjustment step: 0.25, 0.5, 1, 2, 4, 8|切换步长：0.25、0.5、1、2、4、8
        step.minus|Decrease by the selected step|按当前步长减小
        step.plus|Increase by the selected step|按当前步长增大
        mesh.low|Low|低
        mesh.medium|Medium|中
        mesh.high|High|高
        mesh.segments_tip|Custom horizontal subdivisions (1–128)|自定义水平方向分段数（1–128）
        mesh.rings_tip|Custom sphere latitude subdivisions (1–64)|自定义球面纬向分段数（1–64）
        property.name|Name|名称
        property.dimension|Dimension ID|维度 ID
        property.group|Group|分组
        property.tags|Tags|标签
        property.yaw|Yaw|偏航角
        property.pitch|Pitch|俯仰角
        property.roll|Roll|滚转角
        property.width|Width|宽度
        property.height|Height|高度
        property.radius|Radius|半径
        property.arc|Arc|弧度范围
        property.latitude_min|Latitude min|最低纬度
        property.latitude_max|Latitude max|最高纬度
        property.segments|Segments|水平分段
        property.rings|Rings|纬向分段
        property.front_style|Front style ID|正面样式 ID
        property.back_style|Back style ID|背面样式 ID
        option.all|All|全部
        option.both|Both|双面
        option.front|Front|正面
        option.back|Back|背面
        option.shown|Shown|可见
        option.hidden|Hidden|隐藏
        option.locked|Locked|已锁定
        option.unlocked|Unlocked|已解锁
        list.filter_heading|Filter by name, group, tag, or dimension|按名称、分组、标签或维度筛选
        list.name_filter|Name contains|名称包含
        list.group_filter|Group contains|分组包含
        list.tag_filter|Tag contains|标签包含
        list.dimension_filter|Dimension contains|维度包含
        list.apply_filters|Apply filters|应用筛选
        list.reset|Reset|重置
        list.visibility|Visibility: %s|可见性：%s
        list.lock|Lock: %s|锁定：%s
        list.actions|Actions (%s)|操作（%s）
        list.select_matches|Select matches|选中匹配项
        list.clear_selection|Clear selection|清空选择
        list.counts|%s matching · %s selected|匹配 %s 项 · 已选 %s 项
        list.edit|Edit|编辑
        list.empty_selection|Select at least one surface first.|请至少选择一个表面。
        action.heading|Apply to %s selected surfaces|应用于已选的 %s 个表面
        action.show|Show|显示
        action.hide|Hide|隐藏
        action.lock|Lock|锁定
        action.unlock|Unlock|解锁
        action.transform|Transform|变换
        action.precise_transform|Precise transform|精确变换
        action.duplicate|Duplicate|复制
        action.array|Array|阵列
        action.array_3d|3D array|三维阵列
        action.assign_group|Assign group|设置分组
        action.clear_group|Clear group|清除分组
        action.set_tags|Set tags|设置标签
        action.select_group|Select entire group|选中整组
        action.no_group|Highlight a grouped surface in the list first.|请先在列表中高亮一个已分组的表面。
        action.save_template|Save template|保存模板
        action.delete|Delete…|删除…
        action.confirm_deletion|Confirm deletion|确认删除
        action.undo|Undo|撤销
        action.redo|Redo|重做
        action.back_to_list|Back to list|返回列表
        template.saved|Saved templates|已保存的模板
        template.card_hint|Cards reference templates in this world, not copies.|模板卡引用当前世界中的模板，不保存副本。
        template.save_selection|Save selection|保存选中项
        template.find_surfaces|Find surfaces|查找表面
        template.place|Place|放置
        template.card|Get card|领取模板卡
        template.place_title|Place template|放置模板
        template.name|Template name|模板名称
        template.current|Template: %s|模板：%s
        template.dimension|Placement dimension: %s|放置维度：%s
        template.preview|Preview: first surface only, shown in the world behind this panel.|仅预览首个表面，显示在面板后的世界中。
        template.preview_unavailable|Preview unavailable until the placement inputs are valid.|放置坐标和角度有效后才显示预览。
        template.preview_frame|First surface outline|首面轮廓
        template.override_group|Override group|指定分组
        form.offset|Offset %s|位移 %s
        form.pivot|Pivot %s|支点 %s
        form.count|Count %s|数量 %s
        form.gap|Gap %s|间隔 %s
        form.yaw|Yaw (°)|偏航角（°）
        form.pitch|Pitch (°)|俯仰角（°）
        form.roll|Roll (°)|滚转角（°）
        form.pivot_hint|Pivot is optional; supply all three coordinates or none.|支点可省略；如填写，需提供三个坐标。
        form.copy_name|Copy name (optional)|副本名称（可选）
        form.group_name|Group name|分组名称
        form.remove_count|Remove %s selected surfaces from the world?|确定从世界中移除选中的 %s 个表面吗？
        form.delete|Delete surfaces|删除表面
        form.submit|Submit|提交
        form.cancel|Cancel|取消
        form.number_error|Invalid number: %s|无效数字：%s
        form.template_required|Enter a template name.|请输入模板名称。
        form.template_missing|That template is not in the current document.|当前世界数据中没有该模板。
        form.pivot_error|Enter all three pivot coordinates, or leave all blank.|请填写三个支点坐标，或全部留空。
        form.position_error|Placement requires X, Y and Z.|放置需要 X、Y 和 Z 坐标。
        conflict.wait|Waiting for the conflict snapshot; your inputs are preserved.|正在等待冲突快照，已保留输入。
        conflict.review|Review the preserved inputs, refresh the revision, then retry.|请检查已保留的输入，刷新版本后重试。
        conflict.server|Server revision changed. Review your preserved inputs, refresh the revision, then retry.|服务器版本已变化。请检查已保留的输入，刷新版本后重试。
        conflict.refresh|Refresh revision|刷新版本
        conflict.refresh_tip|Keep these inputs and use the displayed server revision after review|保留当前输入，检查后使用显示的服务器版本
        conflict.before_retry|Refresh the revision before retrying.|请先刷新版本再重试。
        conflict.draft_refreshed|Draft refreshed. Review the preview before saving.|草稿已刷新；保存前请检查预览。
        conflict.form_refreshed|Revision refreshed. Review the form and submit again.|版本已刷新；请检查表单并重新提交。
        aim.none|No visible surface along the crosshair.|准星方向没有可见表面。
        aim.pick|Aim at a surface. Use to select; Sneak + Use to cancel.|瞄准表面后使用以选中；潜行并使用可取消。
        aim.first|Aim at the first corner. Use to capture; Sneak + Use to cancel.|瞄准第一个角，使用以取点；潜行并使用可取消。
        aim.first_captured|First corner captured. Aim at the same plane and Use again.|已选第一角。瞄准同一平面后再次使用。
        aim.second|Aim at the opposite corner on the first plane. Use to capture.|瞄准第一平面上的对角，使用以取点。
        aim.air|Aim in air. Use to capture; Sneak + Use to cancel.|瞄准空中，使用以取点；潜行并使用可取消。
        aim.point|Aim at a point. Use to capture; Sneak + Use to cancel.|瞄准目标点，使用以取点；潜行并使用可取消。
        aim.invalid|Invalid aiming ray.|瞄准射线无效。
        aim.parallel|The crosshair is parallel to the first plane.|准星射线与第一平面平行。
        aim.reach|The first plane is behind you or beyond 128 blocks.|第一平面位于身后或超出 128 格。
        aim.size|Both plane edges must span 0.0001 to 8192 blocks.|平面两条边都必须在 0.0001 至 8192 格之间。
        network.wait|Waiting for the server…|正在等待服务器…
        network.no_channel|This server has no surface editor channel.|此服务器没有表面编辑通道。
        network.wait_document|Waiting for the server surface document.|正在等待服务器的表面数据。
        network.pending|A surface request is still pending.|尚有表面请求等待处理。
        network.refreshing|Refreshing the surface document…|正在刷新表面数据…
        network.transfer_timeout|Surface transfer timed out.|表面数据传输超时。
        network.request_timeout|Request timed out; check the refreshed document before retrying.|请求超时；请检查已刷新的数据再重试。
        network.invalid_transfer|Invalid or incomplete surface transfer.|表面数据传输无效或不完整。
        ux.section.position|Position & facing|定位与朝向
        ux.section.position_tip|Set the world position and orientation|设置世界坐标与表面朝向
        ux.section.shape|Shape & size|形状与尺寸
        ux.section.shape_tip|Choose geometry, dimensions and mesh quality|选择形状、尺寸与网格精度
        ux.section.material|Materials|材质与显示
        ux.section.material_tip|Choose materials, sides and persistent visibility or lock|设置正反面材质、显示状态与锁定
        ux.section.identity|Name & group|名称与分组
        ux.section.identity_tip|Edit the name, group and tags|编辑名称、分组和标签
        ux.help.refresh|Request the authoritative world document|立即从服务器刷新表面数据
        ux.help.home|Overview and world tools|创建、管理及世界工具概览
        ux.help.list|Filter, select and edit saved surfaces|筛选、选择并编辑已保存的表面
        ux.help.templates|Saved layouts and template cards|查看布局模板和模板卡
        ux.help.close|Exit the editor and hide preview|退出编辑器并隐藏本地预览
        ux.help.discard|Return to the list without saving|放弃当前草稿并返回列表
        ux.rows|%s–%s / %s|%s–%s / %s
        ux.home.create|Create and position|创建与定位
        ux.help.new|Start a plane at the current opening anchor|以当前参考点创建平面草稿
        ux.help.pick|Aim at a surface, then Use the editor to select it|瞄准表面，再使用编辑器选中
        ux.help.corners|Pick opposite corners on the first view plane|选择同一平面上的两个对角
        ux.help.float|Aim into empty space and use the editor to capture at the chosen distance|瞄准空中，使用编辑器按设定距离取点
        ux.home.manage|Find and manage|查找与管理
        ux.help.manage|Open the management list, including hidden objects|打开管理列表，包括隐藏的表面
        ux.help.layout|Save, place or get a card for layouts|保存、放置模板或领取模板卡
        ux.home.server|History and server tools|历史与服务器工具
        ux.help.undo|Undo your latest compatible server edit|撤销最近一次与当前状态相容的编辑
        ux.help.redo|Redo your latest compatible undone edit|重做最近一次与当前状态相容的撤销
        ux.help.permission|Requires server permission level 2|需要服务器权限等级 2
        ux.help.commit|Submit using the draft's document revision|使用草稿对应的数据版本提交
        ux.help.preview|Toggle the actual local sky mesh|切换本地天空网格预览，不改变存档
        ux.hide|Hide interface|暂隐界面
        ux.help.hide|Keep this draft and preview; Escape or the editor returns here|保留草稿与预览；按 Esc 或使用编辑器返回
        ux.help.name|Unique within this world, up to 64 characters|世界内唯一的名称，最多 64 个字符
        ux.help.group|Optional group label; leave blank for no group|可选分组名称；留空表示无分组
        ux.help.tags|Comma-separated labels; up to 16|用英文逗号分隔，最多 16 个标签
        ux.surface_id|Surface ID: %s|表面 ID：%s
        ux.help.point|Capture a block hit or a point in empty space|选择方块命中位置或空中参考点
        ux.help.air|Ignore block hits and use the floating distance|忽略方块命中，按悬空距离取点
        ux.help.two|Fit a plane to two points; Sneak + Use cancels|用两点建立平面；潜行并使用可取消
        ux.help.distance|Cycle floating distance: 4, 8, 16, 32, 64, 128|切换悬空距离：4、8、16、32、64、128 格
        ux.help.grid|Cycle grid spacing off, 0.25, 0.5, 1, 2, 4, 8|切换吸附间距：关闭、0.25、0.5、1、2、4、8 格
        ux.help.snap|Round the edited coordinates to the selected grid|将当前坐标对齐到设定网格
        ux.help.center|World-space center, in blocks (decimal precision)|世界空间中心坐标，单位为方块，支持小数
        ux.help.yaw|Rotation around world Y, Minecraft yaw convention, degrees|绕世界 Y 轴旋转，使用原版偏航角约定，单位为度
        ux.help.pitch|Rotation around local X, degrees|绕局部 X 轴旋转，单位为度
        ux.help.roll|Rotation around local Z, degrees|绕局部 Z 轴旋转，单位为度
        ux.help.dimension|Namespaced dimension, e.g. minecraft:overworld|带命名空间的维度 ID，例如 minecraft:overworld
        ux.help.plane|Local XY rectangle|位于局部 XY 平面的矩形
        ux.help.cylinder|Static cylindrical arc around local Y|绕局部 Y 轴的静态圆柱弧面
        ux.help.sphere|Spherical patch or full sphere|球面片或完整球面
        ux.help.width|Plane width along local X|平面沿局部 X 轴的宽度
        ux.help.height|Plane height along local Y|平面沿局部 Y 轴的高度
        ux.help.cylinder_radius|Cylinder radius|圆柱半径
        ux.help.cylinder_height|Cylinder height along local Y|圆柱沿局部 Y 轴的高度
        ux.help.arc|Angular span up to 360 degrees|圆周角度范围，上限为 360 度
        ux.help.sphere_radius|Sphere radius|球面半径
        ux.help.longitude|Longitude span up to 360 degrees|经向角度范围，上限为 360 度
        ux.help.latitude_min|Bottom latitude from −90 to 90 degrees|最低纬度，范围为 −90 至 90 度
        ux.help.latitude_max|Top latitude from −90 to 90 degrees|最高纬度，范围为 −90 至 90 度
        ux.help.full_sphere|Set 360° longitude and both poles, with a usable grid|设置完整经纬范围，并使用适当的网格精度
        ux.help.low|8 segments / 4 rings|8 段圆周；球面使用 4 段纬向
        ux.help.medium|24 segments / 12 rings|24 段圆周；球面使用 12 段纬向
        ux.help.high|64 segments / 32 rings|64 段圆周；球面使用 32 段纬向
        ux.help.sides|Cycle both, front only, or back only|切换双面、仅正面或仅背面
        ux.help.front_style|Cycle installed sky styles|切换已安装的天空样式
        ux.help.back_style|Cycle installed sky styles; includes Same as front|切换已安装样式，也可选择跟随正面
        ux.help.style_id|A built-in or custom namespaced sky style|内置或自定义天空样式的完整 ID
        ux.help.back_id|Use same to follow the front style, or choose another style|填写 same 跟随正面，或指定其他样式
        ux.help.same|Use the same material on the reverse side|让背面使用与正面相同的材质
        ux.help.visible|Toggle persistent visibility|切换并保存表面的显示状态
        ux.help.locked|Toggle lock; a previously locked surface must be unlocked separately|切换锁定状态；已锁定的表面需先单独解锁
        ux.help.substring|Case-insensitive substring|按文本片段匹配，不区分大小写
        ux.help.apply_filter|Apply text filters to the list|将当前筛选条件应用到列表
        ux.filter.less|Fewer filters|收起筛选
        ux.filter.more|More filters|更多筛选
        ux.help.more_filter|Expand group, tag, dimension and state filters|展开分组、标签、维度和状态筛选
        ux.help.reset_filter|Clear all filters|清空全部筛选条件
        ux.help.tag_filter|Matches any one tag|匹配任意一个标签
        ux.help.dimension_filter|Match any part of the dimension ID|匹配维度 ID 的任意片段
        ux.help.visible_filter|Filter all, shown, or hidden|筛选全部、可见或隐藏的表面
        ux.help.lock_filter|Filter all, locked, or unlocked|筛选全部、已锁定或已解锁的表面
        ux.help.batch|Apply a transaction to your selection|对选中项执行一次原子操作
        ux.help.select_matches|Add every filtered match to the selection|将全部匹配项加入当前选择
        ux.help.deselect|Deselect all objects|清空当前多选集合
        ux.surface_details|Surface: %s · Dimension: %s · Group: %s · Tags: %s|表面：%s · 维度：%s · 分组：%s · 标签：%s
        ux.help.toggle_select|Toggle selection: %s|切换选择：%s
        ux.help.edit_surface|Open precise properties for %s|编辑「%s」的精确属性
        ux.actions.protection|Visibility and protection|显示与保护
        ux.help.show|Enable persistent visibility|将表面设为可见并保存
        ux.help.hide_surface|Disable persistent visibility|将表面设为隐藏并保存
        ux.help.lock|Protect objects from mutation|锁定对象，防止误改
        ux.help.unlock|Allow editing locked objects again|解锁后允许继续编辑
        ux.actions.transform|Move and duplicate|移动与复制
        ux.help.transform|Translate and rotate about a shared optional pivot|平移并绕同一可选支点旋转
        ux.help.duplicate|Copy all selected surfaces with an offset|按指定偏移复制全部选中项
        ux.help.array|Repeat in a rectangular 3D arrangement|沿三个轴按数量和间距排列副本
        ux.actions.organize|Organize selection|组织选中项
        ux.help.assign_group|Set the same group on each selected object|为全部选中项设置同一分组
        ux.help.clear_group|Remove all selected objects from their groups|移除全部选中项的分组
        ux.help.set_tags|Set a comma-separated set of tags for the selection|为选中项设置逗号分隔的标签
        ux.actions.templates|Templates and deletion|模板与删除
        ux.help.select_group|Add all objects in the highlighted object's group|将当前高亮对象的同组成员全部加入选择
        ux.help.save_template|Store a reusable layout from the selection|将选中布局保存为可复用模板
        ux.help.delete|Review and confirm permanent removal|检查后确认删除；支持操作历史撤销
        ux.help.back_list|Return to the filtered selection list|返回并保留列表筛选与选择
        ux.help.save_selection|Save the selected surfaces, relative to the first object|相对首个对象保存当前选中布局
        ux.help.find_selection|Choose which saved objects to include in a template|从列表选择要保存到模板的对象
        ux.template.count|%s (%s surfaces)|%s（%s 个表面）
        ux.help.place_template|Place a new copy of %s|放置模板「%s」的新副本
        ux.help.template_card|Give yourself a card referencing %s|领取引用「%s」的模板卡
        ux.help.offset|Translation offset in blocks|平移偏移，单位为方块
        ux.help.pivot|Shared world-space pivot coordinate in blocks|共用的世界空间支点坐标，单位为方块
        ux.help.copy_offset|Copy offset in blocks|副本相对原对象的偏移，单位为方块
        ux.help.copy_name|Optional custom name for a single copied surface|复制单个表面时可指定副本名称
        ux.help.array_count|Integer count per axis, including the original|各轴整数数量，包含原始位置
        ux.help.array_gap|Offset per copy in blocks|每个副本的间距，单位为方块
        ux.help.template_name|A name used to find the template; a matching name replaces it|模板名称；同名保存将覆盖旧模板
        ux.help.place_origin|Placement origin in world coordinates|模板放置原点的世界坐标
        ux.help.place_group|Optional placement group; blank keeps template groups|可选目标分组；留空保留模板内分组
        ux.help.blank_group|Blank clears the group|留空将清除分组
        ux.help.blank_tags|Comma-separated labels; blank clears all tags|用逗号分隔；留空清除全部标签
        ux.help.submit|Send the form to the server for validation and commit|发送到服务器校验并保存
        ux.help.cancel|Discard this form. No change is sent|放弃此表单，不向服务器提交修改
        ux.help.relative_yaw|Relative Minecraft yaw, degrees|相对偏航角，遵循原版约定，单位为度
        ux.help.relative_pitch|Relative pitch in degrees|相对俯仰角，单位为度
        ux.help.relative_roll|Relative roll in degrees|相对滚转角，单位为度
        ux.hidden_hint|Editor hidden. Press Escape, use the editor, or press its shortcut to return.|界面已暂隐；按 Esc、使用编辑器或按编辑器快捷键返回。
        ux.aim.first|Select the first corner|请选择第一个角点
        ux.aim.second|Select the opposite corner|请选择对角点
        ux.point.first|Point P1: %s|点 P1：%s
        ux.point.second|Point P2: %s|点 P2：%s
        ux.point.center|Center: %s|中心：%s
        ux.point.target|Current target: %s|当前候选点：%s
        ux.point.surface|Surface: %s|表面：%s
        ux.point.invalid|No valid target|当前没有有效候选点
        ux.point.preview|Preview only · nothing is saved|仅本地预览，尚未保存
        ux.network.sequence|Request sequence exhausted; reconnect to reset.|请求序号已用尽，请重新连接后重试。
        ux.network.failed|Operation failed: %s|操作失败：%s
        ux.network.synced|Synchronized · revision %s · %s surfaces|已同步 · 版本 %s · %s 个表面
        ux.network.refresh_failed|Refresh failed: %s|刷新失败：%s
        ux.network.completed|Completed · revision %s|操作完成 · 版本 %s
        ux.network.working|Working…|正在处理…
        ux.error.unknown|Unknown error|未知错误
        ux.error.range|Value for %s is outside the allowed range %s|%s 超出允许范围 %s
        ux.error.invalid|Invalid value for %s|%s 的值无效
        ux.error.missing_surface|Unknown surface: %s|未找到表面：%s
        ux.error.missing_template|Unknown surface template: %s|未找到模板：%s
        ux.error.no_matches|No surfaces match target: %s|没有匹配的表面：%s
        ux.error.reserved_name|Reserved surface name: %s|名称已被保留：%s
        ux.error.history_conflict|Surface history conflicts with a newer edit: %s|历史记录与较新的编辑冲突：%s
        ux.error.inventory_full|Inventory is full for %s|玩家 %s 的背包已满
        ux.error.permission|Surface editing requires permission level 2|编辑表面需要服务器权限等级 2
        ux.error.rate|Surface requests are rate limited; retry shortly|操作过于频繁，请稍后重试
        ux.error.stale_request|Surface request ID is stale or invalid|请求序号已过期或无效，请刷新后重试
        ux.error.no_changes|No surface changes|没有可保存的表面修改
        ux.error.undo|Nothing to undo|没有可撤销的操作
        ux.error.redo|Nothing to redo|没有可重做的操作
        ux.error.latitude|Invalid latitude interval|纬度范围无效
        ux.error.arc|Arc is too large for the segment count|圆周分段过少，请增加分段数或减小角度范围
        ux.error.poles|A sphere between both poles needs at least two rings|覆盖两极的球面至少需要两段纬向网格
        ux.error.tags|At most 16 tags are allowed|最多允许 16 个标签
        ux.error.comma|Tag contains a comma|单个标签中含有逗号
        ux.error.immutable|Surface id is immutable|表面 ID 为固定值
        ux.error.uuid|Invalid surface UUID|表面 UUID 无效
        ux.error.properties|Invalid surface properties|表面属性无效
        ux.error.operation|Invalid surface operation|表面操作无效
        ux.error.array_size|Array requires more than one position|阵列需包含多个位置
        ux.error.array_gap|Array axes with multiple positions require a nonzero gap|数量大于一的阵列轴需设置非零间距
        ux.error.template_conflict|Conflicting template names|模板名称发生冲突
        ux.error.template_xyz|Template placement requires x, y and z|放置模板需要完整的 X、Y、Z 坐标
        ux.error.target|Invalid surface target|表面选择目标无效
        ux.error.revision|Invalid revision|数据版本无效
        ux.error.item|Invalid surface item request|表面物品请求无效
        ux.error.json|Malformed surface JSON|表面数据格式无效
        ux.error.template_name|Invalid surface template name|模板名称无效
        ux.error.packet|Surface request exceeds its packet budget|请求数据过大，请减少本次操作数量
        ux.error.transfer|Surface transfer exceeds its UTF-8 budget or is empty|表面数据为空或超过传输上限
        ux.error.chunks|Too many surface chunks|表面数据分片数量过多
        ux.error.encoding|Unpaired UTF-16 surrogate|文本中含有无效字符
        ux.property.sides|Sides|显示面
        ux.property.visibility|Visibility|可见性
        ux.property.revision|Revision|版本
        ux.property.arc_degrees|Arc (degrees)|角度范围（°）
        edit.dirty|Unsaved|未保存
        edit.leave.title|Discard unsaved changes?|放弃未保存的修改？
        edit.leave.new|This new surface has not been created yet.|这个新表面尚未创建，放弃后将丢失草稿。
        edit.leave.existing|Your changes have not been saved to the server.|修改尚未保存到服务器，放弃后将丢失修改。
        edit.leave.continue|Continue editing|继续编辑
        edit.leave.discard|Discard changes|放弃修改
        edit.delete.title|Delete this surface?|删除此表面？
        edit.delete.description|The saved surface and its current draft will be removed.|这会删除已保存的表面，并丢弃当前草稿。
        edit.delete.hint|Delete only this saved surface after confirmation|确认后仅删除正在编辑的表面
        edit.facing|Facing: %s|朝向：%s
        edit.facing.custom|Custom direction|自定义
        edit.facing.hint|Choose a facing preset; resets roll|选择六向预设，并将滚转角归零
        edit.history.undo|Undo draft change (Ctrl+Z)|撤销草稿修改（Ctrl+Z）
        edit.history.redo|Redo draft change (Ctrl+Y)|重做草稿修改（Ctrl+Y）
        home.grid|Grid settings|辅助网格设置
        home.grid.tip|Choose when the editor shows the guide grid|选择编辑器显示辅助网格的时机
        """;
    private static final Map<String,String> KEYS=keys();

    private SurfaceText() {}
    private static Map<String,String> keys() {
        var out=new HashMap<String,String>();
        CATALOG.lines().forEach(line -> {
            String[] cells=line.split("\\|",3);
            if (out.put(cells[1],PREFIX+cells[0])!=null) throw new IllegalStateException("Duplicate surface label: "+cells[1]);
        });
        return Map.copyOf(out);
    }

    static Component component(String fallback,Object... args) {
        if(fallback==null)return Component.literal("");
        String key=KEYS.get(fallback);
        return key==null?(args.length==0?Component.literal(fallback):Component.translatableWithFallback(PREFIX+"fallback",fallback,args))
                :Component.translatableWithFallback(key,fallback,args);
    }
    static String text(String fallback,Object... args) { return component(fallback,args).getString(); }
    static String diagnostic(String message) { return diagnosticComponent(message).getString(); }
    static Component diagnosticComponent(String message) {
        if(message==null || message.isBlank())return component("Unknown error");
        if(KEYS.containsKey(message))return component(message);
        for(String prefix:new String[]{"Invalid number: ","Invalid number for ","Invalid integer for "})
            if(message.startsWith(prefix))return component("Invalid number: %s",fieldName(message.substring(prefix.length())));
        if(message.startsWith("Out of range: ")) {
            String tail=message.substring(14);int split=tail.indexOf(" [");
            if(split>0)return component("Value for %s is outside the allowed range %s",fieldName(tail.substring(0,split)),tail.substring(split+1));
        }
        String[][] families={{"Unknown surface: ","Unknown surface: %s"},{"Unknown surface template: ","Unknown surface template: %s"},
                {"No surfaces match target: ","No surfaces match target: %s"},{"Reserved surface name: ","Reserved surface name: %s"},
                {"Surface history conflicts with a newer edit: ","Surface history conflicts with a newer edit: %s"},{"Inventory is full for ","Inventory is full for %s"}};
        for(var family:families)if(message.startsWith(family[0]))return component(family[1],message.substring(family[0].length()));
        if(message.startsWith("Surface revision conflict:"))return component("Server revision changed. Review your preserved inputs, refresh the revision, then retry.");
        for(String prefix:new String[]{"Invalid value for ","Invalid boolean for ","Invalid "})if(message.startsWith(prefix)) {
            String field=message.substring(prefix.length());int colon=field.indexOf(':');
            return component("Invalid value for %s",fieldName(colon<0?field:field.substring(0,colon)));
        }
        // Keep an unknown OS/transport diagnostic intact; never translate player names or IDs.
        return Component.literal(message);
    }
    static String fieldName(String field) {
        String label=switch(field) {
            case "name" -> "Name";case "group" -> "Group";case "tags","tag" -> "Tags";case "dimension" -> "Dimension ID";
            case "width" -> "Width";case "height" -> "Height";case "radius" -> "Radius";case "arc" -> "Arc (degrees)";
            case "yaw" -> "Yaw";case "pitch" -> "Pitch";case "roll" -> "Roll";case "segments" -> "Segments";case "rings" -> "Rings";
            case "latitudeMin" -> "Latitude min";case "latitudeMax" -> "Latitude max";case "frontStyle" -> "Front style ID";case "backStyle" -> "Back style ID";
            case "shape" -> "Shape & size";case "sides" -> "Sides";case "enabled" -> "Visibility";case "locked" -> "Lock";case "revision" -> "Revision";default -> field;
        };
        if(field.length()==1 && "xyz".contains(field))return field.toUpperCase(java.util.Locale.ROOT);
        for(String prefix:new String[]{"pivot","count","gap"})if(field.length()==prefix.length()+1&&field.startsWith(prefix))
            return text(switch(prefix){case "pivot" -> "Pivot %s";case "count" -> "Count %s";default -> "Gap %s";},field.substring(prefix.length()).toUpperCase(java.util.Locale.ROOT));
        return text(label);
    }
}
