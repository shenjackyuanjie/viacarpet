# ViaCarpet

[English](readme_en.md) · [构建与部署](docs/deployment.md) · [协议说明](docs/protocol.md) · [实测及待验收清单](docs/test-report.md)

ViaCarpet 只在 Velocity 上处理 `carpet:hello`。目标是让 Minecraft 26.3 + Carpet 客户端，经过 ViaVersion 连入 Minecraft 1.16.5 + Fabric Carpet 1.4.44 后端，避免将旧版 HI 的 `0x45` 当成 NBT 标签，触发 `Invalid tag id: 69`。

**当前是调试构建，不是已验收的正式版。** 真实 Velocity 4.3.0 Build 44、ViaVersion / ViaBackwards 5.12.2-SNAPSHOT 与本插件已完成隔离回环，使用的是协议模拟端。真实 Minecraft、Fabric、Carpet、完整模组组合和实际切服仍待验证。

## 使用

1. 从 [Actions](https://github.com/shenjackyuanjie/viacarpet/actions/workflows/build.yml) 最新成功的 main 构建下载 `ViaCarpet-<commit>`，解压并核对 SHA-256。也可用 **JDK 25** 运行 `./gradlew clean build`（Windows：`.\gradlew.bat clean build`）。
2. 将 `build/libs/ViaCarpet-0.1.0.jar` 或解压出的同名文件放入**测试代理**的 `plugins/`。不要装在 Fabric 后端或客户端。
3. 编辑 `plugins/viacarpet/config.toml`（首次启动生成，也可预先复制[默认配置](src/main/resources/config.toml)）。**默认不选择任何后端**，请替换示例名称。改配置需重启代理。

```toml
[general]
enabled = true
debug = false

[backends.example]
mode = "block"
```

先验证 `block` 能入服，再改为 `translate` 验证双向握手和规则。每个旧版后端可单独配置一个表。

| 模式 | 协议 754 | 协议 777 | 其他协议 |
|---|---|---|---|
| 未配置、禁用、`passthrough` | 透传 | 透传 | 透传 |
| `block` | 透传 | 双向屏蔽 | 双向屏蔽 |
| `translate` | 透传 | HI、HELLO、初始及增量 Rules | 双向屏蔽 |

## 边界与回滚

- 不伪造握手，不改认证、玩家信息转发、白名单或权限。无 Carpet 客户端不回 HELLO 时不会替它应答。
- 跨版本只允许客户端 HELLO；过滤客户端命令、形状、Tick 控制和其他未支持数据。保留规则外层键及同名扩展规则；未知规则是否应用由客户端决定。
- 不承诺任意 Carpet fork、其他协议版本或切服时清空客户端旧规则。其他插件如重写事件决定可能影响结果。
- 异常先改回 `block` 并重启。移除 JAR 并重启可完全回滚，但原有跨版本断线风险也会恢复。

原创代码采用 [LGPL-3.0-only](LICENSE)，即仅限 GNU LGPL 第 3 版。[COPYING](COPYING) 附有 LGPL 所引用的 GPL 第 3 版正文，不代表本项目改用 GPL。Gradle Wrapper 由 Gradle 9.2.1 生成，适用 [Apache-2.0](gradle/wrapper/LICENSE.txt)。
