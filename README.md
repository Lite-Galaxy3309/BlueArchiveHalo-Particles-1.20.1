# BlueArchiveHalo-Particles (Paper 1.20.1)

这是 BlueArchiveHalo 的纯 Paper 粒子实现，基于以下上游项目的角色/学院概念编写：

- [AzusaKe/Halo](https://github.com/AzusaKe/Halo)
- [AzusaKe/Ba-Halo-Definition](https://github.com/AzusaKe/Ba-Halo-Definition)

纯粒子版由 Paper 发送 `REDSTONE` 粒子，无需客户端模组或资源包。它从项目已有的 JSON 和 PNG 提取有颜色的采样点，支持平面面片、组合面片及带高度的圆柱环。多层结构按父子变换组合，Mika 的立体深度来自各个烘焙面片的空间坐标。

## 安装

将 `BlueArchiveHalo-Particles-1.20.1.jar` 放入 Paper 1.20.1 的 `plugins` 目录并重启服务器。不要与资源包实体版 `BlueArchiveHalo-1.20.1.jar` 同时安装，两者都会注册 `/halo` 命令。

玩家数据保存在 `plugins/BlueArchiveHaloParticles/players.yml`。

## 指令

- `/halo list`：列出角色/学院预设
- `/halo use <id>`：装备粒子光环
- `/halo visibility public`：对附近玩家公开显示
- `/halo visibility self`：仅发送给自己
- `/halo mode particles`：纯粒子渲染（默认）
- `/halo mode combined`：并合渲染，主体画线、突出装饰用三维粒子
- 兼容旧参数：`/halo mode points` 等同 `particles`，`/halo mode lines` 等同 `combined`
- `/halo off`：关闭光环

## 并合渲染

并合模式对全部 72 个角色使用同一套扫描规则，不按角色写死：

1. 主体面片：环形面片，或尺寸接近最大面片的主体，生成轮廓线条。
2. 突出部分：主体遮罩径向带之外的部分（十字、尖角、延伸装饰），识别为装饰物，生成三维粒子点。
3. 附属面片：比主体明显更小的独立面片（星星、球体、底部配件等），整块作为装饰物用粒子呈现。

每个定义最多 96 个装饰点，剩余预算留给主体采样点；纯粒子模式仍显示完整点云。

当前扫描结果：32 个角色只有主体线条（无检测到突出物），40 个角色为线条加装饰粒子，0 个退化为纯粒子。

## 限制

每个预设异步编译并缓存，主线程只做坐标变换和粒子发送。粒子点来自 PNG 的可见像素，相邻点会合并，整体等比缩放以提高近看时的辨识度。每个光环每帧最多 224 点、220 段轮廓，每位观察者每帧最多 448 个粒子，距离越远采样越稀疏。绘制间隔为 3 tick，可见距离为 32 格。当前实现为静态近似，原作的动画、物理、自发光和 `face_camera` 朝向尚未移植。
