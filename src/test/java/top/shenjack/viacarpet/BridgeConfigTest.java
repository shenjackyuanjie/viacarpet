package top.shenjack.viacarpet;

import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static top.shenjack.viacarpet.BridgeConfig.Mode.*;

class BridgeConfigTest {
    @Test void defaultsSelectNothing(@TempDir Path dir) throws IOException {
        var config = BridgeConfig.load(dir);
        assertTrue(config.backends().isEmpty());
        assertEquals(PASSTHROUGH, config.mode("example", 777));
    }

    @Test void explicitModesOnly() {
        var config = BridgeConfig.parse("""
                [backends.one]
                mode = "block"
                [backends.two]
                mode = "translate"
                [backends.three]
                mode = "PASSTHROUGH"
                """);
        assertEquals(PASSTHROUGH, config.mode("one", 754));
        assertEquals(PASSTHROUGH, config.mode("two", 754));
        assertEquals(BLOCK, config.mode("ONE", 777));
        assertEquals(TRANSLATE, config.mode("two", 777));
        assertEquals(BLOCK, config.mode("two", 776));
        assertEquals(PASSTHROUGH, config.mode("three", 776));
        assertEquals(PASSTHROUGH, config.mode("other", 777));
    }

    @Test void disabledPreservesAllTraffic() {
        var config = BridgeConfig.parse("[general]\nenabled=false\n[backends.a]\nmode='block'");
        assertEquals(PASSTHROUGH, config.mode("a", 777));
    }

    @Test void badConfigurationIsNotPartiallyApplied() {
        for (var value : new String[]{"[general]\nenabled=1", "[backends.a]\nmode='oops'",
                "[backends.a]\nmod='block'", "[unknown]\na=1", "invalid"}) {
            assertThrows(IllegalArgumentException.class, () -> BridgeConfig.parse(value), value);
        }
    }
}
