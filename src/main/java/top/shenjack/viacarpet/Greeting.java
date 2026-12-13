package top.shenjack.viacarpet;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

enum Greeting {
    HI(69), HELLO(420);

    private final int id;
    private static final int MAX_CHARS = 64;

    Greeting(int id) {
        this.id = id;
    }

    String readLegacy(byte[] payload) throws IOException {
        check(payload.length <= 4 + 3 * MAX_CHARS);
        var in = new DataInputStream(new ByteArrayInputStream(payload));
        check(readVarInt(in) == id);
        int length = readVarInt(in);
        check(length == in.available());
        String version = StandardCharsets.UTF_8.newDecoder()
                .decode(ByteBuffer.wrap(payload, payload.length - length, length)).toString();
        validate(version);
        return version;
    }

    byte[] legacy(String version) throws IOException {
        validate(version);
        byte[] utf8 = version.getBytes(StandardCharsets.UTF_8);
        var out = new ByteArrayOutputStream();
        writeVarInt(out, id);
        writeVarInt(out, utf8.length);
        out.writeBytes(utf8);
        return out.toByteArray();
    }

    String readModern(byte[] payload) throws IOException {
        // Exact, single-field root only. Never accept client data alongside HELLO.
        check(payload.length <= 10 + 3 * MAX_CHARS);
        var in = new DataInputStream(new ByteArrayInputStream(payload));
        check(in.readUnsignedByte() == 10 && in.readUnsignedByte() == 8);
        check(in.readUTF().equals(Integer.toString(id)));
        String version = in.readUTF();
        check(in.readUnsignedByte() == 0 && in.available() == 0);
        // readUTF accepts some noncanonical encodings, including a literal NUL.
        check(Arrays.equals(payload, modern(version)));
        return version;
    }

    byte[] modern(String version) throws IOException {
        validate(version);
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        out.writeByte(10); // nameless root
        out.writeByte(8);
        out.writeUTF(Integer.toString(id));
        out.writeUTF(version); // Java modified UTF-8, not Minecraft String
        out.writeByte(0);
        return bytes.toByteArray();
    }

    private static void validate(String version) throws IOException {
        check(!version.isEmpty() && version.length() <= MAX_CHARS
                && StandardCharsets.UTF_8.newEncoder().canEncode(version));
    }

    static int readVarInt(DataInputStream in) throws IOException {
        int result = 0;
        for (int shift = 0; shift <= 28; shift += 7) {
            int next = in.readUnsignedByte();
            check(shift < 28 || next < 8);
            result |= (next & 127) << shift;
            if (next < 128) {
                check(shift == 0 || next != 0);
                return result;
            }
        }
        throw new IOException("Invalid VarInt");
    }

    private static void writeVarInt(ByteArrayOutputStream out, int value) {
        while (value >= 128) {
            out.write(value & 127 | 128);
            value >>>= 7;
        }
        out.write(value);
    }

    static void check(boolean valid) throws IOException {
        if (!valid) throw new IOException("Invalid Carpet payload");
    }
}

