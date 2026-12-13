package top.shenjack.viacarpet;

import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.network.ProtocolState;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.ChannelRegistrar;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.ServerInfo;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import static org.junit.jupiter.api.Assertions.*;
import static top.shenjack.viacarpet.GreetingTest.hex;

class CarpetBridgeTest {
    static final byte[] HI = hex("450178");
    static final byte[] HELLO = hex("0a08000334323000017800");
    ViaCarpet plugin;

    private static <T> T stub(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    @BeforeEach void init(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("config.toml"), """
                [backends.legacy]
                mode = "translate"
                [backends.stop]
                mode = "block"
                [backends.skip]
                mode = "passthrough"
                """);
        ProxyServer proxy = stub(ProxyServer.class, (o, m, a) -> switch (m.getName()) {
            case "getServer" -> Optional.empty();
            case "getChannelRegistrar" -> stub(ChannelRegistrar.class, (r, method, args) -> null);
            default -> throw new AssertionError(m);
        });
        plugin = new ViaCarpet(proxy, LoggerFactory.getLogger("bridge-test"), dir);
        plugin.initialize(new ProxyInitializeEvent());
    }

    final class Link {
        int protocol = 777;
        boolean fail, throwing;
        final List<byte[]> toPlayer = new ArrayList<>();
        final List<byte[]> toServer = new ArrayList<>();
        ServerConnection current;
        final Player player = stub(Player.class, (o, m, args) -> switch (m.getName()) {
            case "getProtocolVersion" -> ProtocolVersion.getProtocolVersion(protocol);
            case "isActive" -> true;
            case "getProtocolState" -> ProtocolState.PLAY;
            case "getCurrentServer" -> Optional.ofNullable(current);
            case "sendPluginMessage" -> send(toPlayer, args);
            default -> throw new AssertionError(m);
        });

        Link() { current = server("legacy"); }

        private boolean send(List<byte[]> sink, Object[] args) {
            if (throwing) throw new IllegalStateException();
            if (fail) return false;
            assertEquals(ViaCarpet.CHANNEL, args[0]);
            sink.add((byte[]) args[1]);
            return true;
        }

        ServerConnection server(String name) {
            ServerInfo info = new ServerInfo(name, new InetSocketAddress("127.0.0.1", 1));
            return stub(ServerConnection.class, (o, m, args) -> switch (m.getName()) {
                case "getServerInfo" -> info;
                case "getPlayer" -> player;
                case "sendPluginMessage" -> send(toServer, args);
                default -> throw new AssertionError(m);
            });
        }

        boolean deliver(ServerConnection server, boolean client, byte[] data) {
            var event = new PluginMessageEvent(client ? player : server, client ? server : player,
                    ViaCarpet.CHANNEL, data);
            plugin.message(event);
            return event.getResult().isAllowed();
        }

        void down(byte[] data) { assertFalse(deliver(current, false, data)); }
        void up(byte[] data) { assertFalse(deliver(current, true, data)); }
        void connected() { plugin.connected(new ServerPostConnectEvent(player, null)); }
        void handshake() { down(HI); up(HELLO); }
    }

    @Test void nativeUntouchedUnsupportedBlockedAndOtherServersIgnored() {
        var link = new Link();
        for (boolean client : new boolean[]{true, false}) {
            for (int protocol : new int[]{754, 776, 777}) {
                link.protocol = protocol;
                assertEquals(protocol == 754, link.deliver(link.server("stop"), client, HI));
                assertEquals(protocol == 754, link.deliver(link.current, client, HI));
                assertTrue(link.deliver(link.server("other"), client, HI));
                assertTrue(link.deliver(link.server("skip"), client, HI));
            }
        }
        assertTrue(link.toServer.isEmpty());
    }

    @Test void unrelatedChannelAndPreviouslyHandledEventsStayUntouched() {
        var link = new Link();
        var other = new PluginMessageEvent(link.current, link.player,
                MinecraftChannelIdentifier.from("other:test"), HI);
        plugin.message(other);
        assertTrue(other.getResult().isAllowed());
        var stopped = new PluginMessageEvent(link.current, link.player, ViaCarpet.CHANNEL, HI);
        stopped.setResult(PluginMessageEvent.ForwardResult.handled());
        plugin.message(stopped);
        assertFalse(stopped.getResult().isAllowed());
        assertTrue(link.toPlayer.isEmpty());
    }

