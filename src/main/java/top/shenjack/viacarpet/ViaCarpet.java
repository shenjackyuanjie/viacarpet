package top.shenjack.viacarpet;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import java.io.IOException;
import java.nio.file.Path;
import org.slf4j.Logger;

public final class ViaCarpet {
    static final MinecraftChannelIdentifier CHANNEL = MinecraftChannelIdentifier.from("carpet:hello");
    private final ProxyServer proxy;
    private final Logger logger;
    private final Path directory;
    private BridgeConfig config;
    private CarpetBridge bridge;

    @Inject
    public ViaCarpet(ProxyServer proxy, Logger logger, @DataDirectory Path directory) {
        this.proxy = proxy;
        this.logger = logger;
        this.directory = directory;
    }

    @Subscribe
    public void initialize(ProxyInitializeEvent event) {
        try {
            config = BridgeConfig.load(directory);
        } catch (IOException | IllegalArgumentException invalid) {
            logger.error("ViaCarpet disabled: check config.toml ({})",
                    invalid instanceof IOException ? "file access failed" : invalid.getMessage());
            return;
        }
        logger.info("ViaCarpet {} enabled={} native=754 modern=777 backends={}",
                getClass().getPackage().getImplementationVersion(), config.enabled(), config.backends());
        if (!config.enabled()) return;
        config.backends().keySet().forEach(name -> {
            if (proxy.getServer(name).isEmpty()) logger.warn("Unknown backend name: {}", name);
        });
        bridge = new CarpetBridge(logger, config.debug());
        proxy.getChannelRegistrar().register(CHANNEL);
    }

    @Subscribe(async = false, priority = Short.MIN_VALUE)
    public void message(PluginMessageEvent event) {
        if (config == null || !CHANNEL.equals(event.getIdentifier()) || !event.getResult().isAllowed()) return;
        if (event.getSource() instanceof ServerConnection server && event.getTarget() instanceof Player player) {
            route(event, player, server, false);
        } else if (event.getSource() instanceof Player player && event.getTarget() instanceof ServerConnection server) {
            route(event, player, server, true);
        }
    }

    private void route(PluginMessageEvent event, Player player, ServerConnection server, boolean fromClient) {
        int protocol = player.getProtocolVersion().getProtocol();
        var mode = config.mode(server.getServerInfo().getName(), protocol);
        if (mode == BridgeConfig.Mode.PASSTHROUGH) return;

        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (mode == BridgeConfig.Mode.TRANSLATE) {
            bridge.handle(player, server, fromClient, event.getData());
        } else if (config.debug()) {
            logger.info("BLOCK {} protocol={}", fromClient ? "C2S" : "S2C", protocol);
        }
    }

    @Subscribe(async = false)
    public void connected(ServerPostConnectEvent event) {
        if (bridge != null) bridge.connected(event.getPlayer());
    }

    @Subscribe(async = false)
    public void disconnect(DisconnectEvent event) {
        if (bridge != null) bridge.disconnect(event.getPlayer());
    }
}
