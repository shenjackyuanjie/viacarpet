package top.shenjack.viacarpet;

import com.velocitypowered.api.network.ProtocolState;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.ChannelMessageSink;
import java.io.IOException;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;

final class CarpetBridge {
    private final Map<Player, Session> players = new IdentityHashMap<>();
    private final AtomicLong lastWarning = new AtomicLong(System.nanoTime() - TimeUnit.MINUTES.toNanos(1));
    private final Logger logger;
    private final boolean debug;

    CarpetBridge(Logger logger, boolean debug) {
        this.logger = logger;
        this.debug = debug;
    }

    void handle(Player player, ServerConnection server, boolean fromClient, byte[] payload) {
        if (server.getPlayer() != player) return;
        Session session;
        synchronized (players) {
            if (!player.isActive()) return;
            session = players.computeIfAbsent(player, Session::new);
        }
        try {
            session.handle(server, fromClient, payload);
        } catch (IOException invalid) {
            warn("Invalid payload dropped");
        } catch (RuntimeException failure) {
            warn("Translation failed; original message suppressed");
        }
    }

    void connected(Player player) {
        Session session;
        synchronized (players) {
            session = players.get(player);
        }
        if (session != null) session.connected();
    }

    void disconnect(Player player) {
        synchronized (players) {
            players.remove(player);
        }
    }

    private void warn(String reason) {
        long now = System.nanoTime();
        long previous = lastWarning.get();
        if (now - previous >= TimeUnit.SECONDS.toNanos(10) && lastWarning.compareAndSet(previous, now)) {
            logger.warn("ViaCarpet: {}", reason);
        }
    }

    private final class Session {
        final Player player;
        ServerConnection greeted;
        boolean active;
        ServerConnection pending;
        byte[] pendingHi;

        Session(Player player) {
            this.player = player;
        }

        synchronized void handle(ServerConnection server, boolean fromClient, byte[] data) throws IOException {
            if (!player.isActive()) return;
            if (fromClient) {
                if (greeted != server || active || !current(server)) return;
                byte[] hello = Greeting.HELLO.legacy(Greeting.HELLO.readModern(data));
                active = send(server, hello, "C2S HELLO");
                return;
            }
            if (data.length == 0) return;
            if (data[0] == 1 && active && greeted == server && current(server)) {
                var result = RulesCodec.translate(data);
                if (debug) logger.info("S2C DATA rules={} filtered={}", result.rules(), result.filtered());
                if (result.payload() != null && current(server)) send(player, result.payload(), "S2C Rules");
                return;
            }
            if (data[0] == 69 && server != greeted && server != pending) {
                byte[] hi = Greeting.HI.modern(Greeting.HI.readLegacy(data));
                if (current(server)) {
                    greet(server, hi);
                } else {
                    // With ViaVersion the event can precede JoinGame on the client's wire.
                    // Keep only one validated greeting, never forward it to a different connection.
                    pending = server;
                    pendingHi = hi;
                    if (debug) logger.info("S2C HI deferred until ServerPostConnect");
                }
            }
        }

        synchronized void connected() {
            var server = player.getCurrentServer().orElse(null);
            if (server != greeted) {
                greeted = null;
                active = false;
            }
            if (pending != null) {
                if (pending == server && current(server)) greet(server, pendingHi);
                else warn("Stale or unready backend; discarded pending HI");
                pending = null;
                pendingHi = null;
            }
        }

        private void greet(ServerConnection server, byte[] hi) {
            active = false;
            greeted = send(player, hi, "S2C HI") ? server : null;
        }

        private boolean current(ServerConnection server) {
            return player.isActive() && player.getProtocolState() == ProtocolState.PLAY
                    && player.getCurrentServer().orElse(null) == server;
        }
    }

    private boolean send(ChannelMessageSink target, byte[] payload, String kind) {
        try {
            if (target.sendPluginMessage(ViaCarpet.CHANNEL, payload)) {
                if (debug) logger.info("{} protocol=777 bytes={}", kind, payload.length);
                return true;
            }
        } catch (RuntimeException failure) {
            // The peer may have gone away between the connection check and the write.
        }
        warn("Send rejected; original message suppressed");
        return false;
    }
}

