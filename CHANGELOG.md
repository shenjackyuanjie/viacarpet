# 变更记录

## 0.1.0（未发布，供本地联调）

- 在 Velocity 按注册后端名选择透传、屏蔽或转换，协议 754 保持原样。
- 协议 777 与 Legacy 后端之间转换 HI 和 HELLO；在实测的早到 HI 路径等待 ServerPostConnect。
- 支持初始、增量及同名扩展 Rules。校验未压缩的网络 NBT，不转发不支持的字段或现代客户端命令。
- 增加 Gradle Wrapper、JUnit 测试、真实代理回环工具、Actions 构建及校验文件。
- 原创代码许可证改为 LGPL-3.0-only。此提交起，JAR 内附 LGPL 及其所引用的 GPL 第 3 版正文；此前调试产物不变。
- 真实 Minecraft 客户端、Fabric 后端与完整模组环境尚未验收。参见[测试报告](docs/test-report.md)。
