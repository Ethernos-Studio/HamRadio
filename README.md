# HamRadio — Groundwave Edition

本仓库是 HamRadio 3.3.6 的 **Groundwave 适配版**（fork 自 [BA3MCP/HamRadio](https://github.com/BA3MCP/HamRadio)）：

- 依赖独立 Fabric library mod **Groundwave**（`groundwave >= 0.3.3`）；不要把 Groundwave 嵌进 HamRadio JAR，也不要在 `mods` 中同时保留旧版嵌套副本。
- 提供 Groundwave RadioBus 跨模组 FM 桥接；与 Skyfield Radio 同场时可互通。
- 本适配版已合并上游 HamRadio v3.3.6（BA3MCP/HamRadio，`e589bc8`），并以 Groundwave 0.3.3 重新构建；Skyfield 0.4.54 的 `SkyfieldBridge`/`RadioInterop` 行格式保持兼容。
- 版本号形如 `3.3.6-groundwave.N`，详情见 [Release](https://github.com/Ethernos-Studio/HamRadio/releases)。
- 上游功能、安装说明和游戏内玩法手册保留在下方。

---

# HamRadio 3.3.6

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
* **文字与图像通信。** AX.25 的 APRS 定位报文、30 秒时隙的 FT8 与自动应答、43 项模式的 SSTV。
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

* 水平半波偶极、正 V、倒 V、160 米专用倒 V、固定八木、GP 垂直地网、固定 U/V 双段、手台胶棒、手台便携八木、便携 HF、云台八木、微波抛物面。
* 八木方向图按真实阵因子算：3／5 元、0.2λ 间距、端射相位与半波单元零点，正前方峰值仍 10／6 dBi，前后比固定约 23.5 dB、便携约 15.2 dB。
* 架设预览：蓝色可用、红色受阻，多配置可切组，按最长配置检查净空，不覆盖方块。
* 固定天线可手动设方位／仰角或对准坐标；云台八木支持手动、天波／地波对准、卫星跟踪。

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
* FT8：6 条标准报文模板、300 tick（15 秒）时隙、40 tick 宽限、50 Hz 队列容差、自动应答与 RRR 偏好；报告按 2500 Hz 带宽换算，门限附近软概率解码。
* SSTV：43 项模式，含 Robot、AVT、Martin、Scottie、Wraase、PD、Pasokon、MP／MR／ML、MP‑N、MC‑N；支持自动识别（含无 VIS 头中途入台）、逐行实时预览解码、关闭面板后台发完、系统文件选择器与窗口拖拽图片导入。
* CW 与前端：650 ms 电键帧挂起与慢释放 CW AGC、4 阶窄 CW 滤波与音调中心通带、可调 `cwPitch`、RF 前放/ATT 三档与机型分级过载减敏、SSB 邻道溅射、PA 热保护降额、可选 TOT 与可选短天线效率惩罚。
* 卫星：ISS、SO‑50、AO‑123、AO‑7 Mode B、FO‑29、AO‑73、JO‑97、RS‑44、SO‑131，SGP4 预测。

### 观察与模拟

* 3K 眼镜：直达、遮挡、地波、单／双／三跳天波、散射、偶发 E、中继两段、卫星示意，2048 格内同步最近 32 条。
* 指针 S 表（短波 S9 = −73 dBm、30 MHz 以上 −93 dBm）、驻波表、平均／峰值、基带 FFT ±8 kHz、宽带估算 ±25 kHz。
* 空间天气七类事件、电离层剖面视图、流星与流星雨、行进电离层扰动。
* 个人面板「HF 预测」：SFI／Kp、MUF／LUF／foF2／吸收，16 个波段的状态与余量。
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

已通过 Gradle 构建、加载器元数据、Minecraft 目标版本和 Java 字节码检查。已完成游戏启动和游戏内功能测试。APRS、指针S表、FFT瀑布、新增传播与噪声相关改动仅做离线检查；个人面板 HF 预测页、天线分析仪界面与八木新方向图的实机手感未测；界面实机布局、实际联机、硬件电键和声卡、Core Utilities、Tech Reborn 和 RebornCore 的同装玩法及帧率未测。Tech Reborn 供电等级和接法的验证边界见源码内 `art/docs/FABRIC‑COMPATIBILITY.md`。
