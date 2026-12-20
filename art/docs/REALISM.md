# 拟真度审计和复核（3.1.0）

A 为本工程，B 为附件所称的 Skyfield。两份本轮附件都是文本，没有提供 B 的源码、发布 JAR 或确切下载坐标。不能把附件列出的类名当作已经实读的证据。

## 1\. 只读审计

|层面|A 侧证据（文件:符号）|B 侧状态|风险与处理|
|-|-|-|-|
|依赖与嵌套 JAR|`fabric.mod.json:depends`，`build.gradle:include`|未验证 B 的版本、依赖或内置库|保留 A 的 3 个已核对版本与双端安装要求；没有 B 包时不增加会制造假失败的 SHA 对比。|
|按键|`HamClient.java:onInitializeClient` 默认 B/N，可重绑|`QuickPtt` 未验证|可能的同键冲突只能在玩家控制菜单手工规避；未修改 B。|
|命令与网络|`RadioServer.java:init`，`Packets.java:init` 和 `HamRadio.java:id`|命令、payload 名单未验证|A 的包 ID 与字段编码保留；只给现有状态 JSON 添加表头字段。|
|Mixin 和客户端类|`fabric.mod.json:entrypoints`（无 mixins），`HamClient.java:HamClient`|未验证|无新的注入点或跨模组类链接。|
|配置、资源与创造标签|`RadioServer.java:config`、`HamRadio.java:id/onInitialize`，`assets/hamradio`|未验证|保留现有目录、资源命名空间和创造分类。|

|能力|A 侧入口|B 侧入口|格式／边界|
|-|-|-|-|
|暴露、连接、FE|`FeBridge.java:register/DevicePort/push`、`Device.java:tick`|附件提及的 `PowerAdapterBlockEntity.externalEnergy` 未验证|A 台机、充电座为 8000 FE 缓冲；复用 Team Reborn Energy 和事务；不能用 A 的内部供电线卷直连任意方块。未猜测 B 的适配器 ID。|
|空中发射与接收|`RadioServer.java:voice/route`、`Packets.java:Voice/ChannelFrame`|附件提及的 `TransceiverBlockEntity` 未验证|A 的频率为 Hz，音频 16 kHz 单声道，每帧 320 个 8 位压扩采样；没有新桥接包或对 B 的采样率声明。|
|模式|`RadioCatalog.java:Mode`|未验证|A 保留现有模式；没有标称跨模组的 FM/NFM 或数字协议兼容。|

**同装共存**：A 无新增强依赖；与 B 的同装未验证。**电力互通**：A 继续开放标准 FE 端口，B 的实际供电方向与回流未验证。**空中互通**：没有引入 rfcore 或桥接 JAR，A/B 不直接互收。

## 2\. 变更与判据

