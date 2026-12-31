# HamRadio — Groundwave Edition

本仓库是 HamRadio 3.4.0 的 **Groundwave 适配版**（fork 自 [BA3MCP/HamRadio](https://github.com/BA3MCP/HamRadio)）：

- 依赖独立 Fabric library mod **Groundwave**（`groundwave >= 0.3.3`）；不要把 Groundwave 嵌进 HamRadio JAR，也不要在 `mods` 中同时保留旧版嵌套副本。
- 提供 Groundwave RadioBus 跨模组 FM 桥接；与 Skyfield Radio 同场时可互通。
- 本适配版已合并上游 HamRadio v3.4.0（BA3MCP/HamRadio，`5e01afe`），并以 Groundwave 0.3.3 重新构建；Skyfield 0.4.57 的 `SkyfieldBridge`/`RadioInterop` 行格式保持兼容。
- 版本号形如 `3.4.0-groundwave.N`，详情见 [Release](https://github.com/Ethernos-Studio/HamRadio/releases)。
- 上游功能、安装说明和游戏内玩法手册保留在下方。

---

# HamRadio 3.4.0

Minecraft 内的多人业余无线电模拟。

* Minecraft Java Edition：**26.2**
* Fabric Loader：**0.20.1 或更高**
* Java：**25**（源码构建 JDK 25）
* Fabric API：**0.161.0+26.2 或更高**
* Team Reborn Energy 5.0.0 已内置于主 JAR，无需另装
* 协议：Apache-2.0
* 仓库：[https://github.com/BA3MCP/HamRadio](https://github.com/BA3MCP/HamRadio)

模组只发送游戏数据，不接入现实射频、JTDX 或 WSJT-X，也不采集你的现实地理位置。

Minecraft Java Edition：26.2
加载器：Fabric 0.20.1
游戏运行 Java：25；源码构建 JDK：25。

## 本版本更新

### 3.4.0

* **电台面板频谱三项改进（记忆、发射不消失、不卡）**：
  * **记忆上次打开的频谱页与显示方式**：电台「调谐」页的「基带 FFT / 宽带估算」与「峰值 / 平均」选择持久化保存到客户端 `config/hamradio/client-ui.properties`（关闭重开面板、换存档、重启游戏都记得；首次默认仍为宽带估算 + 平均）。切换按钮只改自身文字并清一次瀑布缓存，不再调用 `rebuild()` 销毁输入框焦点。
  * **发射时与静噪时频谱不再退回假估算**：新建独立于声卡回放线程的实时抽头 `SpectrumTap`（8192 样本环形缓冲 + 复混频，每个源独立频偏，含底噪合成）。以前发射时 `audioState` 关闭回放通道，频谱帧清空、回放线程在静噪约 0.45 s 后退出，基带 FFT 退回假估算瀑布；现在发射 CW / 语音可看到自己已发信号的实时基带频谱，FT8 / APRS 发射时按真实副载波间隔（FT8 约 6.25 Hz 间隔）合成可辨识的发射频谱包络，服务端宽带估算峰值列表也补上自身载波。
  * **瀑布绘制去卡顿**：原来瀑布每帧画 `100×21 ≈ 2100` 个 `fill` 矩形（连同曲线约两千多次 draw call）。现改为常驻 `DynamicTexture`（`100×21`，有新 FFT 帧或墙钟行推进时才写像素并 `upload()`），每帧只用一次 `blit` 贴出，关闭界面时释放纹理。
* **6 款长梁与阵列八木（新增物品，不含功放、不支持 HF 与 23 cm）**：
  * 物品与中文名（均有固定与两轴云台两个底子，**不使用天线塔方案**）：
    * `yagi_long` 长梁固定八木（20 单元）／`rotator_long` 长梁云台八木（20 单元）：单根超长横杆 20 单元（反射器 1 + 有源 1 + 引向器 18），正交双层交叉振子、斜撑、功分密封盒与四根细拉绳；2 m 梁长约 `4.27λ`（约 `8.8 m`）。
    * `yagi_array_2x2` ／ `rotator_array_2x2` 2×2 固定／云台八木阵列：4 架子八木 2 列 × 2 排排布（每架子八木 16 单元：14 引向器，主馈电振子交叉），阵列间距 `1.15λ`，带横杆框架、外框立柱、中脊、斜撑、中央功分盒与各馈点细馈线。
    * `yagi_array_2x4` ／ `rotator_array_2x4` 2×4 固定／云台八木阵列：8 架子八木 4 列 × 2 排排布（每架 16 单元），同一套功分与横杆框架，口径更大、波束更窄。
  * **振子尺寸严格按物理波长计算，1 格 = 1 m（绝不取整成手拍方块数）**：以 `λ = c / f` 计算（`c = 299792458 m/s`）：反射器长 `0.502λ` 位于有源后方 `+0.20λ`，有源振子长 `0.475λ`（速度因子 0.95）位于 `0`，第 `k` 根引向器（`k = 1..N`）长 `(0.445 − 0.045·k/N)·λ`、间距从 `0.21λ` 渐变到 `0.24λ`（首引向器位于 `−0.10λ`），整组以振子跨度中心居中。旧八木为共用 UV 外观把 70 cm 也画成 145.5 MHz 波长；新款改用 `RadioCatalog.geometryHz`，2 m、70 cm、1.25 m 各自按本波段真实波长生成振子尺寸（70 cm 振子约为 2 m 的 `1/3`，不再画成 2 米长杆），因此**切 2 m / 70 cm 波段会按各自真实波长重建几何并要求精确波段谐振**（`antennaTuned` 按波段名精确匹配；普通 `yagi` 原有 UV 同组规则完全不变）。固定款由 `FixedAiming` 驱动、云台款由 `RotatorControl` 驱动（复用原桅杆／云台头模型，净空自动抬升桅杆保证偏转不扫到地面）。
  * **极化四档切换**：6 款新八木全部支持 `V 垂直 / H 水平 / RHCP / LHCP`（新物品默认 `RHCP`）。直接右键天线块界面右上角「极化：…」循环切换；云台款也可在电台「云台操控 → 月球跟踪」页点「极化」或发 `rot_polar` 切换。极化写入设备 NBT（`polar_mode`），倍化损耗按同向圆极化约 `0.35 dB`、反向圆极化约 `21 dB`、圆/线混合 `3.01 dB`、线极化投影夹角计算。
  * **增益、波束与馈电**：单八木峰值增益按真实梁长电尺寸 `12.8 + 9.6·log10(L_boom/λ)` dBi（2 m 梁下 `yagi_long` 约 `18.9 dBi` 线极化 / `18.5 dBi` RHCP），2×2 合成约 `23.3 dBi`（扣 0.55 dB 合成损耗），2×4 约 `26.1 dBi`（扣 0.75 dB），圆极化再扣 0.35 dB 馈电损耗；半功率波束宽度随口径收缩（2 m 下 `yagi_long` 约 23°、2×2 约 14°×23°、2×4 约 9°×16°，椭圆方向图在纯方位/纯俯仰半功率点精确下降 3.01 dB）。内置 50 Ω 匹配功分网络谐振输入阻抗约 50 Ω；离线扫频天线分析仪对新款显示真实波段谐振频率与中文名称。材质与色板 **100% 复用原 `yagi.png`** 与现有零件（0 张新贴图），仅物品栏小图标模型按同一杆件几何生成简化 cuboid。
  * **波段与合成**：支持 UV（2 m / 70 cm）与 1.25 m 架设组，放置预览可潜行右键切架设组；明确拒绝 HF、6 m、160 m、23 cm 与微波段（避免 10 W 打不通或短波拉出百米巨梁，也按拍板**不加入功放**）。配方用纯原版铁/铜/红石材料（长梁固定为铜铁与铁栏杆，阵列使用铜块功分框，云台款另含红石电机元件），放入原版创造物品栏同一分组，掉落与烧毁维修（潜行持铁锭）沿用母模组规则。
* **基于游戏天球月亮的月面反射（EME）玩法（主世界专属）**：
  * **用的是你在屏幕里看到的那颗月亮**：直接读取环境属性 `MOON_ANGLE`（角度制）与 `MOON_PHASE`，按 MC 26.2 `SkyRenderer` 的精确旋转 `Ry(−90°)·Rx(θ)` 得到世界方向单位向量 `(−sinθ, cosθ, 0)`（`θ=−90°` 在 `+x` 正东月出、`0` 在头顶中天、`+90°` 在 `−x` 正西月落），与原版天球旋转完全一致，绝大多数保持原版月亮角度的光影包也兼容。方位 `az = atan2(x, −z)`、仰角 `el = asin(y)` 与 `FixedAiming`／云台 `Aim` 约定一一对应：**把天线指向天上看到的月亮（或金色「月面 EME」框）就是满方向增益**。仅在主世界（`OVERWORLD` 且有天空光照）生效，月亮仰角低于阈值（`emeMinMoonEl`，默认 `2°`）时链路关闭。
  * **双程光速延迟与真实自听回波**：月球平均距离 384,400 km，双程约 `2.564 s`（约 51 tick，随月相有轻微距离调制）。自己发出的 CW / SSB / FM 话音 2.56 秒后会从月面弹回来（自听回波即使在长键或连续讲话尚未松键时也能听到；FT8 自回声会作为月面反射解出条目显示在解码列表并写明月面反射 SNR，不触发对自身的自动应答死循环）。附近收不到你直达波、但天线也对准月亮的远方玩家同样能通过月面反射收到你延迟 2.56 秒的信号（仅当月球路径 SNR 优于直达/天波路径时走月面延迟投递，避免本地强信号莫名多出重影回声）。延迟队列到期在**到达时刻**按当时双方天线姿态、月亮位置与遮挡重算预算；投递的 `ChannelFrame` 音频序号按到达时墙钟时隙分配，不会被客户端回放游标当作过期帧丢弃。3K 眼镜可看到青色「月面反射」路径线。
  * **EME 物理链路**：标准双程月球路径损耗（2 m 约 `251 dB`，随 `20·log10(f/144 MHz)` 缩放并含月相距离调制与月面天平动微小项）+ 低仰角大气损耗 + 天线到月球的视线建筑/地形遮挡损耗（每格软衰减，室内或山后打不通）+ 月面散斑闪烁（数 Hz 慢衰落纹理）+ 馈线损耗 + 极化/法拉第损耗。接收机底噪改用**冷天噪温模型**（CMB 2.7 K + 大气 + 银河背景 `∝ f^−2.3` + 地面旁瓣填充 + 月面填充热噪）加馈线等效噪声与顶置低噪放（0.4 dB NF），因此弱信号 EME 对静噪的要求是 **SQL 调到 0**（窄带高信噪比弱信号不再被按地面 −124 dBm 固定门限的静噪误杀）。
  * **法拉第旋转与月面极化效应**：线极化（V/H）往返穿过电离层会产生法拉第旋转，角度随 `1/f²` 变化（2 m 最强可达数十至上百度的慢变旋转、1.25 m 中等、70 cm 较弱），因此 2 m 线极化 EME 会出现周期性深衰落；RHCP/LHCP 不受法拉第影响，仅保持固定 0.35 dB 圆极化损耗，所以默认给 RHCP（双方都用 RHCP 通联；一方 RHCP 一方 LHCP 差约 21 dB）。
  * **多普勒与默认自动补偿（默认开启）**：按观测者随天球周日视运动的速度投影计算双程多普勒（月出接近为正频移、月落退行为负频移；默认等效自转半径 `emeDopplerRadiusKm = 20 km` 使 2 m 频移幅度落在约 ±100 Hz 量级，70 cm 不超出复混频器 ±1050 Hz 上限）。**自动补偿默认开启**：开启后残余频移约为原始值的 2%，几乎不影响 CW 音调与 FT8 解码；关闭后保留全部原始频移并叠加未补偿频谱展宽惩罚，FT8 超出约 ±90 Hz 窗口将无法解出（鼓励手动调频或开自动补偿）。每台电台独立记忆该开关（NBT `emeDopplerAuto`），可在「云台操控 → 月球跟踪」页按钮或命令 `eme_doppler` 切换。`config/hamradio.json` 可用 `emeDopplerAuto` 指定新电台默认初值。
  * **自动对月跟踪与操作入口**：
    * 固定新款：右键天线块 →「对月指向」一次对准当前月亮方位仰角（自动做净空/遮挡检查，低于地平线时提示等月升）；因固定天线无动力持续跟星，月亮移动后可再点一次。
    * 云台八木与新款云台阵列：`RotatorControl` 新增 `MOON` 模式（电台「云台操控 → 月球跟踪」页「对月自动跟踪」，或直接右键云台天线块「对月跟踪」）：每 5 tick 跟随游戏月亮，仰角过高防方位翻转；**月亮落到地平线下时保持模式原地待机（状态提示「月亮在地平线下，待月升自动跟踪」），月升后自动恢复跟踪**；断电或关闭电源时停止并退出跟踪。无连接电台时只要天线启用未烧毁也可驱动对月跟踪。
    * 个人面板新增第 5 页「月球 EME」：实时显示本地月相、月亮方位仰角、单位向量、双程延迟与当前多普勒估算、常用 EME 频率参考与操作清单，并可开关屏幕上的金色「月面 EME」HUD 框（客户端偏好默认开启；主世界月亮在地平线上且无遮挡时显示在天空月亮位置，与原有追星绿框互不干扰）。
  * **能力梯度（主世界、仰角约 45°、15 m LMR-240 馈线、双方 RHCP、100 W 或 70 cm IC-9700 75 W、无遮挡实测预算）**：
    * 普通固定八木（10 dBi）+ 100 W：SNR 远低于门限，打不通 EME。
    * 2 m `yagi_long` 单长梁 + 100 W：FT8 接收 SNR 约 `−9.4 dB`（80 Hz 带宽内），落在软解码概率曲线约四成概率的边缘区，**偶尔能解出**；不能 CW。
    * 2 m 2×2 阵列 + 100 W：FT8 SNR 约 `−0.4 dB`，**稳通 FT8**；窄带 250 Hz CW 尚差数 dB。
    * 2 m 2×4 阵列 + 100 W：FT8 富余很大，窄带 250 Hz CW SNR 约 `+0.3 dB`（结合散斑衰落为**可摸窄带 CW** 的边缘水平）。
    * 70 cm 需要更高增益阵列与 IC-9700：2×2 + 75 W 仅约 3% 概率偶发 FT8；**2×4 + IC-9700 75 W** FT8 SNR 约 `−7.7 dB`（单时隙约七成半概率，连续时隙可稳通），CW 打不通。
  * **解锁 V/UHF FT8**：取消 `Model.allowed` 里 `hz < 144 MHz` 的 FT8 硬限制（仍禁游戏自定义微波段的 FT8 与 APRS 规则）；`IC-9700` 模式集加入 `FT8`（V/U/23 cm 均可用，23 cm 普通八木链路预算不足以 EME）。`FT-991A`、`IC-705`、`IC-7100`、`IC-905` 等本带 FT8 模式的机型现可在 2 m / 70 cm 等非微波段选到 FT8（UV-5R 等纯 FM 手台不会获得 FT8）。频率提示（仅参考不锁频，请遵守本地波段规划）：2 m `144.360 MHz`、70 cm `432.174 MHz`。
* **强接收信号过载与 ATT 衰减（含 5 W 手台豁免）**：
  * **问题背景**：原 `RfFrontEnd` 只算了**带外**强信号阻塞减敏，正在接收的这个信号本身再强也不会过载，衰减按钮形同摆设。现新增同频接收信号过载 `RfFrontEnd.inChannel`：按天线端口（无源 ATT 之前）信号功率与接收机档位门限比较——廉价手台 `−22 dBm`、普通手台 `−20 dBm`、基地台 `−16 dBm`、高端基地台 `−10 dBm`（Preamp 开时门限再降 `10 dB`，更容易过载）。
  * **过载表现**：一旦过载（软拐点提前 1 dB 起），除 SNR 按严重度最多恶化约 28 dB（FT8 解码率同步下降）外，接收端音频还会加上非线性 `tanh` 削波压缩与爆裂噪声，听起来明显失真嘶哑；电台「调谐」页与「信道」页显示红色「前端过载」警告，「信道」页射频按钮文字变成「过载!点此衰减」。
  * **必须衰减才消得掉**：RF 前端档位从 3 档扩为 4 档循环：**直通 → 前置放大（Preamp） → ATT −12 dB → ATT −20 dB**（`rfGain` 0–3，写入 NBT 持久化）。例如基地台在端口 −8 dBm 的强信号直通会过载，切到 ATT −12 dB 即恢复干净；若近处高增益天线直射使端口高达 +1 dBm，单级 ATT −12 dB 仍不够，需要再切到 ATT −20 dB（或远离强波束/转开天线方向）。带外阻塞模型 `RfFrontEnd.blocking` 同步支持 `-20 dB` 档的截断余量与三阶截点抬升。
  * **5 W 手台近距离豁免**：按拍板，**≤8 W 的手持台发射源（涵盖全部常见 5 W 手台）无论贴多近都不会触发同频过载**，手台之间近距离通联照常不用衰减。
  * **无源 ATT 的真实噪声物理（配套修正）**：无源衰减器装在低噪放之前时，天线侧热噪声与外部大气/人为噪声同样被衰减 12/20 dB，只有衰减器之后产生的接收机内部噪声不被衰减。`ReceiverNoise.Parts.totalAtMixer(attDb)` 现在按此级联关系计算（不再让 ATT 把期望信号砍 12 dB 而外部底噪一点不降的失真效果）：在外部噪声主导的 HF 波段，即使开 20 dB ATT 对天线端口 SNR 的损失也不到 1 dB；VHF 城市外部噪声主导时 SNR 代价也很小（冷天弱信号下才明显牺牲灵敏度）。同时进入 `link()` 的邻频/同频干扰电平也同步计入衰减量，保证 FM 捕获比与信噪比计算自洽。
* **电台参数现实复核（本轮逐项对照真实无线电规格）**：
  * **模式带宽**：保留并核实了真实中频带宽——FM 16 kHz、NFM 10 kHz、AM 6 kHz、SSB 2.7 kHz（窄带 1.8 kHz）、CW 500 Hz（窄带 250 Hz）、APRS 接收滤波 3 kHz、FT8 80 Hz 等效噪声带宽（报告换算到 WSJT-X 标准 2500 Hz 参考带宽）。
  * **SNR 门限校准**：SSB 人耳可懂门限由 `4 dB` 调到 `1 dB`（原门限偏高导致很多现实中 SSB 可抄收的边缘信号被直接判为收不到；AM 保持 4 dB）；FM/NFM（及数字语音载波档）由 `8 dB` 调到 `10 dB`，更贴近 12 dB SINAD 对应的中频载噪比；CW 保持 0 dB、FT8 保持 −8 dB（≈ 2.5 kHz 内 −23 dB，软解码曲线不变）。普通 `yagi` 10 dBi 峰值、机型目录 42 款等既有锁定指标均未改动。
  * **分机型噪声系数（NF）**：原先所有电台统一写死 0.8 dB NF（导致 UV-5R 与 IC-9700 一样灵敏，不真实）。现按机型分级：廉价手台 VHF/UHF `4.5 dB`、较好手台 `2.6 dB`；VHF 基地台 IC-9700／FT-991A／IC-905／IC-7100 `1.3 dB`、其他基地台 `1.8 dB`（HF 统一 `6.5 dB`——HF 外噪远高于机内噪声，NF 对实际灵敏度影响很小）；`RF_PREAMP` 仍通过原噪声增量机制提供约 2 dB 噪声改善。复核后 VHF/UHF 12 dB SINAD 灵敏度落在 UV-5R 约 0.3 µV、IC-9700 约 0.25 µV 量级，贴近真机手册的 0.25 µV / 0.18–0.25 µV。
  * **发射功率与馈线**：核对 IC-9700（2 m 100 W / 70 cm 75 W / 23 cm 10 W）、FT-991A（VHF/UHF 50 W）、IC-7100（2 m 50 W / 70 cm 35 W）均与官方规格一致；S9 参考电平保持 HF −73 dBm、VHF/UHF −93 dBm；馈线保持 LMR-240 出版规格表（30 m 在 145.5 MHz 约 2.53 dB、433.5 MHz 约 4.36 dB——这也是 70 cm EME 要把馈线缩短、按距离算账的真实原因）。
  * **环境噪底**：保留 ITU-R P.372-14 Table 1 人为噪声中值系数与银河噪声公式，以及 `noiseEnvironment`（`quiet/rural/suburban/urban/auto`）和 `legacyNoise` 兼容开关。
* **配置与版本**：`config/hamradio.json` 新增可选键 `emeEnabled`（默认 `true`）、`emeDopplerAuto`（新电台默认自动补偿，默认 `true`）、`emeMinMoonEl`（最低月面仰角，默认 `2.0` 度）、`emeDopplerRadiusKm`（多普勒等效半径，默认 `20.0` km）。版本升至 `3.4.0`，`LiveSpaceWeather` User-Agent 同步为 `HamRadio/3.4.0`。新增 `EmeAntennaSelfTest` 离线断言（振子 λ 精确长度与间距、1 格=1 m 缩放、70 cm 波长不折叠、精确波段调谐、四档增益梯度与 −3 dB 半功率点、原版四元数月亮向量一致、月出/月落多普勒符号、极化/法拉第损耗、EME 各档链路预算梯度与延迟秒数、5 W 手台豁免与 ATT −12/−20 消除过载、无源 ATT 噪声缩放与分机型 NF/功率/带宽），连同原有 `RadioSelfTest`、`test` 与 `verifyReleaseContents` 全部离线通过；新增实物模型预览图见发布附件 `antenna-3.4.0-preview.png`。

### 3.3.6

* **CW 灵敏度与手感修复（重点）**：之前按键松开约 0.34 秒后客户端就不再产生 CW 音频帧，服务端随即判定发射结束并清空接收端音频、重开播放线程与 SourceDataLine，导致接收方每次字间停顿都要重新冷启动 AGC/滤波器并重新对齐帧序号，听起来断字、迟钝、掉包。现在客户端在停顿后保留 650 ms 帧生成挂起（按键队列上限 8 帧，CW 帧电平 0.32），服务端收到 CW 流帧即刷新发射保持窗口；CW 接收 AGC 改为慢释放（attack 24 ms / decay 1300 ms），滤波器通带以电台设置的音调频率为中心而不是固定以零频为中心。
* **CW 通带与窄滤波**：中频滤波器在带宽 `<800 Hz` 时升级为级联双二阶（4 阶）响应，语音/SSTV 等宽通带仍保持原 2 阶以免改变群延迟手感；CW 默认带宽收窄（信道页「带宽」可切 250/500 Hz，其他语音模式 1.8/2.7 kHz），相邻信道串入检查按「实际音频音调 = 700 Hz + 频差」是否落在以 `cwPitch` 为中心的通带内判定。
* **射频前端阻塞与互调（`RfFrontEnd`）**：按机型分四档过载门限（廉价手台 −34 dBm、普通手台 −26 dBm、基地台 −20 dBm、高端基地台 −12 dBm，UV-5R/UV-K5/UV-K6 等属廉价档，IC-7610/IC-7760/TS-890S/TS-990S/FTDX101D 等属高端档）。带外强信号会造成底噪抬升（减敏）与三阶互调假信号（IM3）；「信道」页新增 **RF 增益/ATT 循环**（0 dB 直通 / Preamp 前放改善噪声系数但更易过载 / ATT −12 dB 衰减保护前端）。
* **FM 捕获效应**：FM 接收按最强同邻频干扰与期望信号的载干比计算捕获抑制，强信号压制弱同频信号；音频状态中的噪底改为按真实接收带宽计算。
* **发射链路现实化（`TxQuality`）**：
  * 话放驱动增益分档（低 / 中 / 高，约 −5 / 0 / +5.5 dB），过高驱动产生 ALC 过载并扩展邻道边带（SSB splatter 随超出信道半带宽的距离按滚降衰减，状态里可见 `alc` 过载量）。
  * 功放热惯性：发射按额定功率发热、空闲散热（便携与基地热容不同），结温过高进入热保护降额并在状态栏提示「保护降额」，温度恢复后自动复原。
  * 驻波保护前已按反射功率限制实际辐射，现天调插损、线圈效率与热降额统一乘进真实辐射功率 `watts()`。
* **地网下垂角、馈线反射与天线损耗**：GP／UV 地网天线可在天线界面（或命令 `gp_droop`）调地网下垂角（15°/22.5°/30°/37.5°/45°），改变输入阻抗虚部与调谐难度；HF 与 VHF（≤500 MHz）天线塔离地高度参与地面镜像反射系数计算（VHF 反射系数随仰角与高度变化，HF 保持原平衡）；天调不匹配时增加 ATU 插入损耗（`tunerLossDb`），中继台站址高度接入地形高度图。
* **短天线辐射效率惩罚（默认关闭）**：`config/hamradio.json` 新增 `"shortAntennaLoss": false`（例如短便携 HF 鞭天线靠加感线圈谐振时线圈热损耗很大），需要硬核平衡时改为 `true` 开启；另新增 `"totSeconds": 180` 全局默认 TOT 秒数（30–1800 秒可调）。
* **发射超时保护（TOT）**：电台可开启 `tot` 开关（信道页按钮），连续发射超过设定时间自动断发；中继台同样受 TOT 约束并在超时后冷却 60 秒再开放上行。
* **静噪基准改进**：`ChannelRules` 支持以当前噪声底为基准的静噪门限（静噪开度越高门限相对噪底抬升越多），兼容旧版固定 dBm 表；中继转发与双 VFO 行为保持兼容。
* **FT8 体验贴近实战**：信噪比报告按 2500 Hz 标准参考带宽换算（80 Hz 内 −8 dB ≈ 2.5 kHz 内 −23 dB），解码概率改为围绕门限的软 Logistic 曲线（按发送者与 15 秒时隙哈希确定性判定，同一时隙内各接收机结论一致）；发送 FT8 时若对方频率不在当前守频 ±50 Hz 内，自动 QSY 所选 VFO 到目标音频频率以便自动应答 QSO。
* **SSTV 五项体验升级**：
  * **关闭手台界面继续发送**：发射 SSTV 时关掉面板/手台界面会自动转为后台保持发射（`sstv_hold` 会话保活），直到发完或回到界面点「停止发射」（同时发送 `release`）才停。
  * **自动识别模式（含中途入台）**：解码器无需 VIS 头也能工作——利用已写入历史的 1200 Hz 行同步脉冲宽度与周期（间隔一致性与 `linePeriodMs` 2.5% 容差匹配）自动锁定 Martin 等模式；从半张图开始进入接收也能锁定并解出后半部分。开关收听改为记住用户选择（`SstvClient.rxWanted`），重开面板不会被重置。
  * **实时解码逐行成形**：每解出若干行就回调生成部分图像快照并刷新面板预览（状态显示实时进度百分比），不需要等整幅发完；同步丢失/中断时若已解出行数，保留已解部分并提示「已保留部分图像」。部分图像也可直接点保存。
  * **系统文件选择按钮**：SSTV 页新增「选择图片…」，在后台线程通过 Swing `JFileChooser`（图片过滤器）打开系统文件对话框选图，不卡客户端 tick；保留原「导入路径」按钮。
  * **拖拽导入**：直接把 `.png/.jpg/.jpeg/.bmp/.gif` 图片文件拖进电台窗口即可导入（GLFW DropCallback 实现，非图片或拖给其他界面时链式转交原回调）；SSTV 界面按钮重新排布避免重叠。
* 版本号升至 `3.3.6`；离线自检扩充至前端阻塞/FM 捕获/CW 通带与静噪/ALC 与邻道溅射/热保护/FT8 报告与概率/SSTV 部分图像回调与中途自动识别锁定等断言，全部通过。

### 3.3.5

* **空间天气定时刷新修好**：`live-weather.properties` 的 `intervalSeconds` 原来读进来后没有真正控制拉取间隔（线程按固定短周期反复请求），且填非数字或 `<=0` 会导致 NumberFormatException／线程异常。现在按配置间隔节流（最小 60 秒，默认 3600 秒），非法值回退默认；启动时若本地缓存仍在有效期内，先按缓存时间起算，不立刻重复请求；取数成功写入缓存改为先写 `.tmp` 再原子替换，避免半文件损坏。NOAA 拉取失败或时钟回拨（`now < fetchedAt - 300`）时缓存不被误判为「长期新鲜」。User-Agent 更新为 `HamRadio/3.3.5`。
* **WebBridge 不再卡服务端 tick**：
  * 玩家／设备快照改在主线程只做轻量取值（不可变 record），Gson 序列化与 HTTP 请求放到后台线程池执行，避免每 0.2 秒在主线程拼大 JSON。
  * 线程池拆成两路：状态推送／监听拉取固定 2 线程，音频上传固定 4 线程，音频端点阻塞不再拖死状态同步。
  * 修掉音频丢帧：旧代码在检查该设备是否正在上传**之前**就 `reset()` 清空缓冲区，上一帧还没传完时新攒的音频会被直接丢掉。现在先占位再取缓冲；单设备缓冲上限 64 KiB，网页端失联或端点黑洞时不无限吃内存；玩家监听集合返回不可变副本。
* **`web.properties` 开箱与鉴权**：首次启动若 `config/hamradio/web.properties`（及旧名 `expham-web-bridge.properties`）都不存在，自动生成带默认值的配置文件（原子写入）。新增可选 `token` 项：配置后推送、拉取、音频上传请求都会带 `X-HamRadio-Token` 请求头，配合 EXPHAMserver 1.2.1+ 的 `push_token` 使用；`endpoint` 末尾多写的 `/`（根路径除外）会自动去掉。
* **自检与仓库整理**：离线自检新增 2 条断言（`intervalSeconds` 容错、`live()` 拒绝时钟回拨后的伪造新鲜时间）。删除误提交的旧版快照 `src/main/resources.zip`（v3.2.1 残留，约 4.6 MB，已加入 `.gitignore`），修正 README 行内代码里大量多余反斜杠，新增 GitHub Actions 构建与自检工作流。
* **兼容性说明**：`fabric.mod.json` 中 Minecraft 版本约束保持 `~26.2`（即 26.2 系列），未在未经实测的更高版本上放宽声明。

### 3.3.4

* **现实空间天气接入**：服务端启动时取 NOAA SWPC 的 `wwv.txt` 公报，解析太阳通量、A 指数与行星 K 指数（支持小数），连接与请求超时各 4 秒，取数失败只记录状态、不阻塞 tick；成功写入 `config/hamradio/space-weather.json`，重启先用缓存、6 小时内不重复拉取；`config/hamradio/live-weather.properties` 的 `enabled`、`url`、`intervalSeconds` 可改，取不到就整套回退离线模型。
* **指数压进已有传播**：F2 层临界频率乘 `sqrt(SFI/150)`（限幅 0.62–1.55），D 层吸收乘 `1 + max(0, Kp−3)×0.14`，天波 MUF 上限由 36 提到 40 MHz。太阳活动低时 20 m 以上更难通，地磁暴时低频先垮。
* **HF 预测**：新增 `radio.propagation.HfForecast`，按 3000 km 控制点算 MUF 与 LUF，给出 foF2、吸收，以及 16 个波段的状态（稳定／可用／边缘／关闭／吸收过高，6 m 以上标视距或偶发 E）和相对 MUF 的余量；个人面板新增第四页「HF 预测」，走同一套 `sat_*` 心跳，10 秒刷新。
* **八木方向图改为真实阵因子**：便携 3 元 `±0.19λ`、固定 5 元 `−0.20…0.60λ`，端射相位 `2πd(cosθ−1)`，再乘半波单元在 boom 平面的方向图；峰值归一化后正前方仍是 10 dBi（便携 6 dBi），链路预算不变。实测前后比固定约 23.5 dB、便携约 15.2 dB，偏轴 37° 掉约 3.2 dB。
* **天线分析仪**：新物品，`铜锭 玻璃 铜锭／玻璃 红石 玻璃／铁锭 石英 铁锭` 合成；右键已装天线的设备，或另一只手拿手台右键空气，以天线几何频率为中心 ±10% 扫 81 点，用串联谐振 RLC 等效算驻波（`x = Q(f/f0 − f0/f)`），显示谐振点、最小驻波、2:1 带宽、Q 与八木前后比并画曲线；Q 按天线类型给，胶棒 2.5、偶极 10、八木 12、抛物面 30。
* 自检新增 12 条：固定八木正前方仍 10.000 dBi、前后比、偏轴衰减、谐振点驻波为 1、偏 3% 后超过 2、扫频 81 点并找到谐振、MUF／LUF 物理区间、波段表覆盖全部波段、NOAA 公报解析、不可解析文本被拒。

### 历史更新

### 3.3.3

**特别鸣谢：BI4AYW**

* **并入天线塔子系统**：把 3.2.0 天线塔分支的 29 个主源集类与 5 个客户端类（塔体、塔顶旋转器、只读卫星跟踪、`radio.TowerB2Bridge`）合并进主线，按 split 源集补 `fabric.mod.json` 的两个客户端入口；同步并入 128 个资源（7 个塔／旋转器方块模型与方块状态、19 个物品模型、6 种八木天线、36 张贴图、9 张配方、6 张掉落表、`climbable` 与 `mineable/pickaxe` 两个标签）。
* **三种塔型**：SMALL 4 节无斜撑、MEDIUM 8 节 2 道斜撑、LARGE 12 节 4 道斜撑；基座下须实心地面，钢梯长度等于节数 +3 且朝塔外，顶上方必须是平台、平台上方不得再有塔件；旋转器只往下找 16 格，结构每 20 tick 复查，不合格立即停下并报 `NO_PLATFORM`／`NO_TOWER` 等错误码。
* **六种塔顶八木**：20／15／10 m 需 MEDIUM 以上，20／15／10 m 三波段需 LARGE，2 m 与 70 cm 任意塔型，塔顶渲染缩放 1.45–2.00；手持天线右键安装，空手潜行右键卸下。
* **旋转器**：转向 2°/tick（40°/s），运行时 2 FE/tick 并按线长计损耗；同轴只保留一条，供电线最多 8 条；界面 9 个操作（±5°、回北、停、目标角、卸天线、公开／私有、卫星、关闭），另给 `/hamradio_rotator` 与 `/hamradio_tower check` 命令。
* **电台侧接口**：`WireRoute` 认旋转器为牵线端点、原逻辑整体保留为 `clickLegacy`；`RadioServer` 的选路、`vector`、`matched`、`inputGamma`、`tune`、`site` 加旋转器分支，天调匹配记在旋转器天线名下；`Device` 的 40 tick 链路清理保护指向旋转器的供电、射频与扩展射频链路。
* **只读卫星跟踪**：TLE 放 `config/hamradio/tle`，单文件 ≤64 KB、最多 64 个文件、最多 64 条记录，状态分 `CURRENT`／`EXPIRED`（历元超 7 天）／`FUTURE_EPOCH`；地面站写 `config/hamradio-tower-tracking.json`，过境用 SGP4 单线程算、缓存 300 秒、列表每页 5 颗，界面只提示方位仰角，不自动转塔。
* 修正 `message.hamradio.tower_rotator.error.READY` 文案错位，中英改为「旋转器已就绪」／「Rotator is ready」。

### 3.3.2

* **网站桥接 WebBridge**：新增 `radio.WebBridge`，服务端每 0.2 秒把在线玩家（名字、坐标、维度、朝向、血量）和电台设备（方块电台、玩家背包里的手持台）推到本机 `http://127.0.0.1:25572/api/push`，每 0.5 秒拉取网页当前选中的监听设备；`config/hamradio/web.properties` 里 `enabled`、`endpoint` 可改，默认开启，关掉后不推送也不监听。
* **网页收听只复制不耗电**：`route()` 给接收机发音频时把同一帧交给桥接；方块电台只做 `available()` 只读判断、不建游戏会话，手持台复制玩家当前守频收到的帧，网页监听不扣 FE、不改游戏内状态。

### 3.3.1

* **CVSD 话音编解码**：连续可变斜率增量调制，每采样 1 位、8 kbit/s，3 位同值放大步长、否则收紧，步长 16–3200。循环回放 300 Hz 正弦，误差 0.21（SNR 约 13 dB）。无专利，可替代带专利的声码器做载波话音档。

### 3.3.0

* **卫星观测点改按世界坐标**：世界原点 `(0,0)` 是北京（39.9042°N／116.4074°E），1 格 = 1 米，+x 向东、+z 向南；打开卫星页、选星、跟踪时都按玩家脚下坐标重算方位、仰角、过境与多普勒，不再固定示例站。
* **9600 G3RUH 调制解调**：NRZI 差分（1 不跳变、0 跳变）+ 自同步加扰（x^17 + x^12 + 1，初值全 1，收端同式自恢复）+ 48 kHz／9600 符号率（5 采样一符号）逐符号积分判决，解扰后交 HDLC 拆帧与 FCS 校验。
* 自检新增 4 条：9600 整链回环（帧 → 加扰 → 基带 → 判决 → 解扰 → HDLC，呼号与载荷逐字节比对）、digipeater 路径不被改写、-8 dB 必须解不出、加扰器自反。

### 3.2.4

* **电离层图晨昏线交接平滑**：太阳—地球切面里越过晨昏线的样点不再一刀切掉，两侧各按余弦权重把日照半球那一列混进来（D 层在交接处先亮后暗，其余三层一并过渡），密度趋零的边缘也按比例淡出；太阳与地球尺寸、中间分隔线、层名位置全部保持原样。

### 3.2.3

* **在 B 上做的改动会生效**：选中 B 后设频率、改模式、选亚音、调频差、改步进、功率、静噪和尾音，退回 A 时不再被覆盖回旧值；A 的数据照旧原样保留。
* **CTCSS／DCS 列表整页覆盖**：列表改在按钮之后绘制，铺满整页、不再被「下一信道／存储／载入／中继切换」压住；行数按窗口高度算，滚轮翻页与点选命中用同一套行距。
* **发射时频谱出现载波**：按讲即由服务端送出载波峰值，不再要求通过发射门限；客户端在峰值表缺这一条时补上自己的发射峰。载波因中继频差落在 ±25 kHz 之外时，窗口左右边缘各画一条暗橙短标。

### 3.2.2

* **信道逻辑改为双频守候**（UV‑K6 式）：A、B 两个守候频道各自保存频率、模式、亚音、频差、步进、功率、静噪和尾音，接收同时守两个频率，谁的信号好就听谁；发射、天调、驻波、耗电、FT8 排队与待发判定都按当前频道走。
* **A/B 按钮**：「调谐」页原来的「选 B 为 A」换成「A/B」，作用等同于直接切换频率；第一次按下时把当前频率复制成 B 再切过去。按钮只出现在双段机上。
* **频谱只显示当前频道**：服务端峰值与客户端中心统一取当前守候频率，切 A/B 时清空瀑布，不再出现按 A 计算、按 B 绘制导致峰值落在窗口外的情况。
* **发射时显示载波尖峰**：没有实时基带帧（发射中或静默）时用服务端峰值按 ±8 kHz 合成一行，窗口内的峰值额外画一根橙色标线，状态字从「基带待机」改为「载波峰值」。
* **CTCSS／DCS 下拉菜单**：信道页的「设 CTCSS Hz」「设 DCS」换成 `CTCSS ▾`、`DCS ▾`，5 列列表、滚轮翻页、点选即生效；CTCSS 列 50 个标准亚音，DCS 列 103 个标准码，首项都是「关」。
* **信道载入到另一侧**：信道页新增「载入到 B」，双段机可把当前信道载入另一侧并直接切过去。

### 3.2.1

* **FT8 发射时长修正**：由 0.6 秒（12 tick）改为 12.65 秒（253 tick），与 300 tick 的 15 秒时隙精确对齐，发射状态和音频不再刚响即断。
* **FT8 列表回显本台报文**：发射后在报文列表显示自己发出的 CQ／通联报文，前缀 `TX`、淡黄底色，与收到的信号区分，方便确认真实发出了什么。
* **依赖版本约束放宽**：Fabric Loader、Minecraft、Fabric API 由精确匹配改为最低版本要求，更新版加载器和 API 不再被拒绝加载。
* 修正元数据作者字段。

### 3.2.0

* 雨衰改用 **ITU‑R P.838** 模型，按降雨强度计算，仅作用于 10 GHz 以上。
* 新增 SSB 群时延、八木天线高度因子、天线互耦。
* 传播系数外置到 `data/hamradio/propagation.json`，可直接修改，无需重新编译。
* 默认使用乡村环境噪声。
* D‑STAR／C4FM 降级为仅载波。

## 模组特性

* **按真机建模的 42 款电台。** 手台、车台、基地台、SDR 式分体机，机壳分屏、按键布局、屏幕分区各自对应原厂参考，共用一套功能页。
* **游戏内的模拟射频链路。** 天线增益随方向与极化变化，馈线按频率和线长扣损耗，建筑遮挡用有限方块采样估算，信号与噪声在同一频谱里竞争。
* **真实传播骨架。** 弯曲地球上的多层一至三跳天波、D 层吸收、地波、电离层散射、流星余迹散射、偶发 E、卫星转发，外加大气与空间天气事件。
* **空间天气可选跟现实。** 服务端能取 NOAA 太阳通量与 K 指数压进上述传播模型；个人面板给 MUF／LUF、foF2 与逐波段余量。
* **完整的台站链。** 发电 → 储能 → 馈线 → 电台 → 天线，FE 计费，积灰与天气影响产量。
* **可以自立塔。** 三种塔型、塔顶旋转器与六种八木，同轴与供电分别走线，TLE 卫星跟踪只提示角度、不自动转塔。
* **文字与图像通信。** AX.25 的 APRS 定位报文、15 秒时隙的 FT8 与自动应答（含 2 m/70 cm 月面反射 EME）、43 项模式的 SSTV。
* **双频守候。** A、B 两路同时接收，当前频道前有 ▶ 标记，「A/B」一键直接切换频率，在任一路上改的频率与亚音都会写回该路。
* **可视化。** 指针 S 表、驻波表、基带 FFT、瀑布、3K 眼镜的路径可视化、个人面板的电离层剖面。
* **不碰现实。** 不发真实射频、不进 APRS‑IS、不读现实坐标、不存语音；卫星轨道走公开 TLE。
* **可服务器化。** 无必需管理员命令，多人权限按方块交互判定，服主可用 `hamradio.json` 调传播、噪声、卫星观测点和 FT8 自动应答，也能在 `live-weather.properties` 关掉现实空间天气、在 `hamradio-tower-tracking.json` 填塔地面站。

## 实现的内容

### 设备

* 42 款电台：BaoFeng UV‑5R，泉盛 UV‑K5／K6，Yaesu FT‑60R／65R／70DR／4XR／25R、FT5DR、FT‑2980R、FT‑710、FT‑891、FT‑991A、FTDX10、FTDX101D、FTM‑300DR／500DR，Icom IC‑T10、IC‑V86／U86、IC‑2730A、IC‑705、IC‑7100、IC‑718、IC‑7300、IC‑7300MK2、IC‑7610、IC‑7760、IC‑905、IC‑9700、ID‑50A、ID‑52A PLUS，Kenwood TH‑D72A／D74A／D75A、TM‑V71A、TM‑D710GA、TS‑590SG／890S／990S，Xiegu G90。
* 手台 17 款共 34 个便携八木模型，统一按安装点放大 2 倍。
* 地面中继台（Yaesu DR‑2X 原型）、无线手咪、手台充电基座、个人面板、3K 眼镜、天调。

### 天线塔

* 塔型：SMALL 4 节、MEDIUM 8 节 2 道斜撑、LARGE 12 节 4 道斜撑，基座分小／中／大三款。
* 构件：基座、节、顶、平台、钢梯（长度 = 节数 +3、朝外），顶上方必须是平台。
* 旋转器：2°/tick 转向、2 FE/tick 运行、JOG 5°、同轴 1 条、供电最多 8 条、结构每 20 tick 复查。
* 塔顶天线：20／15／10 m 八木需 MEDIUM 以上，三波段八木需 LARGE，2 m 与 70 cm 任意塔型。
* 卫星跟踪：`config/hamradio/tle` 只读目录，SGP4 算过境，界面只提示方位与仰角。

### 天线

* 水平半波偶极、正 V、倒 V、160 米专用倒 V、固定八木、GP 垂直地网、固定 U/V 双段、手台胶棒、手台便携八木、便携 HF、云台八木、微波抛物面；3.4.0 新增 6 款长梁/阵列八木（`yagi_long`、`yagi_array_2x2`、`yagi_array_2x4` 与 `rotator_` 同名三款），支持 UV 与 1.25 m、四档极化，振子长度按真实 λ 计算（1 格 = 1 m）。
* 八木方向图按真实阵因子算：3／5 元、0.2λ 间距、端射相位与半波单元零点，正前方峰值仍 10／6 dBi，前后比固定约 23.5 dB、便携约 15.2 dB。
* 架设预览：蓝色可用、红色受阻，多配置可切组，按最长配置检查净空，不覆盖方块。
* 固定天线可手动设方位／仰角或对准坐标（新固定长梁/阵列可一键「对月指向」）；云台八木支持手动、天波／地波对准、卫星跟踪（新阵列及现有云台均支持 `MOON` 对月自动跟踪，月落待机、月升恢复）。

### 能源

* 太阳能板（1×2 格、高 1.5，仅白天）、小型风力发电机（1×1、高 5，昼夜）、储能电池（五段电量、顶灯指示）、充电基座。
* FE 计费：手台 `18 + ceil(8 × W)`，固定台与中继 `165 + ceil(5.5 × W)`，另计待机与线路损耗。
* 积灰衰减与天气波动（±7 EU/s）。

### 通信

* 波段：160／80‑75／60／40／30／20／17／15／12／10／6 m、2 m／1.25 m／70 cm／23 cm，游戏微波档 17 cm／13 cm／6 cm／3 cm。
* 模式：AM、USB、LSB、FM、NFM、CW、D‑STAR（仅载波）、C4FM（仅载波）、APRS、FT8。
* 8 个信道、频差、CTCSS、DCS、双频 A/B、步进 10 Hz–50 kHz。
* 内置／外置天调，游戏驻波上限 3:1（G90 10:1、IC‑705 外置 6:1）。
* 语音按讲、手咪、发射监听、SQL 0–9 静噪、CW 直键与外部电键、自定义尾音。
* APRS：2 m 1200 Bd、30 m 300 Bd，坐标报文，`WIDE1-1,WIDE2-1` 两跳转发。
* 9600 G3RUH：NRZI + x^17+x^12+1 自同步加扰 + 5 采样一符号积分判决 + HDLC/FCS。
* CVSD：8 kbit/s 增量调制，每采样 1 位，步长按 3 位同值自适应。
* FT8：6 条标准报文模板、300 tick（15 秒）时隙、40 tick 宽限、50 Hz 队列容差、自动应答与 RRR 偏好；报告按 2500 Hz 带宽换算，门限附近软概率解码；3.4.0 开放非微波 V/UHF 段 FT8（IC-9700、FT-991A 等），支持游戏月亮 EME 月面反射。
* SSTV：43 项模式，含 Robot、AVT、Martin、Scottie、Wraase、PD、Pasokon、MP／MR／ML、MP‑N、MC‑N；支持自动识别（含无 VIS 头中途入台）、逐行实时预览解码、关闭面板后台发完、系统文件选择器与窗口拖拽图片导入。
* CW 与前端：650 ms 电键帧挂起与慢释放 CW AGC、4 阶窄 CW 滤波与音调中心通带、可调 `cwPitch`、RF 直通/前放/ATT −12 dB/ATT −20 dB 四档、带外阻塞减敏与同频信号过载削波失真（≤8 W 手台豁免），无源 ATT 按级联噪声温度衰减天线侧噪声；SSB 邻道溅射、PA 热保护降额、可选 TOT 与可选短天线效率惩罚。
* 卫星：ISS、SO‑50、AO‑123、AO‑7 Mode B、FO‑29、AO‑73、JO‑97、RS‑44、SO‑131，SGP4 预测。

### 观察与模拟

* 3K 眼镜：直达、遮挡、地波、单／双／三跳天波、散射、偶发 E、中继两段、卫星示意，2048 格内同步最近 32 条。
* 指针 S 表（短波 S9 = −73 dBm、30 MHz 以上 −93 dBm）、驻波表、平均／峰值、基带 FFT ±8 kHz、宽带估算 ±25 kHz；子页与平均/峰值偏好跨会话记忆，发射/静噪期间基带 FFT 持续工作，瀑布单纹理一次 blit 绘制。
* 空间天气七类事件、电离层剖面视图、流星与流星雨、行进电离层扰动。
* 个人面板「HF 预测」：SFI／Kp、MUF／LUF／foF2／吸收，16 个波段的状态与余量；「月球 EME」页：月相、月亮方位仰角、延迟与多普勒估算及月面 HUD 标记开关。
* 天线分析仪：±10% 扫频 81 点的驻波曲线，给谐振点、最小驻波、2:1 带宽、Q 与八木前后比。

### 机型扩展

机型扩展入口为 `hamradio:models_v1`（`radio.api.ModelExtension`，API 1）。将兼容扩展的同一 JAR 放入双端 `mods`；硬锁某个主模组版本的扩展须与该版本配套使用。卸载前取回基座内物品、关闭服务器、备份世界再从双端移除模组；移除后自定义设备和接线不能保留。

### 42 款电台：原厂资料、实体资源和操作页对照

这一表格记录机身外观参考。电台直接使用通用功能页。`item/` 和 `block/` 是主 JAR 的 `assets/hamradio/models/` 下的模型；台机烧毁模型在 `special/`，手台附件与基座组合在 `item/`。驻波列是游戏显示方案；独立的游戏诊断不是原机面板仪表。部分机型的原厂完整照片未能取得，侧背板与铭牌作像素化近似；资料入口不等于逐机照片已全数核验。

|模组 ID（`hamradio:`）|机壳与分屏|模型与贴图|实体面板上的主要控件|驻波位置|厂商资料|
|-|-|-|-|-|-|
|`uv_5r`|左座／数字键／横栅  1 屏区|`item/uv_5r`  `radio30/uv_5r.png`|MENU、▲、▼、A/B|仅游戏诊断|[BaoFeng UV‑5R](https://www.baofengradio.com/products/uv‑5r)|
|`uv_k5`|左座／数字键／冲孔格栅  1 屏区|`item/uv_k5`  `radio30/uv_k5.png`|M、▲、▼、A/B|仅游戏诊断|[泉盛资料入口](http://www.qsfj.com/)|
|`uv_k6`|左座／数字键／冲孔格栅  1 屏区|`item/uv_k6`  `radio30/uv_k6.png`|M、▲、▼、A/B|仅游戏诊断|[泉盛资料入口](http://www.qsfj.com/)|
|`ft_60r`|左座／数字键／阶梯格栅  1 屏区|`item/ft_60r`  `radio30/ft_60r.png`|V/M、▲、▼、BAND|仅游戏诊断|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|
|`ft_65r`|左座／数字键／横栅  1 屏区|`item/ft_65r`  `radio30/ft_65r.png`|F、▲、▼、V/M|仅游戏诊断|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|
|`ft_70dr`|左座／数字键／阶梯格栅  1 屏区|`item/ft_70dr`  `radio30/ft_70dr.png`|MODE、BAND、V/M、DIAL|仅游戏诊断|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|
|`ft5dr`|左座／触屏／横栅  1 屏区|`item/ft5dr`  `radio30/ft5dr.png`|A/B、MODE、BAND、V/M|仅游戏诊断|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|
|`ft_4xr`|左座／数字键／阶梯格栅  1 屏区|`item/ft_4xr`  `radio30/ft_4xr.png`|F、▲、▼、BAND|仅游戏诊断|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|
|`ft_25r`|左座／数字键／阶梯格栅  1 屏区|`item/ft_25r`  `radio30/ft_25r.png`|F、▲、▼、V/M|仅游戏诊断|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|
|`id_50a`|左座／导航键／横栅  1 屏区|`item/id_50a`  `radio30/id_50a.png`|MODE、ENT、V/M、BAND|仅游戏诊断|[Icom ID‑50A](https://www.icomjapan.com/lineup/products/ID‑50A/)|
|`id_52a_plus`|左座／导航键／横栅  1 屏区|`item/id_52a_plus`  `radio30/id_52a_plus.png`|MODE、ENT、QUICK、BAND|仅游戏诊断|[Icom ID‑52APLUS](https://www.icomjapan.com/lineup/products/ID‑52APLUS/)|
|`ic_t10`|左座／精简键／横栅  1 屏区|`item/ic_t10`  `radio30/ic_t10.png`|MODE、▲、▼、V/M|仅游戏诊断|[Icom IC‑T10](https://www.icomjapan.com/lineup/products/IC‑T10/)|
|`ic_v86`|左座／精简键／竖栅  1 屏区|`item/ic_v86`  `radio30/ic_v86.png`|V/M、▲、▼、SQL|仅游戏诊断|[Icom IC‑V86](https://www.icomjapan.com/lineup/products/IC‑V86/)|
|`ic_u86`|左座／精简键／竖栅  1 屏区|`item/ic_u86`  `radio30/ic_u86.png`|V/M、▲、▼、SQL|仅游戏诊断|[Icom 设备支持](https://www.icomjapan.com/support/)|
|`th_d72a`|右座／数字键／冲孔格栅  1 屏区|`item/th_d72a`  `radio30/th_d72a.png`|MENU、ENT、A/B、BAND|仅游戏诊断|[Kenwood 业余无线电手册入口](https://www.kenwood.com/i/products/info/amateur.html)|
|`th_d74a`|右座／数字键／阶梯格栅  1 屏区|`item/th_d74a`  `radio30/th_d74a.png`|MENU、ENT、A/B、MODE|仅游戏诊断|[Kenwood 业余无线电手册入口](https://www.kenwood.com/i/products/info/amateur.html)|
|`th_d75a`|右座／数字键／阶梯格栅  1 屏区|`item/th_d75a`  `radio30/th_d75a.png`|MENU、ENT、A/B、MODE|仅游戏诊断|[Kenwood 业余无线电手册入口](https://www.kenwood.com/i/products/info/amateur.html)|
|`ic_2730a`|分体  1 屏区|`block/ic_2730a`  `radio30/ic_2730a.png`|DIAL、MAIN、V/M、BAND、SQL、DIAL|仅游戏诊断|[Icom IC‑2730A](https://www.icomjapan.com/lineup/products/IC‑2730A/)|
|`ic_705`|便携  1 屏区|`block/ic_705`  `radio30/ic_705.png`|AF/SQL、TUNING、MENU、MODE、BAND|屏内条形驻波|[Icom IC‑705](https://www.icomjapan.com/lineup/products/IC‑705/)|
|`ic_7100`|分体  1 屏区|`block/ic_7100`  `radio30/ic_7100.png`|TUNING、MENU、MODE、BAND、AF/SQL|屏内条形驻波|[Icom IC‑7100USA](https://www.icomjapan.com/lineup/products/IC‑7100USA/)|
|`ic_718`|正面扬声器  1 屏区|`block/ic_718`  `radio30/ic_718.png`|AF、RF、TUNING、MODE、BAND、V/M|屏内条形驻波|[Icom IC‑718](https://www.icomjapan.com/lineup/products/IC‑718/)|
|`ic_7300`|台式散热  1 屏区|`block/ic_7300`  `radio30/ic_7300.png`|POWER、AF/RF、TUNE、TUNING、MENU、MODE、BAND|屏内条形驻波|[Icom IC‑7300EUR](https://www.icomjapan.com/lineup/products/IC‑7300EUR/)|
|`ic_7300mk2`|台式散热  1 屏区|`block/ic_7300mk2`  `radio30/ic_7300mk2.png`|POWER、AF/RF、TUNE、TUNING、MENU、MODE、BAND|屏内条形驻波|[Icom IC‑7300MK2](https://www.icomjapan.com/lineup/products/IC‑7300MK2/)|
|`ic_7610`|台式散热  1 屏区|`block/ic_7610`  `radio30/ic_7610.png`|POWER、AF/RF、TUNE、TUNING、MAIN、MENU、BAND、MODE|屏内条形驻波|[Icom IC‑7610](https://www.icomjapan.com/lineup/products/IC‑7610/)|
|`ic_7760`|分体  2 屏区|`block/ic_7760`  `radio30/ic_7760.png`|POWER、MENU、MODE、BAND、TUNING、TUNE、AF/RF|屏内条形驻波|[Icom IC‑7760](https://www.icomjapan.com/lineup/products/IC‑7760/)|
|`ic_905`|分体  1 屏区|`block/ic_905`  `radio30/ic_905.png`|AF SQL、TUNING、MENU、BAND、MODE|屏内条形驻波|[Icom IC‑905](https://www.icomjapan.com/lineup/products/IC‑905/)|
|`ic_9700`|台式散热  1 屏区|`block/ic_9700`  `radio30/ic_9700.png`|POWER、AF/RF、TUNING、MAIN、MENU、MODE、BAND|屏内条形驻波|[Icom IC‑9700](https://www.icomjapan.com/lineup/products/IC‑9700/)|
|`ft_2980r`|车台散热  1 屏区|`block/ft_2980r`  `radio30/ft_2980r.png`|VOL、SQL、DIAL、MHz、REV、D/M|仅游戏诊断|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|
|`ft_710`|台式散热  1 屏区|`block/ft_710`  `radio30/ft_710.png`|POWER、AF、TUNE、FUNC、TUNING、MODE、BAND|屏内条形驻波|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|
|`ft_891`|分体  1 屏区|`block/ft_891`  `radio30/ft_891.png`|A/B、TUNING、MULTI、A、B、C|屏内条形驻波|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|
|`ft_991a`|台式散热  1 屏区|`block/ft_991a`  `radio30/ft_991a.png`|POWER、AF/RF、TUNING、TUNE、MODE、BAND、F/M|屏内条形驻波|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|
|`ftdx10`|台式散热  1 屏区|`block/ftdx10`  `radio30/ftdx10.png`|TUNING、AF、TUNE、POWER、MODE、BAND、FUNC|屏内条形驻波|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|
|`ftdx101d`|台式散热  1 屏区|`block/ftdx101d`  `radio30/ftdx101d.png`|POWER、AF、TUNE、MAIN、SUB、MODE、BAND、FUNC|屏内指针驻波|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|
|`ftm_300dr`|分体  1 屏区|`block/ftm_300dr`  `radio30/ftm_300dr.png`|DIAL、DIAL、BAND、MODE、V/M、A/B|仅游戏诊断|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|
|`ftm_500dr`|分体  1 屏区|`block/ftm_500dr`  `radio30/ftm_500dr.png`|DIAL、VOL、BAND、GM、MODE、A/B|仅游戏诊断|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|
|`g90`|分体  1 屏区|`block/g90`  `radio30/g90.png`|AF、TUNING、TUNE、MODE、BAND、FUNC|屏内条形驻波|[Xiegu G90 产品资料](https://xiegu.eu/product/xiegu‑g90/)|
|`tm_v71a`|分体  1 屏区|`block/tm_v71a`  `radio30/tm_v71a.png`|DIAL、VOL SQL、BAND、VFO、MR、F|仅游戏诊断|[Kenwood 业余无线电手册入口](https://www.kenwood.com/i/products/info/amateur.html)|
|`tm_d710ga`|分体  1 屏区|`block/tm_d710ga`  `radio30/tm_d710ga.png`|DIAL、VOL、A/B、VFO、MR、F、MSG|仅游戏诊断|[Kenwood 业余无线电手册入口](https://www.kenwood.com/i/products/info/amateur.html)|
|`ts_590sg`|台式散热  1 屏区|`block/ts_590sg`  `radio30/ts_590sg.png`|AF、TUNE、TUNING、MODE、BAND、M/V、MENU|屏内条形驻波|[Kenwood 业余无线电手册入口](https://www.kenwood.com/i/products/info/amateur.html)|
|`ts_890s`|台式散热  1 屏区|`block/ts_890s`  `radio30/ts_890s.png`|POWER、TUNE、TUNING、AF/RF、MODE、BAND、MENU|屏内条形驻波|[Kenwood 业余无线电手册入口](https://www.kenwood.com/i/products/info/amateur.html)|
|`ts_990s`|台式散热  2 屏区|`block/ts_990s`  `radio30/ts_990s.png`|POWER、TUNE、MAIN、SUB、MODE、BAND、MENU、AF/RF|屏内指针驻波|[Kenwood 业余无线电手册入口](https://www.kenwood.com/i/products/info/amateur.html)|
|`repeater`|机架  1 屏区|`block/repeater`  `radio30/repeater.png`|SET、A、B|仅游戏诊断|[Yaesu 业余台资料／手册入口](https://www.yaesu.com/)|

## 安装

1. 安装上述 Minecraft 版本和加载器。
2. 将发布 JAR 放入该游戏实例的 mods 文件夹。
3. Fabric API 使用 0.161.0+26.2 或更高版本；Team Reborn Energy 5.0.0 已内置于主 JAR，无需另装。
4. 启动该实例，在模组列表中确认已加载。
5. Fabric Loader 0.20.1 或更高版本均可加载本模组，无需再安装额外版本的 Loader JAR。

## 从源码构建

解压完整源码 ZIP，使用上面列出的构建 JDK，在工程目录执行：

* Windows：`gradlew.bat build`
* Linux 或 macOS：`sh ./gradlew build`

首次构建需要联网下载 Gradle 与依赖。发布文件位于对应模块构建任务的输出目录，请使用经验证的模组 JAR。

## 文档

* 功能说明与常见问题：`HamRadio-3.3.4-功能说明与常见问题.md`
* 版本与介绍（本版本更新、模组特性、实现的内容、玩法、文档链接、画廊）：`HamRadio-3.3.4-Release说明.md`
* 仓库主页：[https://github.com/BA3MCP/HamRadio](https://github.com/BA3MCP/HamRadio)
* APRS 细节：[https://github.com/BA3MCP/HamRadio/blob/main/art/docs/APRS.md](https://github.com/BA3MCP/HamRadio/blob/main/art/docs/APRS.md)
* 音频设计：[https://github.com/BA3MCP/HamRadio/blob/main/art/docs/AUDIO-DESIGN.md](https://github.com/BA3MCP/HamRadio/blob/main/art/docs/AUDIO-DESIGN.md)
* Fabric 兼容边界：[https://github.com/BA3MCP/HamRadio/blob/main/art/docs/FABRIC-COMPATIBILITY.md](https://github.com/BA3MCP/HamRadio/blob/main/art/docs/FABRIC-COMPATIBILITY.md)
* 3.2.0 传播模型：[https://github.com/BA3MCP/HamRadio/blob/main/art/docs/PROPAGATION-3.2.0.md](https://github.com/BA3MCP/HamRadio/blob/main/art/docs/PROPAGATION-3.2.0.md)

## 验证记录

已通过 Gradle 离线构建（`build`，含 `test`、`radioSelfTest`、`verifyReleaseContents`）、加载器元数据与发布 JAR 内容检查。3.4.0 新增的 6 款八木与阵列几何/精确波长、EME 月亮方向与原版变换一致、极化/法拉第/多普勒与延迟、各档 EME 链路预算梯度、过载与 ATT 消除、5 W 手台豁免、无源 ATT 噪声缩放与分机型 NF/功率/带宽指标均已加入 `EmeAntennaSelfTest` 并在离线自检中通过；早期版本的启动与游戏内测试记录见各历史版本说明。3.4.0 新增的物品模型图标、电台新按钮/月球页/月面 HUD 的实际游戏内布局与实机联机收发、以及搭配不同光影包的实机观感未在本地客户端实机启动验证，建议发布前在单人存档实机过一遍。
