package top.shenjack.viacarpet;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import static top.shenjack.viacarpet.Greeting.check;

/** Bounded network-NBT scan. Copying the validated subtree preserves its exact typed representation. */
final class RulesCodec {
    private static final int MAX_PAYLOAD = 1 << 20;
    private static final int MAX_DEPTH = 32;
    private static final Set<String> REQUIRED = Set.of("Manager", "Rule", "Value");
    private enum Scope { ROOT, RULES, ENTRY, OTHER }

    record Result(byte[] payload, int rules, int filtered) {}

    private final byte[] bytes;
    private final DataInputStream in;
    private int budget = 2 << 20;
    private int start, end, rules, filtered;

    private RulesCodec(byte[] bytes) {
        this.bytes = bytes;
        in = new DataInputStream(new ByteArrayInputStream(bytes));
    }

    static Result translate(byte[] legacy) throws IOException {
        check(legacy.length <= MAX_PAYLOAD);
        return new RulesCodec(legacy).scan();
    }

    private Result scan() throws IOException {
        check(Greeting.readVarInt(in) == 1 && in.readUnsignedByte() == 10);
        string(); // Legacy compound has a root name, possibly empty.
        compound(1, Scope.ROOT);
        check(in.available() == 0);
        if (rules == 0) return new Result(null, 0, filtered);
        int length = end - start;
        check(length + 2 <= MAX_PAYLOAD);
        byte[] modern = new byte[length + 2];
        modern[0] = 10;
        System.arraycopy(bytes, start, modern, 1, length);
        // The final zero is TAG_End of the new nameless root.
        return new Result(modern, rules, filtered);
    }

    private void compound(int depth, Scope scope) throws IOException {
        check(depth <= MAX_DEPTH);
        charge(48);
        var keys = new HashSet<String>();
        while (true) {
            int position = bytes.length - in.available();
            int tag = in.readUnsignedByte();
            if (tag == 0) break;
            check(tag <= 12);
            String key = string();
            charge(64L + 2L * key.length());
            check(keys.add(key));

            if (scope == Scope.ROOT && key.equals("Rules")) {
                check(tag == 10);
                start = position;
                compound(depth + 1, Scope.RULES);
                end = bytes.length - in.available();
            } else if (scope == Scope.RULES) {
                check(tag == 10);
                compound(depth + 1, Scope.ENTRY);
                rules++;
            } else {
                if (scope == Scope.ROOT) filtered++;
                if (scope == Scope.ENTRY && REQUIRED.contains(key)) check(tag == 8);
                value(tag, depth + 1);
            }
        }
        if (scope == Scope.ENTRY) check(keys.containsAll(REQUIRED));
    }

    private void value(int tag, int depth) throws IOException {
        check(depth <= MAX_DEPTH);
        switch (tag) {
            case 1, 2, 3, 4, 5, 6 -> {
                charge(16);
                in.skipNBytes(switch (tag) {
                    case 1 -> 1;
                    case 2 -> 2;
                    case 3, 5 -> 4;
                    default -> 8;
                });
            }
            case 7, 11, 12 -> {
                int count = in.readInt();
                long length = (long) count * (tag == 7 ? 1 : tag == 11 ? 4 : 8);
                check(count >= 0 && length <= in.available());
                charge(24 + length);
                in.skipNBytes(length);
            }
            case 8 -> charge(36L + 2L * string().length());
            case 9 -> {
                int type = in.readUnsignedByte();
                int count = in.readInt();
                check(type <= 12 && count >= 0 && count <= in.available() && (type != 0 || count == 0));
                charge(40L + 4L * count);
                for (int i = 0; i < count; i++) value(type, depth + 1);
            }
            case 10 -> compound(depth, Scope.OTHER);
            default -> throw new IOException("Unknown NBT type");
        }
    }

    private String string() throws IOException {
        check(in.available() >= 2);
        int offset = bytes.length - in.available();
        int size = (bytes[offset] & 255) << 8 | (bytes[offset + 1] & 255);
        check(size <= in.available() - 2);
        String value = in.readUTF();
        // Reject overlong forms, raw NUL and lone surrogates before copying the wire bytes.
        for (int i = offset + 2; i < offset + 2 + size; i++) check(bytes[i] != 0);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isSurrogate(c)) {
                check(Character.isHighSurrogate(c) && ++i < value.length()
                        && Character.isLowSurrogate(value.charAt(i)));
                size -= 6;
            } else if (c == 0) {
                size -= 2;
            } else {
                size -= c <= 127 ? 1 : c <= 2047 ? 2 : 3;
            }
        }
        check(size == 0);
        return value;
    }

    // Conservative decoded NBT accounting; never allocate using a claimed list/array length.
    private void charge(long bytes) throws IOException {
        check(bytes <= budget);
        budget -= (int) bytes;
    }
}

