# HamRadio 3.2.0 传播改动、数字模式与回归

## 1\. 改动清单

* `ReceiverNoise:parts` / `RadioServer:route,link,send`：热噪声 `−174+10 log10(B)`，8 dB 噪声系数折算成独立接收机附加噪声；外部噪声为 P.372 人为中值、银河背景以及已有大气插值，功率相加。`legacyNoise=false` 保留；新配置默认 `rural`。本底不把同频第三台发射功率当作环境噪声；实际 SNR 的分母仍包括同频干扰。调谐页的“相对旧版”用同一带宽、频率、天气和信号计算，只比较噪声底对 SNR 的影响。雷暴偏置仍进大气项，空间天气附加项仍仅加在 HF。原 2700 Hz 光照基准计算为旧 −112.69、乡村 −103.06、城区 −94.63 dBm（附件估算分别 −112.69/−103.07/−94.57 dBm；本版按实际系数重算）。
* `RadioServer:environment,setNoise` / `RadioPanel:noiseLine,update`：以接收玩家为中心，在 64 格圆内每 8 格抽样一列，只访问已加载区块。有效列不足四分之一（49 列）沿用网格 32×32 兜底，不足 4 列取乡村；沿用建成比 0/20%/50% 分档及 100 tick 缓存。同一接收站的报告与路由用同一环境。`noiseInfo` 是已有状态 JSON 的新增字段，旧客户端可忽略。写回为服级设置，限管理员和单人世界主人，并保留原 JSON 的其他键。
* `RadioCatalog.Mode:voice,carrierOnly,requiredSnr`：采用 A。DSTAR/C4FM 缺少编解码，关闭语音录放及数据旁路，走原供电与链路输出载波；仅两者的门限改为 8 dB。`ChannelRules:receives` 在 SQL 0 也不允许低于调制门限的 PCM 直通，底噪由独立噪声生成器保留。APRS 保留其独立成功率/FCS，FM 不动调制定义，FT8 仍用原时隙与解码门限。
* `LinkMath:directPath`：原 HF 超视距项在 300 km 压掉了乡村的低端链路；用两端等效刀刃近似限制过度惩罚，不动任何这些模式的 `requiredSnr`。曲率隆起 `d²/(8R)−(hTx+hRx)/2`，归一化 `v=隆起×sqrt(8/(λd))`；按 ITU‑R P.526 的单刀刃 J(v) 公式组成上限 `2J(v)`，取与原天际线损耗的较小者。双刀刃是游戏简化，不是完整的 P.526 球面地球求解，并保留真实已加载地形的额外遮挡项。低矮地形、不同馈线、姿态、时刻与多跳仍可能给出不同结果。
* `RainAttenuation:specific` / `RfDetail:rainLoss`：ITU‑R P.838‑3 式 (1)–(5) 和表 1–4，用表 5 验证。`γ\\\_R=kR^α`；从 6 GHz 启用，沿用晴/雨/雷暴和最多 10 km 等效雨程近似。标准的 10 GHz、水平极化、25 mm/h 是 0.6959 dB/km，不是 0.05–0.3；不篡改系数。上版的代码实际是 `<10000 MHz` 才跳过，故 10.3681 GHz 本来并未被该条件排除。
* `DelaySpread:add, responseDb` / `ComplexMixer:add`：主径之外加两条次径，`H(f)=1+10^(−6/20)·exp(−j2πf·200µs)+10^(−12/20)·exp(−j2πf·650µs)`。用 16 kHz 的 3.2/10.4 采样处的四点 Lagrange 插值；按接收载频转复相位，LSB 镜像。仅施加至 SSB 的同一复基带；FFT 与音频一起受到影响。现有慢 QSB 是整个链路的标量功率，线性域相乘（dB 叠加），不重复给 APRS、FM、CW 应用这组延迟。
* `RadioServer:stationSite,couplingAt` / `RfDetail:yagiElevation,coupling` / `RadioSky:landing`：HF 八木馈点对邻侧地面的几何高度，按水平天线镜像的第一极大 `sin θ=λ/(4h)`，低于 0.25λ 限制为天顶。0.5λ 为 30°，1λ 为 14.48°；使用同一个球面交点公式 `LinkMath:hopDistance` 绘制单跳落区，接收路径按起降角加方向图。架高预测只替代水平放置的八木轴；显式仰角和云台目标保持原有控制。同频近邻按 `3−2d/(0.5λ)` dB；到 0.5λ 及以外为零。1–3 dB 是需求指定的近似，不是解耦矩阵。保留电线分配和注册。
* `PropagationProfile` / `Ionosphere:Field.at` / `SpaceWeather:layer`：D/E/F1/F2 剖面主要量、人为/银河背景、已有大气插值和地面电导率外置；`propagation.json` 默认值来自 3.1.0，P.372 系数照旧，不新增未经出处的物理系数。无文件／坏表回到内置默认，版本字段用于未来共用，不宣称现在已经与 Groundwave 或 VARadio 互通。
* `CwTone:sample`：保留 14 Hz 起始偏移，以 `(5/14)^(1/20)` 每采样衰减；20 个间隔后精确到 705 Hz，继续回到 700 Hz。