    @Test void validHandshakeExactlyOnceAndIncrementalRules() {
        var link = new Link();
        link.handshake();
        link.handshake();
        assertEquals(1, link.toPlayer.size());
        assertArrayEquals(hex("0a080002363900017800"), link.toPlayer.getFirst());
        assertEquals(1, link.toServer.size());
        assertArrayEquals(hex("a4030178"), link.toServer.getFirst());
        link.down(RulesCodecTest.LEGACY);
        link.down(RulesCodecTest.LEGACY);
        assertEquals(3, link.toPlayer.size());
        assertArrayEquals(RulesCodecTest.MODERN, link.toPlayer.getLast());
    }

    @Test void noHelloNoDataNoClientCommandOrFallback() {
        var link = new Link();
        link.up(HELLO);
        link.down(hex("4580"));
        link.down(HI);
        link.down(RulesCodecTest.LEGACY);
        link.up(hex("0a08000d636c69656e74436f6d6d616e6400017800"));
        link.up(hex("0a080003343230000178010001610100"));
        assertEquals(1, link.toPlayer.size());
        assertTrue(link.toServer.isEmpty());
        link.up(HELLO);
        link.up(hex("0a08000d636c69656e74436f6d6d616e6400017800"));
        link.down(hex("010a0000010001610100"));
        link.down(hex("010a00"));
        assertEquals(1, link.toServer.size());
        assertEquals(1, link.toPlayer.size());
    }

    @Test void largeAndCollidingManagerRulesRoundTrip() throws IOException {
        var link = new Link();
        link.handshake();
        var builder = CompoundBinaryTag.builder()
                .put("x", RulesCodecTest.entry("base", "on"))
                .put("x2", RulesCodecTest.entry("ext", "off"));
        for (int i = 0; i < 1600; i++) builder.put("key" + i, RulesCodecTest.entry("ext"+i, "雪".repeat(30)));
        var rules = builder.build();
        link.down(RulesCodecTest.legacy(rules));
        assertEquals(rules, RulesCodecTest.decode(link.toPlayer.getLast()).getCompound("Rules"));
    }

    @Test void rejectedSendDoesNotAdvanceHandshake() {
        var link = new Link();
        link.fail = true;
        link.down(HI);
        link.fail = false;
        link.up(HELLO);
        assertTrue(link.toServer.isEmpty());
        link.down(HI);
        link.throwing = true;
        link.up(HELLO);
        link.throwing = false;
        link.down(RulesCodecTest.LEGACY);
        assertEquals(1, link.toPlayer.size());
        link.up(HELLO);
        assertEquals(1, link.toServer.size());
    }

    @Test void pendingHiRequiresSameConnectionAndIsFlushedOnce() {
        var link = new Link();
        var next = link.server("legacy");
        link.current = null;
        assertFalse(link.deliver(next, false, HI));
        assertFalse(link.deliver(next, false, HI));
        assertTrue(link.toPlayer.isEmpty());
        link.current = next;
        link.connected();
        link.connected();
        assertEquals(1, link.toPlayer.size());
        link.up(HELLO);
        assertEquals(1, link.toServer.size());
    }

    @Test void switchesIncludingSameBackendNameDoNotRetarget() {
        var link = new Link();
        link.handshake();
        var old = link.current;
        var failed = link.server("legacy");
        assertFalse(link.deliver(failed, false, HI));
        link.current = link.server("legacy");
        link.connected();
        assertFalse(link.deliver(old, false, RulesCodecTest.LEGACY));
        assertFalse(link.deliver(old, true, HELLO));
        link.up(HELLO);
        assertEquals(1, link.toPlayer.size());
        assertEquals(1, link.toServer.size());
        link.handshake();
        assertEquals(2, link.toServer.size());
    }

    @Test void separatePlayersReconnectAndCrossWiredEndpoints() {
        var a = new Link();
        var b = new Link();
        a.handshake();
        b.up(HELLO);
        b.down(RulesCodecTest.LEGACY);
        assertTrue(b.toPlayer.isEmpty());
        assertTrue(b.toServer.isEmpty());
        assertFalse(b.deliver(a.current, false, HI));
        assertTrue(b.toPlayer.isEmpty());
        plugin.disconnect(new DisconnectEvent(a.player, DisconnectEvent.LoginStatus.SUCCESSFUL_LOGIN));
        a.down(RulesCodecTest.LEGACY);
        assertEquals(1, a.toPlayer.size());
        a.handshake();
        b.handshake();
        assertEquals(2, a.toServer.size());
        assertEquals(1, b.toServer.size());
    }
}
