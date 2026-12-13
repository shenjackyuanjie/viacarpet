package top.shenjack.viacarpet;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import org.slf4j.Logger;

public final class ViaCarpet {
    static final MinecraftChannelIdentifier CHANNEL = MinecraftChannelIdentifier.from("carpet:hello");
    private final ProxyServer proxy;
    private final Logger logger;

    @Inject
    public ViaCarpet(ProxyServer proxy, Logger logger) {
        this.proxy = proxy;
        this.logger = logger;
    }

    @Subscribe
    public void initialize(ProxyInitializeEvent event) {
        proxy.getChannelRegistrar().register(CHANNEL);
        logger.info("ViaCarpet isolated probe: {}", CHANNEL);
    }

    @Subscribe(async = false, priority = Short.MIN_VALUE)
    public void message(PluginMessageEvent event) {
        if (!CHANNEL.equals(event.getIdentifier()) || !event.getResult().isAllowed()) return;
        boolean inbound = event.getSource() instanceof Player;
        if ((inbound ? event.getSource() : event.getTarget()) instanceof Player player
                && (inbound ? event.getTarget() : event.getSource()) instanceof ServerConnection server) {
            logger.info("probe {} protocol={} state={} current={} bytes={}", inbound ? "C2S" : "S2C",
                    player.getProtocolVersion().getProtocol(), player.getProtocolState(),
                    player.getCurrentServer().orElse(null) == server, event.getData().length);
        }
    }
}