公式出处：[ITU‑R P.838‑3](https://www.itu.int/rec/R-REC-P.838-3-200503-I/en)、[ITU‑R P.526](https://www.itu.int/rec/R-REC-P.526/en)、[ITU‑R P.372](https://www.itu.int/rec/R-REC-P.372/en)。采样、缓存和覆盖下限是游戏性能约束，不是传播实验系数。

## 2\. 数值表

Java 25 实际计算。无雷、白天、无遮挡、无同频干扰，报告固定未返回天波的直接径预算，便于复现；100 W/5 W 指实际送入链路的功率。HF 水平偶极 3 m 高、宽边相对，每端 LMR‑240 50 m；FM 1.5 m 胶棒、无外馈线。本表使用 `route()` 共用的 `LinkMath.directPath/received`、实际噪声和接收门槛，不是调用世界实例或挑选一个有利天波路径的结果。配对地点的纬度、天线姿态、地形、带宽或频点随存档改变时不可直接套用。

|场景|乡村 SNR|郊区 SNR|城区 SNR|门限|
|-|-:|-:|-:|-:|
|14.200 USB / 100 W / 偶极 / 300 km|+11.68 dB|+7.28 dB|+3.26 dB，不可通|+4 dB|
|145.500 FM / 5 W / 胶棒 / 5 km|+59.51 dB|+56.83 dB|+53.60 dB|+8 dB|
|14.074 FT8 / 100 W / 偶极 / 300 km|+27.02 dB|+22.62 dB|+18.59 dB|−8 dB|

雨衰为水平极化、水平路径、比衰减 dB/km：

|GHz|5 mm/h|25 mm/h|50 mm/h|
|-|-:|-:|-:|
|6|0.0091|0.1179|0.3548|
|10|0.0920|0.6959|1.6632|
|24|0.7242|3.6802|7.4122|

|载波|主径↔200 μs|主径↔650 μs|次径差 450 μs|1–3 kHz 最深点，相对主径|
|-|-:|-:|-:|-:|
|14 MHz|5.000 kHz|1.538 kHz|2.222 kHz|−11.60 dB，+2367 Hz|
|145 MHz|5.000 kHz|1.538 kHz|2.222 kHz|−11.60 dB，+2367 Hz|

表中 `1/Δτ` 为各对路径的周期，不代表三径叠加的每个凹陷等距。两指定载波除以 5 kHz 均为整数，按这两个固定时延算，相位重复。145 MHz 行为比较算例；运行时只有该接收机处于 SSB 才启用两径，不给常用 145.500 FM 套用 SSB 滤波。

## 3\. 自测

JDK 25（实际 Temurin 25.0.4.1）。在源码根目录用 `sh art/check-propagation.sh`；脚本直接调用 `javac`、`java`，不需要 Gradle、依赖下载或 Minecraft。输出末行为 `CW 714.00 → 705.00 Hz; APRS/FCS and RF checks passed`，并打印前三张表的原始数值。测试包括农村/城区门槛、雨衰表 5、方向/互耦边界、扫频凹陷和两档 APRS 原报文/FCS 回环。集成回归仍挂在 `RadioSelfTest`，使用类库但不启动游戏；独立执行输出 `Ham Radio logic checks passed`。独立 Robot 36 录音识别 320×240，导入、预览、取消、PNG、导出目录重读和失败保留也通过离线探针。三组 Fabric API 分别用 `CheckFabricLinks` 核对依赖和引用符号，Core Utilities 2.0.4 与 Tech Reborn/RebornCore 6.1.1 单独核对。

## 4\. 未验证项

地图环境识别、服主按钮的实际渲染与权限操作、现场音感、雨天联机、实时帧率及大型服务器负载已实机验证。离线场景不是以 Minecraft ServerLevel 运行的完整通联。

## 5\. 兼容性

模组 ID `hamradio`、物品和方块 ID、包 ID、现有 NBT 和配置键均不变。不额外引入依赖或 Mixin。既有显式 `auto` 保留。推荐停服备份，再双端原地替换 JAR，不拆设备、不删旧配置。API 仍锁 0.161.0、0.161.1、0.161.2 的 `+26.2` 正式包，Loader 0.20.1，Minecraft 26.2，Java 25。

## 6\. 回退

停服退出客户端，备份当前版本的世界及配置。双端统一换回同一历史发行 3.1.0 或 3.0.9等版本，恢复升级前该版本的世界及配置；不要混装。同一版本内，仅回退噪声可改 `legacyNoise: true`，仅回退高度/互耦可关对应选项，重启生效。

