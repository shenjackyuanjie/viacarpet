# 本地调试、部署及回滚

## 构建

代理和构建机使用 JDK 25。已检查目标 Velocity build 44 的代理与 API 的 class major 为 69。Fabric 后端不需要为了本插件更换 Java。先检查 `java -version` 和 `JAVA_HOME`；通过 Gradle Wrapper 9.2.1 构建：

```sh
./gradlew clean build
# Windows PowerShell: .\gradlew.bat clean build
```

交付文件只有 `build/libs/ViaCarpet-0.1.0.jar`。Velocity API 4.3.0 为 compileOnly；使用宿主提供的 toml4j、Guice、SLF4J。Adventure NBT 5.2.0 仅用于独立测试。无需 Shadow、Via API 或其他插件依赖。JUnit HTML 报告在 `build/reports/tests/test/index.html`。

GitHub Actions 在 main push、PR 及手动触发时构建。下载成功运行中的 `ViaCarpet-<完整提交哈希>`，解压，在同一目录运行 `sha256sum -c ViaCarpet-0.1.0.jar.sha256`。PowerShell 可用 `Get-FileHash .\ViaCarpet-0.1.0.jar -Algorithm SHA256` 与同名 .sha256 文本比较。勿把 Actions ZIP、校验文件或 junit 报告放进 plugins。

## 分阶段测试

1. 只在隔离副本测试。备份代理配置及原插件列表，确认代理 JVM、两个 Via 插件的确切版本、目标后端注册名。名称来自 Velocity 的 `[servers]` 键，不是地址、MOTD 或推测的服务器名。不要为了调试改变现有认证、白名单、转发模式、密钥或玩家权限。
2. 停止**测试代理**，将 JAR 放进其 `plugins/`，不要留多个版本。预先复制 [config.toml](../src/main/resources/config.toml) 到 `plugins/viacarpet/config.toml`，或者先启动一次生成默认文件。默认没有目标，不能阻止跨版本断线。
3. 在同一个文件里增加下方表格，替换 example；允许 ASCII 字母、数字、下划线和连字符，按大小写不敏感匹配。多后端各自一个表。只保留一个 general 表。

```toml
[general]
enabled = true
debug = true

[backends.example]
mode = "block"
```

4. 启动代理。应看到 `native=754 modern=777` 和正确后端对应的 BLOCK。若出现 `Unknown backend name`、`ViaCarpet disabled`、空后端表或插件未加载，**先修配置，暂不要用新版 Carpet 连接**。配置错误会禁用插件，而不是对所有后端盲目封锁。
5. 用 26.3 + Carpet 测试能否进入，检查 `BLOCK S2C protocol=777`；用 1.16.5 + Carpet 做原生对照。通过后改为 `mode = "translate"` 并重启。应依次出现 `S2C HI`、`C2S HELLO`、`S2C DATA rules=...`、`S2C Rules`。提前的 HI 可先显示 `deferred until ServerPostConnect`。若无 HELLO，不要强行伪造；检查客户端是否安装目标版本、Via 是否识别 777、早到 HI 是否随后发出及其他插件事件处理。
6. 在两端核对真实版本、初始和增量值，完成[人工验收清单](test-report.md)。排障完毕关闭 debug 并重启；无热重载。日志只需分享相关行，请先移除地址和身份信息。

## 回滚

转换有问题：将故障后端改回 block 并重启。插件本身有问题：停代理、移除 JAR、重启。无需更改后端 Mod、存档或客户端；彻底移除或 passthrough 将恢复原有跨版本风险。生产文件替换和重启应另行获准。
