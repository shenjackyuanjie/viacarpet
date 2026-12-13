# ViaCarpet

[简体中文](README.md) · [Deployment](docs/deployment.md) · [Protocol](docs/protocol.md) · [Test report](docs/test-report.md)

A Velocity plugin for the `carpet:hello` channel. It targets Minecraft 26.3 + Carpet clients on a Minecraft 1.16.5 / Fabric Carpet 1.4.44 backend through ViaVersion. A legacy HI starts with `0x45`, which is not a valid NBT tag on the modern client.

**Debug build, not an accepted release.** Tested on real Velocity 4.3.0 build 44 with both Via plugins at pinned 5.12.2 snapshots, using synthetic 754 and 777 wire peers. Real Minecraft, Fabric, Carpet, the target mod set, and live server switching remain unverified.

## Install on a test proxy

Use JDK 25 and `./gradlew clean build` (Windows: `.\gradlew.bat clean build`), or extract the latest successful main [Actions artifact](https://github.com/shenjackyuanjie/viacarpet/actions/workflows/build.yml) and verify its SHA-256. Copy only `ViaCarpet-0.1.0.jar` from `build/libs/` or the artifact into Velocity's `plugins/`. Nothing goes on the backend or client.

Edit `plugins/viacarpet/config.toml` (generated on first start or copy [the default](src/main/resources/config.toml)). Replace `example` with a registered server name. No backend is selected by default. Use one table per legacy backend, and restart the proxy after changes.

```toml
[general]
enabled = true
debug = false

[backends.example]
mode = "block"
```

1. Test `block` first. Native protocol 754 passes through; other protocols are blocked in both directions on this channel only.
2. Switch to `translate` to bridge real HI/HELLO and initial/incremental Rules for protocol 777. Protocol 754 still passes through; other protocols are blocked.
3. Disabled, unlisted, and `passthrough` backends retain the original forwarding decision. A malformed config disables the plugin; inspect startup logs before connecting.

The bridge never fabricates a HELLO. It preserves physical rule keys across managers, but does not translate client commands, tick control, shapes or arbitrary extension data. No authentication, permissions or forwarding settings are changed. Other listeners can affect message ordering and decisions. Full reset of client-side state across server switches is not guaranteed.

To roll back, use `block` and restart. Removing the JAR and restarting restores the original cross-version incompatibility.

Original code: [LGPL-3.0-only](LICENSE), version 3 only. [COPYING](COPYING) includes the GPL v3 terms incorporated by the LGPL; the project is not licensed under GPL alone. Gradle Wrapper: [Apache-2.0](gradle/wrapper/LICENSE.txt).
