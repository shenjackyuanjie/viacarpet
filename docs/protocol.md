# 协议与转发约束

## 上游依据

- [Carpet 1.4.44 的网络代码](https://github.com/gnembon/fabric-carpet/tree/1.4.44/src/main/java/carpet/network)与[玩家加入注入点](https://github.com/gnembon/fabric-carpet/blob/1.4.44/src/main/java/carpet/mixins/PlayerManager_coreMixin.java)：在玩家连接流程返回时触发登录处理。服务端主动发 HI，收到 HELLO 后发 DATA。旧版 `DataBuilder.withRule` 会对冲突的外层键连续追加 `2`。
- [Carpet v26.3 的网络代码](https://github.com/gnembon/fabric-carpet/tree/v26.3/src/main/java/carpet/network)：`CarpetClient.CarpetPayload` 读写网络 NBT；`ClientNetworkHandler` 按字符串键分派。旧版的数字消息头不能直接送到现代客户端。
- [Velocity build 44 的连接处理代码](https://github.com/PaperMC/Velocity/tree/4d93ece85bb38b80d82aaf5b03bb33c1355bd6b4/proxy/src/main/java/com/velocitypowered/proxy/connection)和[插件消息 API](https://docs.papermc.io/velocity/dev/plugin-messaging/)：仅使用公开事件、ChannelRegistrar 与实际消息端点，无内部注入。

## 线格式

均指 `carpet:hello` 内部载荷，不含 Minecraft 包头、通道名及压缩层。版本字符串为 `x` 时：

| 方向 | 输入（十六进制） | 输出（十六进制） |
|---|---|---|
| S → C，HI | `45 01 78` | `0a 08 00 02 36 39 00 01 78 00` |
| C → S，HELLO | `0a 08 00 03 34 32 30 00 01 78 00` | `a4 03 01 78` |

Legacy 是 VarInt 消息 ID 加 VarInt 字节数和标准 UTF-8；Modern 是无名 TAG_Compound，其中仅有 `"69"` 或 `"420"` 的 TAG_String。NBT 文本是大端 u16 字节数加 Java Modified UTF-8，NUL 和补充平面字符有独特编码。版本必须可无损转换，长度 1–64 个 UTF-16 代码单元（对 HI 也采取同一保守限制）。非法、非规范 VarInt、截断、多字段 HELLO、错误类型和尾部垃圾都不透传。

Legacy DATA 是 `01 0a [u16 名长] [根名] [内容] 00`。校验整个未压缩根后，仅复制完整、非空的 `Rules` 子树，在前后补现代的无名根 `0a` 和结束 `00`。每项必须为 Compound，含 String 类型的 `Manager`、`Rule`、`Value`。外层 `x`、`x2`、`x22` 不合并，子树中其他合法类型（含数值、数组、列表和嵌套 Compound）逐字节保留；未使用 JSON，不按逻辑名去重。

舍弃其他顶层字段，包括 TickRate、TickingState、SuperHotState、TickPlayerActiveTimeout、scShape、scShapes、clientCommand。只含不支持字段则不发包；有效混合包仅发送 Rules；结构非法则整包拒绝。现代客户端上行 DATA 全部阻止。规则是否识别、值是否可接受由客户端自身决定，本插件不模拟客户端应用规则。

## 状态、边界与失败

- 先判断通道、已有决定、实际源和目标、后端配置及客户端原始协议。754 和透传路径不解析数据。仅在屏蔽或转换路径先标记 handled；解析和发送失败都不会放行原包。监听优先级为 Short.MIN_VALUE，不能保证其他相同优先级插件不重新放行。
- 目标是事件实际的 Player / ServerConnection，且连接必须属于该玩家。不使用 RegisteredServer 随机发包。每个在线连接仅保留当前握手状态与至多一份已校验的待发 HI。连接身份按对象而非 UUID、玩家名或后端名判断，玩家间独立同步，断线删除。
- **实测时序**：模拟后端把 JoinGame 与 HI 连续写入时，777 路径可以先触发 HI 事件，而当时 current 还不是源连接。立即重发可能抢在 JoinGame 前；简单丢弃又会丢首握。只暂存这个小 HI，在 ServerPostConnect 确认 PLAY、源连接身份与玩家仍有效后发出。连接不匹配则丢弃。没有无界重试队列。
- HI 发出后才接收一次对应的真实 HELLO，成功提交给后端后才接受同一连接的 DATA，重复握手不重发。API 返回 true 代表接受发送请求，不代表远端已应用。HELLO 不是认证。断开后端时，非当前连接上的 DATA/HELLO 失效，下一次连接完成时清理旧状态。不保证清空客户端 Mod 内部规则缓存。
- Velocity 的客户端和后端 Play 处理器对已注册通道产生事件。TransitionSessionHandler 对部分更早的自定义消息可直接转发，公开 API 不覆盖所有非标准时序；本测试覆盖 JoinGame 后或紧邻的 HI，不声称覆盖任意提前发包的 fork。不同通道之间不承诺全局顺序。
- 转换路径上行只接受严格 HELLO（上限 202 B，比旧版 32,767 B 上限小）；下行 DATA 输入和输出最多 1 MiB。最多 32 层，按节点、文本和容器估算 2 MiB 解码预算，这是插件的保守策略，不等于精确堆占用。列表和数组先核查数量与剩余长度，不用声明的长度分配容器。拒绝重复键、未配对代理项、非法 MUTF-8。异常警告全局限频 10 秒，不记录玩家地址、规则值或消息原文。
