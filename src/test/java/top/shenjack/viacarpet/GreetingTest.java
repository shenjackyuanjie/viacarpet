package top.shenjack.viacarpet;

import java.io.IOException;
import java.util.Arrays;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GreetingTest {
    static byte[] hex(String text) {
        return HexFormat.of().parseHex(text.replace(" ", ""));
    }

    @Test void goldenHiAndHello() throws IOException {
        vectors(Greeting.HI, "x", "450178", "0a080002363900017800");
        vectors(Greeting.HELLO, "x", "a4030178", "0a08000334323000017800");
    }

    @Test void legacyUtf8VsJavaModifiedUtf8() throws IOException {
        vectors(Greeting.HI, "雪🚀\0", "45 08 e99baa f09f9a80 00",
                "0a0800023639 000b e99baa eda0bd edba80 c080 00");
    }

    private void vectors(Greeting kind, String value, String legacy, String modern) throws IOException {
        assertEquals(value, kind.readLegacy(hex(legacy)));
        assertEquals(value, kind.readModern(hex(modern)));
        assertArrayEquals(hex(legacy), kind.legacy(value));
        assertArrayEquals(hex(modern), kind.modern(value));
    }

    @Test void limitsUseUtf16CodeUnits() throws IOException {
        for (var kind : Greeting.values()) {
            for (var s : new String[]{"x".repeat(64), "雪".repeat(64), "🚀".repeat(32)}) {
                assertEquals(s, kind.readLegacy(kind.legacy(s)));
                assertEquals(s, kind.readModern(kind.modern(s)));
                assertThrows(IOException.class, () -> kind.legacy(s + "x"));
                assertThrows(IOException.class, () -> kind.modern(s + "x"));
            }
        }
    }

    @Test void rejectsBadIdsLengthsUtfAndTrailingBytes() {
        for (String bad : new String[]{"", "c5000178", "ffffffff180178", "45808080808000", "45ff",
                "45810078", "450278", "45017800", "450180", "4502c080", "4500", "4541"+"61".repeat(65)}) {
            assertThrows(IOException.class, () -> Greeting.HI.readLegacy(hex(bad)), bad);
        }
        for (String bad : new String[]{"0d00", "0a080002363900017800", "0a0100033432300100",
                "0a08000334323000010000", "0a0800033432300003eda08000", "0a0800033432300001780000",
                "0a0800033432300001780800017800017800", "0a0800033432300041"+"61".repeat(65)+"00"}) {
            assertThrows(IOException.class, () -> Greeting.HELLO.readModern(hex(bad)), bad);
        }
    }

    @Test void noTruncatedHandshakeIsAccepted() throws IOException {
        for (var kind : Greeting.values()) {
            var src = kind.modern("26.3");
            for (int i = 0; i < src.length; i++) {
                byte[] truncated = Arrays.copyOf(src, i);
                assertThrows(IOException.class, () -> kind.readModern(truncated));
            }
        }
    }
}

