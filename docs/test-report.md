# ViaCarpet 0.1.0 调试构建测试报告

**结论：可进入本地真机调试，未达到正式发布门槛。** 本轮在隔离的 Linux 环境运行了真实代理和 Via 插件，客户端与后端是按协议构造的 TCP 对端，不是 Minecraft 实例。没有接入生产服，没有代接受 Minecraft EULA，没有操作真实世界、认证、权限或转发配置。

## 被测构建与证据

- Linux x86_64，Temurin 25.0.5.1+2，Gradle Wrapper 9.2.1。Velocity 4.3.0 build 44（[PaperMC 元数据](https://fill.papermc.io/v3/projects/velocity/versions/4.3.0/builds/44)，上游 `4d93ece`），仅绑定回环地址。
- ViaVersion `5.12.2-20261027.145713-12` 和 ViaBackwards `5.12.2-20261027.152513-13` 均为 5.12.2-SNAPSHOT。目标环境未给两者的时间戳或文件哈希，不能据此断言字节级一致。隔离环境未装其他生产插件，Via 默认后端协议显式选为 754；没有复刻生产最低协议限制。
- P0–P3 的 [Actions](https://github.com/shenjackyuanjie/viacarpet/actions) 均成功。P3 [运行 49140021982](https://github.com/shenjackyuanjie/viacarpet/actions/runs/49140021982) 对应提交 `023556d`，已下载并检查 artifact ZIP 摘要、内附 SHA-256 和本地 JAR 的逐字节一致性。JAR SHA-256：`649901f55dddac0c1c8c8d5a5cfc81b8b6409ab56cbc06f2fab22189c91a7446`。其他提交以各自的 .sha256 为准。
- P4 许可证变更前的历史调试 JAR（配置模板注释更新后）的本地构建 SHA-256：`ed5b68ac04b878a6716425b857f11e116be0447e6b0a0df143576d281336058f`。
- 当前 JAR 仅含插件 class、清单、velocity-plugin.json、默认 config.toml，以及 `META-INF/LICENSE` 和 `META-INF/COPYING`（LGPL 第 3 版及其所引用的 GPL 第 3 版正文）。无 Minecraft、Velocity、ViaVersion 或测试依赖。版本号和文件名不代表已发布 Tag。

### 自动化测试

| JUnit 套件 | 通过 | 主要覆盖 |
|---|---:|---|
| BridgeConfigTest | 4 | 默认不选后端、禁用、多模式与非法配置 |
| GreetingTest | 5 | 四个固定向量、UTF-8/MUTF-8、补充平面、边界、截断和非法类型 |
| RulesCodecTest | 6 | 独立 DATA 向量、Adventure NBT 交叉检查、全部标准类型、恶意长度与深度、1800 项 |
| CarpetBridgeTest | 9 | 真实事件类与模拟端点、已有阻止、重复握手、重连、同名切服、多人隔离、发送失败、命令过滤 |
| 合计 | **24** | 无失败、错误或跳过 |

Adventure NBT 默认测试读取器对大包触发约 128 KiB 限额；交叉验证显式使用 2 MiB。插件本身不依赖 Adventure 读取器，使用有长度、深度和资源预算的扫描器。大包测试既验证条数，也验证独立解析所得的完整规则树。

### 真实代理回环：10/10

| 模式 | 模拟协议 | 连接数 | 在线路上验证 |
|---|---|---:|---|
| BLOCK | 754 | 2 | 原始 HI、HELLO、DATA 字节不变 |
| BLOCK | 777 | 2 | 双向 Carpet 均未穿透，其他通道仍通 |
| TRANSLATE | 754 | 3 | 原样透传；另有不回 HELLO 的连接 |
| TRANSLATE | 777 | 3 | 先 JoinGame 再 HI、真实返回 HELLO 的转换、Rules、命令阻止；另有不回 HELLO 的连接 |

- P0 探针在两种协议上都观察到双向 PluginMessageEvent，协议号分别为 754、777。直接透传对照中 Via 未改动四个握手样本字节。每个模式覆盖两种写入：JoinGame 与 HI 同一次 socket 写入，或分开发送；TCP 分段不作假设。
- P0 观察到 777 相邻写入时 current 与源连接不一致，模拟客户端在 JoinGame 之前已读到原始 HI。修正后日志显示 `deferred until ServerPostConnect`，随后线路上先读 JoinGame，再读一份 nameless HI。客户端返回的 Version=x 在后端为 `a4 03 01 78`，没有重复投递。此处 x 是测试输入，不是插件伪造的版本。
- 大包由模拟后端独立生成。777 转换路径初始 1800 项输出 264,179 B（含 x、x2、x22），增量 1 项 53 B，均过滤 TickRate，按完整字节断言。还验证了无 HELLO 不代答、双向非 Carpet 通道标记和现代 clientCommand 阻断。不同通道间可能重排，探针间留有短间隔，不能当作任意负载下的延时保证。
- 合成端点未运行客户端 Mod，不会重现其内部 NBT 异常界面。结果说明测试路径上旧 HI 不再直接进入 777 端，**不能**证明真实玩家已入服、规则已实际应用，或所有切服路径都安全。

## 复现

先按[构建说明](deployment.md)构建。JUnit 不需要运行服务器。可另选 Python 3.11+、Node.js 和 JDK 25，在工程外准备空的 fixture 目录。不要使用实际代理目录。脚本核对下列三个 JAR 与 JoinGame 样本的 [SHA-256](../tools/loopback.py)，不会下载依赖，也不接受生产目录作为工作目录。上游 SNAPSHOT 被清理时请保留已有样本，不可把其他版本当成原构建。

- [velocity.jar](https://fill-data.papermc.io/v1/objects/85be73b90f295acd8d5d45a00ad10bac791d4b72b7554172612a89565ebaaa8f/velocity-4.3.0-44.jar)
- [viaversion.jar](https://repo.viaversion.com/com/viaversion/viaversion/5.12.2-SNAPSHOT/viaversion-5.12.2-20261027.145713-12.jar)
- [viabackwards.jar](https://repo.viaversion.com/com/viaversion/viabackwards/5.12.2-SNAPSHOT/viabackwards-5.12.2-20261027.152513-13.jar)

按上面的链接名称保存文件。在 fixture 内用 PrismarineJS 生成 754 JoinGame 包（不含帧长）：

```sh
npm install --ignore-scripts --no-audit --no-fund minecraft-protocol@1.68.0 minecraft-data@3.120.0
node -e "const s=require('minecraft-protocol').createSerializer({state:'play',isServer:true,version:'1.16.5'});require('fs').writeFileSync('joinGame.bin',s.createPacketBuffer({name:'login',params:require('minecraft-data')('1.16.5').loginPacket}))"
```

回到项目根目录运行：

```sh
python3 tools/loopback.py /path/to/fixture build/libs/ViaCarpet-0.1.0.jar
```

脚本在新临时目录内使用回环端口 28401、28402，不启用压缩，不连接真实服务器。应打印 10 行 PASS。GitHub Actions 负责构建和 JUnit，回环是另行执行的验证，不依赖 CI 在线下载易过期的快照。

## 真实环境人工验收清单（全部待测）

在隔离副本使用实际 Fabric Loader 0.19.5、1.16.5 + Carpet 1.4.44、26.3 + Carpet 26.3+v260915，先最小组合，再加完整 Mod 与代理插件。记录每个构建哈希和控制台相关行，避免泄露玩家信息。

- [ ] 1.16.5 有、无 Carpet 均可加入；原生命令、规则、其他 Mod 频道与未安装插件时一致。
- [ ] 26.3 + Carpet 在 BLOCK 下加入，不再出现 Invalid tag id: 69；后端不收到跨版本 HELLO。
- [ ] 切换到 TRANSLATE 后重新加入；后端记录真实新版版本，客户端识别 1.4.44，不仅只看代理日志。
- [ ] 对照客户端已识别的规则初值，在测试服由有权限的管理员修改一条可逆规则，确认增量生效后还原。检查扩展缺失不崩溃、同名不同管理器不合并。
- [ ] 26.3 不装 Carpet 正常加入，后端不应出现该玩家的 Carpet 握手记录。
- [ ] 26.3 重连、新旧客户端并发、同名后端重连、跨后端切换和连接失败返回原服；不串包、不因解码断开，并检查客户端是否残留旧规则。
- [ ] 完整模组组合下复核非目标后端、第三方频道、认证、白名单、权限与正常玩法；在实际生产环境做任何操作前另行获准。

上述门槛未通过前不创建正式 v0.1.0 Tag 或 Release。
