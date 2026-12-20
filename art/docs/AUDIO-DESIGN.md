# 音频与 FE 接入、调参和验收

## 收发接入点

|位置|职责|
|-|-|
|`HamClient.tick`、`RadioAudio.record`|录音线程取得 16 kHz 单声道，每 320 样本一帧。游戏线程只取有界队列、发送原 `Packets.Voice`。SQL 0 且麦克风获准、玩家按讲时，`ChannelNoise.microphone` 叠加合成底噪和雷电杂音；不混入收到的音频。|
|`CwKeyer` / `CwTone`|键盘事件和兼容输入分别记录按下/抬起时间，在音频采样时基生成带包络的连续波；输出穿过相同传播链路。|
|`RadioServer.voice` → `route`|校验发射、权限、供电及频率。用现有 `link`、中继与卫星预算决定链路强度；以 `ChannelRules` 得到幅度、接收端频偏和静噪判定。每个源按连续 20 ms 音频槽传送；客户端声明能收 `ChannelFrame` 才使用该扩展，否则回退原 `Audio` 包。`Voice`、`Audio` 和存档协议没有换结构。|
|`RadioAudio.playback`|麦克风 PCM 是解析包络的实信号输入。为兼容旧包，并避免上行两份采样，接收工作线程在复乘之前逐源重建解析包络。`AntiAlias` → `Hilbert`（实分支延时对齐）→ `ComplexMixer`（连续相位、逐源频移和复求和）→ `ChannelNoise`（复高斯 I/Q）→ `IfFilter`（两路 IF 带通，之后取实部分支）→ `Agc` → 耳机；同一 IF 输出也可送 SSTV 解码。|
|`SstvClient` / `SstvModes` / `SstvModem`|路径和原图只在客户端。独立线程加载、编码或保存，接收侧流式解码；网络只传扫描音。手动模式可用选定的两次行同步定位无 VIS 的扫行（AVT 无行同步，仍需其开始计时信号）。|
|`RadioServer.finishAudio` / `RadioAudio.relayTail`|中继收尾标记排在在途音频之后，静音 5 帧，每帧 320 个样本，合计 100 ms；本地音频时钟维持 RX 状态。已有自定义尾音可以在空白之后播放。|
|`FeBridge`|在 HamRadio 的方块实体与手台物品上注册 Team Reborn Energy 查找接口。发电机/电池输出，电池/台机/中继/充电座输入，手台物品接收。存量沿用 `energy` 与 `capacity`；事务回滚恢复数值，不同步耐久变化；提交后才处理电量显示与容量磨损。|

天线、馈线、`RadioSky`、电离层和地形、多跳与散射、SGP4 轨道、FT8/APRS、模型、物品注册、配方和存档字段保留各自职责。`SatelliteService.audioDoppler` 从轨道距离差与接收位置投影近似估算下行频偏，再叠加逐收发对模拟本振偏差。默认传播预算不是完整 RF/FM 或数字调制解调系统，不求解 Maxwell 全场。参考 [VARadio](https://github.com/Ethernos-Studio/VARadio) 的逐接收者波形思路，未导入其代码或服务。

## 参数与缓冲

* 16 kHz 单声道、320 样本/帧，延续现有 PCM 压扩格式，奈奎斯特为 8 kHz。`AntiAlias` 用 127 点窗化 FIR 保留至约 6 kHz，在 6.95 kHz 前后进入阻带，放在移频之前。实际信号强弱由链路预算决定。上升/下降边缘用短包络和零输入冲洗；各源 FIR 延迟贯穿正常帧，不逐帧重置。导入尾音重采样使用有抗混叠的窗化 sinc。
* 混音拒绝非有限值及超出 ±1050 Hz 的频偏。复振荡器相位连续、最大偏移再限幅。强源统一按比例缩放整组幅度和噪声以保持动态范围，滤波后再做 AGC。IF 源码入口是 `RadioAudio`：CW 280–1120 Hz，其他约 230–3450 Hz（FM 类上限 4100 Hz）。
* `config/hamradio-audio.json`：`attack` 8 ms，`release` 220 ms，`maxGain` 6，`noise` 0.003；重启客户端读入。SQL 1–9 要同时达到 `max(调制所需 SNR,(SQL−1)×2.5 dB)` 与 `−124+3×SQL dBm`，SQL 0 开放底噪。外接电键配置是 `keyInput`、`keyThreshold`，见玩法说明。
* Java Sound 工作线程持有声卡；游戏线程只交换帧和状态。接收初次播放预缓冲约 40 ms；队列溢出时保实时、丢旧帧。网络阻塞会影响音质、CW 与 SSTV，不能承诺实际端到端延迟或速度。

## 核对资料与验证范围

* MMSSTV 的发射/接收菜单、作者模式说明及扫描时序分别来自 [SSTV mode table](https://github.com/n5ac/mmsstv/blob/master/sstv.cpp)、[模式说明](https://github.com/n5ac/mmsstv/blob/master/mode.txt) 与对应原作者发送逻辑。43 项标准菜单模式均有 TX/RX；M3、M4、Robot 24 黑白是额外传统模式。N-VIS 的六位符号按参考软件实际发射顺序，MC110-N 采用其代码的 140 ms 扫描量；这些细节以软件互通为准。`AudioSelfTest` 逐项测试的音频离线经过编码、压扩、95 Hz 频移、复 IF、实部和 AGC 后，解码检查身份、长宽、时序和色块。另对 KI5UXW 的独立 Robot 36 WAV（`SSTV-Complete-Transmission-Outdated.wav`）进行交叉解码，识别为 320×240；没有其余模式逐一外部录音或真实电台互通的证明。
* 抗混叠回归覆盖正负极限频移、带边单音、近奈奎斯特扫频及 48→16 kHz 折叠试验，判定阈值为折叠相对满幅低于 45 dB。另检查跨帧对齐、多源求和、接收者频偏、复高斯噪声、静噪、电平差、可调 AGC、合成软件麦克风杂音、短于 tick 的 CW 短划和 100 ms 帧数。
* Core Utilities 作者发布文件 9774037：检查了 `core\_utilities` 2.0.4 元数据，要求 Minecraft 26.2、Fabric Loader ≥0.19.3、Fabric API、Java ≥25，两份 Mixin 配置均无注入项。其嵌套 `team\_reborn\_energy` 5.0.0 与 Fabric Maven 发布库字节一致。已核对其 `EnergyStorage.SIDED` 注册覆盖线缆、三类发电、四档储能和用电机器；非能源资源使用 `core\_utilities` 命名空间（共享标签另按 `c` / `minecraft` 合并），HamRadio 不覆盖其物品、管道、工具与配方。没有启动同装环境；安装者可用 README 中的方向表逐类复核。`EnergySelfTest` 使用 Fabric 事务检查容量、双向交换及嵌套和外层回滚，原有测试继续检查线路计量和旧存档。

