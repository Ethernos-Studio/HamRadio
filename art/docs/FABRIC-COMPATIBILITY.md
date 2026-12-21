# Fabric 26.2 离线兼容核对

固定目标为 Minecraft Java 26.2、Fabric Loader 0.20.1、Java 25，不迁移旧存档、不改变编译基准。2026-12-20 核对 Fabric 官方版本接口及作者发布页：该游戏版本的最新正式 Fabric API 是 0.161.2+26.2。

|Fabric API|用途|验证|
|-|-|-|
|`0.161.0+26.2`|现服基准|正式构建与离线逻辑检查，依赖及接口签名核对|
|`0.161.1+26.2`|已声明的补丁版|依赖及接口签名离线回归|
|`0.161.2+26.2`|最新正式版|依赖及接口签名离线核对|

三行分别核对本模组单装与可选同装 Core Utilities 2.0.4 的依赖。未覆盖其他 Loader、其他 Minecraft 版本和 API 预览版，已做客户端或服务端启动、联机与实体设备检查。安装组合使用上述原版发布文件；Fabric 的语义版本谓词比较版本优先级，不把 `+26.2` 这类构建标记当作安全校验。完整性以实际发布文件为准。

## 发布包与证据

* Loader：Fabric Meta `https://meta.fabricmc.net/v2/versions/loader/26.2`；Fabric Maven `net.fabricmc:fabric-loader:0.20.1`，SHA-256 `d0c5a082e07410aaff9de7ab196aa6b4236002870f9ba3ad5c1260fcce5110ad`。
* Fabric API：作者发布接口 `https://api.modrinth.com/v2/project/P7dR8mSH/version?loaders=%5B%22fabric%22%5D\\\&game\\\_versions=%5B%2226.2%22%5D`；三个 JAR 均以该接口给出的 SHA-512 验证，和 Fabric Maven 发布的一致 SHA-256 记录如下。

  * `0.161.0+26.2`：`e5b858ceb13290c274e31cb888ff5a1a40cb91067e7ffab0b5b775aec51e216a`
  * `0.161.1+26.2`：`5bd61be5aa37c9e6849813a2c880a717d5f283ea0aa4053cd3d087fc3f326099`
  * `0.161.2+26.2`：`4bedc5106b3d27aa77f55a2c496249279e8051ce206935a7e30dba2c9bac040f`
* Core Utilities：作者 CurseForge 发布文件 9774037，SHA-256 `74f545938ad398e09650d896e685fef66e4abd83cb61c67152c26be521802b8f`。其清单要求 Minecraft 26.2、Java ≥25、Fabric Loader ≥0.19.3 和 Fabric API；两个 Mixin 配置没有注入条目。双包内置的 Team Reborn Energy 5.0.0 字节相同，要求 Fabric Transfer API ≥5.1.0。三组的 Transfer 模块分别为 8.0.13、8.0.14、8.0.14（省略发布构建后缀）。本模组不替换 Core 的配方、管道、工具或其他非能源资源。

## 复核方式

用 Java 25 运行 `art/CheckFabricLinks.java`：传入主模组 JAR、`-`（读取该 JAR 内的元数据）、Loader JAR、Core JAR、基准 API JAR、其他候选 API JAR，类路径包含同一 Loader JAR 和 Gson。脚本只解析发布包字节码及元数据，使用 Loader 的版本谓词检查实际 `depends` 和 `breaks`，不启动 Loader 的游戏流程。检查 HamRadio 和 Core 引用的 Loader/Fabric API/Energy 类与字段和方法描述符（含源码编译后的 lambda 引用），检查与基准相同的静态标志和可访问性及相关 access 规则是否保留。覆盖联网、世界与方块渲染、按键、资源接口和能源事务；它不证明 Fabric API 内部行为、客户端画面或声音设备没有差异。Maven 额外发布的开发/GameTest 依赖不作为玩家运行前置，本项目不启动 GameTest。

基准构建的 `radioSelfTest` 包含链路判定、DSP、模拟 SSTV 和 FE 事务检查。用 `art/SstvOfflineProbe.java` 可在独立 Java 进程核对 Robot 36 录音和 SSTV 本地文件流程。更多参数和接入点见 `AUDIO-DESIGN.md`。

独立 Robot 36 样本 SHA-256：`db9f95b26a55f2280d3fbb57749322b1da8d9a72eb4bb652d80e114ece6fa5fb`。录音是外部测试输入，不包含在发布包内。

## Tech Reborn 6.1.1 和 RebornCore 6.1.1

* 2026-12-20 核对作者在 Modrinth 的 Fabric 26.2 正式包。Tech Reborn [YsPVZIsK](https://modrinth.com/mod/techreborn/version/YsPVZIsK) SHA-256 `2f107cc3bc1baca14f0acd54ca6c895438e4ac9d30ea89fff1860ab0a1a46dc6`；RebornCore [xiERLsCF](https://modrinth.com/mod/reborncore/version/xiERLsCF) SHA-256 `d307a1cce84b6a97e05370879327c3c16baf0712ae5bcba70a652ada91928690`。Tech Reborn 内嵌的 RebornCore 与独立文件逐字节一致，二者内置的 Team Reborn Energy 5.0.0 与本模组采用的版本一致，共用同一套端口及事务接口。
* 两者的元数据接受 Loader ≥0.19.2、Fabric API ≥0.149.2+26.2 及 Minecraft 26.2 分支；Tech Reborn 要求 RebornCore `\\\~6.1.1`，RebornCore 声明不支持 Quilt。本模组维持上表三个组合，Loader 固定为 0.20.1、Java 25。RebornCore 可单独同装；它自带的 Mixin 未做运行验证。HamRadio 不包含新 Mixin，也没有新增第三方模组类引用或资源重叠。
* RebornCore 的 `PowerAcceptorBlockEntity` 通过 `EnergyStorage.SIDED` 暴露每侧输入、输出和功率限制；Tech Reborn 的 `techreborn:cable` 由自身网络主动向附近机器分发／从储能提取，并按配置的线缆档位和面向限制。`FeBridge` 不向这些线缆另开一条主动注入通道，而是开放标准端口，由线缆提取。直连机器使用对端公开的输入上限，HamRadio 每台设备额外有合计 80 FE/t 的直连接口送出上限。旧供电线、太阳能和风机发电量、内部存储单位、欠电规则均保留。不按功率等级自造电压或改变其他模组的配置。
* 校验工具在原 Core Utilities 参数之外支持 `--reborn <RebornCore.jar> <TechReborn.jar> <minecraft-26.2-client.jar>`。它验证双包内置库及嵌套 RebornCore 的一致性、独立运行与两种同装形式的依赖声明、原有资源无重名，以及对 Fabric 公共接口和共享能源库的字节码引用（原版 JAR 仅用于查验继承方法，不运行）。三组核对均通过：各解析 187 个本模组或共享能源库符号、312 个可选模组符号。`EnergySelfTest` 使用 Team Reborn 的真实存储 API 验证低档限流、不同档位上限、输入／输出、容量、守恒及回滚，三组 Fabric API 均通过。Core Utilities 2.0.4 也在这三组中单独复核通过依赖与符号检查，已核对三方同时运行。

