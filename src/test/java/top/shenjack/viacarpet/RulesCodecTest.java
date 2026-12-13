package top.shenjack.viacarpet;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import net.kyori.adventure.nbt.BinaryTagIO;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static top.shenjack.viacarpet.GreetingTest.hex;

class RulesCodecTest {
    // Independent vectors: nonempty root name "r", TickRate float, one rule x.
    static final byte[] LEGACY = hex("01 0a 000172 05 0008 5469636b52617465 41a00000 "
            + "0a000552756c6573 0a000178 0800074d616e6167657200016d 08000452756c65000178 "
            + "08000556616c7565000131 000000");
    static final byte[] MODERN = hex("0a0a000552756c65730a0001780800074d616e6167657200016d"
            + "08000452756c6500017808000556616c7565000131000000");

    @Test void independentWireVectors() throws IOException {
        var data = RulesCodec.translate(LEGACY);
        assertEquals(1, data.rules());
        assertEquals(1, data.filtered());
        assertArrayEquals(MODERN, data.payload());
    }

    static byte[] legacy(CompoundBinaryTag rules) throws IOException {
        var root = CompoundBinaryTag.builder().put("Rules", rules)
                .putFloat("TickRate", 20).putString("scShapes", "ignore")
                .putString("clientCommand", "ignore").putLong("extra", 2).build();
        var out = new ByteArrayOutputStream();
        out.write(1);
        BinaryTagIO.writer().write(root, out);
        return out.toByteArray();
    }

    static CompoundBinaryTag entry(String manager, String value) {
        return CompoundBinaryTag.builder().putString("Manager", manager)
                .putString("Rule", "x").putString("Value", value).build();
    }

    static CompoundBinaryTag decode(byte[] modern) throws IOException {
        return BinaryTagIO.reader(2L << 20).readNameless(new ByteArrayInputStream(modern));
    }

    @Test void preservePhysicalCollisionKeysWithDifferentManagers() throws IOException {
        var rules = CompoundBinaryTag.builder().put("x", entry("carpet", "1"))
                .put("x2", entry("ext", "2")).put("x22", entry("扩展", "🚀\0")).build();
        var data = RulesCodec.translate(legacy(rules));
        assertEquals(3, data.rules());
        assertEquals(4, data.filtered());
        assertEquals(CompoundBinaryTag.builder().put("Rules", rules).build(), decode(data.payload()));
    }

    @Test void preserveEveryNestedWireType() throws IOException {
        String extras = "0a00017a 01000161ff 020001620002 0300016300000003 "
                + "040001640000000000000004 050001653f800000 060001663ff0000000000000 "
                + "07000167000000020102 0900016803000000020000000100000002 "
                + "0b0001690000000100000001 0c00016a000000010000000000000001 00";
        String prefix = "0a000552756c65730a0001780800074d616e6167657200016d"
                + "08000452756c6500017808000556616c7565000131";
        byte[] data = hex("010a0000" + prefix + extras + "000000");
        byte[] modern = RulesCodec.translate(data).payload();
        assertArrayEquals(hex("0a" + prefix + extras + "000000"), modern);
        var root = BinaryTagIO.reader().read(new ByteArrayInputStream(data, 1, data.length - 1));
        assertEquals(root, decode(modern));
    }

    @Test void largeInitialThenIncrementalUpdate() throws IOException {
        var initial = CompoundBinaryTag.builder();
        for (int i = 0; i < 1800; i++) initial.put("key" + i, entry("m" + i, "v".repeat(96)));
        byte[] data = legacy(initial.build());
        assertTrue(data.length > 200_000);
        assertEquals(1800, RulesCodec.translate(data).rules());
        assertEquals(1, RulesCodec.translate(LEGACY).rules());
    }

    @Test void filteredOrEmptyDataProducesNoMessage() throws IOException {
        assertNull(RulesCodec.translate(hex("010a0000 0100017801 00")).payload());
        assertNull(RulesCodec.translate(legacy(CompoundBinaryTag.empty())).payload());
    }

    @Test void malformedOrExcessiveNbtIsRejected() {
        for (String body : new String[]{"0d", "0a0000 0d00016100", "0a00000100017801010001780200",
                "0a000003000552756c65730000000100", "0a00000a000552756c65730a000178000000",
                "0a000007000178ffffffff00", "0a00000b0001787fffffff00", "0a000009000178000000000100",
                "0a0000090001780d0000000000", "0a000008000178ffff00", "0a00000800017800010000",
                "0a0000" + "0a000178".repeat(32) + "00".repeat(33),
                "0a0000090001780100020000" + "00".repeat(131073)}) {
            assertThrows(IOException.class, () -> RulesCodec.translate(hex("01"+body)));
        }
        assertThrows(IOException.class, () -> RulesCodec.translate(new byte[1_048_577]));
        for (int i = 0; i < LEGACY.length; i++) {
            byte[] cut = Arrays.copyOf(LEGACY, i);
            assertThrows(IOException.class, () -> RulesCodec.translate(cut));
        }
        assertThrows(IOException.class, () -> RulesCodec.translate(Arrays.copyOf(LEGACY, LEGACY.length+1)));
        var wrong = CompoundBinaryTag.builder().putString("Rule","x").putInt("Manager",1)
                .putString("Value","true").build();
        assertThrows(IOException.class, () -> RulesCodec.translate(
                legacy(CompoundBinaryTag.builder().put("x", wrong).build())));
    }
}