* `Instrument.java`、`NeedleMeter.java`、`RadioPanel.java`、`RadioServer.java:meter`：按接收频率区分 −73/−93 dBm 的 S9 参考，每 S 单位 6 dB。SWR 由反射系数 `Γ` 求 `(1+|Γ|)/(1−|Γ|)`。表头切换、快起慢落及峰值标记为客户端显示，馈入 `route()` 的功率与 SWR 功率回退一致。电力扣费仍以设定功率计，不把失配变成省电技巧。回归 `RealismSelfTest`；真机界面步骤：双频电台装天线，同频让另一玩家按讲，再自己发射或天调，观察刻度切换和断电归零。
* `BasebandSpectrum.java`、`RadioAudio.java`、`HamClient.java`、`RadioPanel.java:spectrum`：从 IF 之前、含复噪声的同一组 I/Q 采样做 FFT。周期 Hann 窗相干增益 0.5，FFT 双边谱按复满幅归一化 `10 log10(4 |X|²/N²)`；RBW 约 `1.5×16000/N`（1024 点 23.44 Hz，512 点 46.88 Hz）。默认约 8.3 Hz；超出 1 ms 连续三次切 512 点，连续 60 个快帧才恢复。绑定到接收工作线程，不阻塞 Minecraft 主线程；不是 1 ms 的硬实时保证。游戏确认步骤：B 频点收到语音或 CW，看瀑布对应条纹；提高 SQL 阻断弱信号；断电清历史。`RealismSelfTest` 验证单频定位与双音、正负频率、归一化和切频清缓冲。真实客户端帧率未测。
* `RadioSky.java:hops/arc`、`SkyAbsorption.java:integrate`、`Ionosphere.java:Field.at`：60–100 km D 层沿球面射线路径做中点和，`dB≈4.614e−5 · Σ NeνΔs/((2πf)²+ν²)`。1/2/3 跳每侧每段分别用 4/3/2 个点，总计最多 32 次 D 层地理取样，同一段其他候选层复用首条射线积分，并按自身穿层距离比例换算，保留 MUF、反射、起降阻挡和路径枚举。近 MUF 转向损耗仍用独立 `9(f/MUF)^3` 近似，不把它当成已求解的磁离子偏折积分。内置参考碰撞频率 `ν=2e6 exp(−(h−75km)/9.2km)`；表内 `Ne` 为游戏剖面，可用昼夜衰减及长短波相对趋势标定，不视为观测值。
* `RfDetail.java`、`RadioServer.java:link/groundAt/radioSurface`：海水、淡水、湿土、干地、建成区区分；地面反射以复介电常数的 H/V 菲涅尔功率平均，加粗糙损耗。地波在原经验模型上加电导修正，不声称求解 Sommerfeld 积分。HF 反射路径使用天线高度镜像近似，两条强路径给出确定性 QSB，未做逐采样延迟叠加。10 GHz 以上有游戏化雨衰项，当前可用频段无此效果。已有几何、主路径显示、D/E/F1/F2 和流星通路保留。
* `ReceiverNoise.java`、`RadioServer.java:noise/environment/config`：P.372 常用人为噪声中值 `Fa=c−d log10(f/MHz)`，安静乡村 `(53.6,28.6)`、乡村 `(67.2,27.7)`、郊区 `(72.5,27.7)`、城市 `(76.8,27.7)`；银河 `52−23log10(f/MHz)`。大气背景是游戏插值，不是观测图。各项功率相加后加入接收带宽及空间天气偏置；雷暴加到大气项。转换案例：14.2 MHz、2700 Hz、昼间无雷，按 1\~250 MHz 的对数频率档插值；给定同一 −105 dBm 信号，旧模式约 +7.7 dB SNR，乡村约 -1.9 dB、城市约 -10.4 dB（四舍五入；以源码为准）。不改解调 `requiredSnr`，保留 `legacyNoise` 用于复核；`noiseEnvironment` 也可手动固定环境。自动分类仅访问已加载地形，按 32×32 区块每 100 tick 缓存。P.372 官方来源：[https://www.itu.int/rec/R-REC-P.372/en](https://www.itu.int/rec/R-REC-P.372/en)。
* `CwTone.java:sample`：键起始约 +14 Hz，随后快速回到 700 Hz；保留原直键输入、包络、监听与亚 tick 测试。没有加入真实音频协议标准的新格式或新前置。

## 3\. 未完成和回退

* **未实机**：以上游戏内步骤、Tech Reborn 与 RebornCore 或 Core Utilities 同装、实体电键、声卡。无真实 Minecraft 启动。
* **未测性能**：完整在线世界 tick 与客户端帧率；本地 FFT 的 1 ms 只是降档门限。未覆盖高玩家数压力场景。
* **未实现**：Skyfield 默认绑定、双方 JAR 比较和防回流（缺 B 实物）；rfcore、FM 桥接属新目标，不替现服加前置；真实 AM/FM 调制解调、FT8 8-FSK/LDPC、D-STAR/C4FM 真实帧、RTTY/PSK31/WSPR；磁离子 O/X、实测电离层数据、全波或真实地形绕射、飞机散射、完整功放温度和电池模型、TLE 注入和卫星转发器硬件模型。其余清单对照见下表。
* **撤回**：停服并备份后双端统一换回上一版 JAR，原注册 ID、网络包 ID、存档键保持不变。仅想恢复先前噪声，先尝试设置 `legacyNoise: true`。仅想恢复旧频谱视图，用调谐页「宽带估算」，无需回退模组。

|清单编号|结果|
|-|-|
|1.1、1.5、1.6、1.8、2.2、3.5、3.7、8.2–8.4、10.1–10.4|已有对应改动；实用物理近似，不声称替代专业物理模型。10.4 是 S/SWR 指针的峰值标记，不是新增时间平均功率采样。|
|1.2、1.7、1.10、3.3|分别为季节日照修正、电导修正、10 GHz 以上雨衰项、P.372 人为／银河噪声加游戏化大气模型；其余要求未实现。|
|2.4、2.6、6.1、6.4|保留既有 50 Ω 失配、馈线电气相位、极化向量、轨道时效和多普勒；本轮未扩展为完整新模型。|
|4.2|APRS 改为 AX.25 UI 帧及 AFSK；D-STAR、C4FM 未做对应编解码。详见 `APRS.md`。|
|4.3|加入确定性起键频飘。|
|1.3–1.4、1.9、1.11–1.12、2.1、2.3、2.5、2.7、3.1–3.2、3.4、3.6、4.1、4.4–4.5、5.1–5.3、6.2–6.3、6.5、7.1–7.6、8.1、9.1|本轮未新增这些机制，不影响原玩法。|

### 单跳吸收标定样例

均为无扰动、45°、两端同一列的 D 层分量（不含原有 12 dB 常量或近 MUF 项），不代表频率一定能返回。

|MHz|白天旧 → 新（dB）|夜间旧 → 新（dB）|
|-|-|-|
|3.5|20.46 → 21.29|0.30 → 0.68|
|7|7.49 → 5.48|0.11 → 0.17|
|14|2.74 → 1.38|0.04 → 0.04|
|21|1.52 → 0.61|0.02 → 0.02|



