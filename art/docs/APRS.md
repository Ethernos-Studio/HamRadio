# APRS 游戏内分组链路

`Ax25` 为 UI 子集：目的与源加 0–2 路由地址，6 字符移位 ASCII，SSID 位 1–4、C/H 位 7、末段扩展位 0；控制 0x03、PID 0xF0、最多 256 字节信息、反射 CRC-16/X-25 小端、HDLC LSB 优先和位填充。`Afsk` 以 NRZI、连续相位和二音 I/Q 相关器工作，共用 16000 Hz 单声道、320 样本音频帧。144–148 MHz 用 1200 Bd、1200/2200 Hz；游戏 10.1476 MHz 用 300 Bd、1600/1800 Hz。相关器由游戏帧起点对齐，不是开放声卡的任意信号同步器；不宣称与现实 AX.25、APRS 网络或 TNC 互通。普通广播目的为 APRS，没有 ACK 或公网网关。

`AprsChannel` 从现有控制报文排队，通过 `RadioServer.route` 的分组入口、同一个 `RadioServer.link` 和原有发射资格、天线与 FE 计费处理。两档都复用 `Packets.encode/decode`；每个可接收端有独立的解调状态，FCS 通过才记录。监听客户端通过原 `ChannelFrame` 得到音频和 FFT 输入，不发送被解码的 AX.25 原始载荷；日志仍通过现有状态 JSON 回传。FT8 和 FM 语音中继未改。检测忙态按维度和载波匹配；同 tick 开始的突发不互相推迟，接收端逐 tick 判断重叠、最强和次强的 SNR 差，阈值严格大于 6 dB。出现失锁的帧不会续接成有效报文。

丢包按 `1-exp(-(SNR−8)/4)`（截到 0–1）及 41–45 字的线性长度因子，哈希取样以突发标识及接收者为输入，不新建 RNG。传播损耗、静噪、缺帧及校验彼此独立；这是确定性链路模型，不是模拟着重叠的模拟载波后再做真正射频解调。每维度最多 64 条待发送、12 个同时发射；每 tick 最多处理 48 个接收端，避免无界任务。直发不带中继地址；启用 WIDE 路径后有效帧才进入同频分组中继，沿用 `relay` 状态和标准功耗；下一 tick 可开始、最多两跳、每跳有效输出额外 −3 dB，临时缓存防同一节点重复转发。无需改 NBT 字段或包 ID。

## 离线检查

在 Java 25 下，不需 Minecraft 或额外库：

```sh
mkdir -p /tmp/ham-aprs-check
javac -d /tmp/ham-aprs-check src/main/java/radio/aprs/\\\\\\\*.java src/test/java/radio/aprs/AprsSelfTest.java
java -cp /tmp/ham-aprs-check radio.aprs.AprsSelfTest
```

判据覆盖 CRC 的标准向量、地址/SSID、位填充、两档波形回环、故意翻转正文位使 FCS 失效、分帧连续性、长度与 SNR 统计、碰撞阈值、退避和路径标记。常规离线回归另外检查经过游戏现有压扩的 UTF-8 报文。双人使用可按手册分别验证直发、忙信道、断开馈线、两级中继与收发仪表。

