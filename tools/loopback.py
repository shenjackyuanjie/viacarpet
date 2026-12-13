"""Real Velocity + ViaVersion with synthetic 754 backend and 754/777 wire peers. No game/EULA."""
import argparse
import hashlib
import shutil
import socket
import struct
import subprocess
import tempfile
import time
import uuid
from io import BytesIO
from pathlib import Path
from zipfile import ZipFile

HOST = "127.0.0.1"
PROXY = 28401
BACKEND = 28402
CHANNEL = "carpet:hello"
MARKER = "test:probe"
HI = bytes.fromhex("450178")
HELLO = bytes.fromhex("a4030178")
NEW_HI = bytes.fromhex("0a080002363900017800")
NEW_HELLO = bytes.fromhex("0a08000334323000017800")
HASHES = {
    "velocity.jar": "85be73b90f295acd8d5d45a00ad10bac791d4b72b7554172612a89565ebaaa8f",
    "viaversion.jar": "3f10754dca2290e34f92f256415d2888ee180e400330f59ac040e94991e000c0",
    "viabackwards.jar": "a262533ad3a2dfebb15f9ee401768deb65b93e49b643299a8ebcdf96ae71224c",
    "joinGame.bin": "3e4f28103a04c153117549bb335cabce007e2c310a3f3235437ceeea44945e23",
}


def vi(n):
    return bytes([n]) if n < 128 else bytes([128 | (n & 127)]) + vi(n >> 7)


def frame(data):
    return vi(len(data)) + data


def string(text):
    return frame(text.encode())


def packet(number, data=b""):
    return frame(vi(number) + data)


def payload(number, data, channel=CHANNEL):
    return packet(number, string(channel) + data)


def read_vi(stream):
    n = 0
    for i in range(5):
        raw = stream.read(1)
        if not raw:
            raise EOFError("Connection closed")
        n |= (raw[0] & 127) << (7 * i)
        if raw[0] < 128:
            return n
    raise ValueError("Invalid VarInt")


def read(stream):
    size = read_vi(stream)
    assert 0 < size < 2**21
    data = stream.read(size)
    assert len(data) == size
    body = BytesIO(data)
    return read_vi(body), body


def read_string(stream):
    return stream.read(read_vi(stream)).decode()


def collect(stream, source, sent_id, received_id, join_id=None):
    # Unregistered channels may overtake async plugin events. Give them separate writes.
    time.sleep(0.18)
    source.sendall(payload(sent_id, b"ok", MARKER))
    received = []
    joined = join_id is None
    while True:
        number, body = read(stream)
        if number == join_id:
            joined = True
        if number != received_id:
            continue
        channel = read_string(body)
        if channel == CHANNEL:
            assert joined, "Carpet reached the client before JoinGame"
            received.append(body.read())
        if channel == MARKER:
            assert joined and body.read() == b"ok"
            return received


def rules(count):
    def text(value):
        raw = value.encode("ascii")
        return struct.pack(">H", len(raw)) + raw

    def field(key, value):
        return b"\x08" + text(key) + text(value)

    entries = bytearray()
    for i in range(count):
        physical = ("x", "x2", "x22")[i] if i < 3 else f"entry{i}"
        entries += b"\x0a" + text(physical) + field("Manager", f"ext{i}")
        entries += field("Rule", "x") + field("Value", "1" if count == 1 else "0" * 96) + b"\0"
    subtree = b"\x0a" + text("Rules") + entries + b"\0\0"
    tick = b"\x05" + text("TickRate") + struct.pack(">f", 20)
    return b"\x01\x0a\0\0" + tick + subtree, b"\x0a" + subtree


def exercise(listener, join, mode, protocol, adjacent, reply):
    modern = protocol == 777
    blocked = modern and mode == "block"
    with socket.create_connection((HOST, PROXY), 8) as client, client.makefile("rb") as c:
        name = "Bridge" + str(protocol)
        hello = vi(protocol) + string("localhost") + struct.pack(">H", PROXY) + vi(2)
        login = string(name) + (uuid.uuid4().bytes if modern else b"")
        client.sendall(packet(0, hello) + packet(0, login))
        assert read(c)[0] == 2  # Login success
        if modern:
            client.sendall(packet(3))
        backend, _ = listener.accept()
        with backend, backend.makefile("rb") as s:
            backend.settimeout(8)
            number, body = read(s)
            assert number == 0 and read_vi(body) == 754
            number, body = read(s)
            assert number == 0 and read_string(body) == name
            backend.sendall(packet(2, uuid.uuid4().bytes + string(name)))
            hi = payload(23, HI)
            backend.sendall(frame(join) + (hi if adjacent else b""))
            if modern:
                while True:
                    number, body = read(c)
                    assert number != 2, "Configuration disconnect"
                    if number == 15:  # Known packs: report none
                        client.sendall(packet(7, vi(0)))
                    if number == 3:  # Finish configuration
                        client.sendall(packet(3))
                        break
            if not adjacent:
                time.sleep(0.25)
                backend.sendall(hi)
            down = 24 if modern else 23
            up = 22 if modern else 11
            result = collect(c, backend, 23, down, 50 if modern else 36)
            assert result == ([] if blocked else [NEW_HI if modern else HI])
            if reply:
                client.sendall(payload(up, NEW_HELLO if modern else HELLO))
            assert collect(s, client, up, 11) == ([HELLO] if reply and not blocked else [])
            if reply:
                for count in (1800, 1):
                    legacy, expected = rules(count)
                    backend.sendall(payload(23, legacy))
                    received = collect(c, backend, 23, down)
                    assert received == ([] if blocked else [expected if modern else legacy])
            if modern:
                client.sendall(payload(up, bytes.fromhex("0a08000d636c69656e74436f6d6d616e6400017800")))
                assert collect(s, client, up, 11) == []
            client.shutdown(socket.SHUT_WR)
            while c.read(4096):
                pass
    print(f"PASS mode={mode} protocol={protocol} adjacent={adjacent} reply={reply}")
    time.sleep(0.3)


def run(root, fixture, plugin, mode):
    plugins = root / "plugins"
    for name in ("viacarpet", "viaversion", "bStats"):
        (plugins / name).mkdir(parents=True)
    for name in ("viaversion.jar", "viabackwards.jar"):
        shutil.copyfile(fixture / name, plugins / name)
    shutil.copyfile(plugin, plugins / "ViaCarpet.jar")
    velocity = fixture / "velocity.jar"
    with ZipFile(velocity) as jar:
        config = jar.read("default-velocity.toml").decode()
    # Only write the disposable proxy's configuration, never edit an existing instance.
    for old, new in {
        "0.0.0.0:25565": f"{HOST}:{PROXY}",
        "127.0.0.1:30066": f"{HOST}:{BACKEND}",
        "online-mode = true": "online-mode = false",
        "force-key-authentication = true": "force-key-authentication = false",
        "login-ratelimit = 3000": "login-ratelimit = 0",
        "compression-threshold = 256": "compression-threshold = -1",
    }.items():
        assert old in config
        config = config.replace(old, new)
    (root / "velocity.toml").write_text(config)
    (plugins / "viacarpet/config.toml").write_text(f'[general]\ndebug=true\n[backends.lobby]\nmode="{mode}"\n')
    (plugins / "bStats/config.txt").write_text("enabled=false\n")
    (plugins / "viaversion/config.yml").write_text(
        "check-for-updates: false\nvelocity-ping-interval: -1\nvelocity-servers:\n  default: 754\n")
    log = root / "proxy.log"
    join = (fixture / "joinGame.bin").read_bytes()
    with socket.socket() as listener, log.open("w") as output:
        listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        listener.bind((HOST, BACKEND))
        listener.listen(4)
        listener.settimeout(8)
        proc = subprocess.Popen(["java", "-Xmx640M", "-XX:ActiveProcessorCount=3", "-jar", str(velocity)],
                                cwd=root, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT)
        try:
            for _ in range(300):
                if "Done (" in log.read_text():
                    break
                assert proc.poll() is None, "Velocity stopped"
                time.sleep(0.1)
            else:
                raise TimeoutError("Velocity startup")
            for protocol in (754, 777):
                for adjacent in (False, True):
                    exercise(listener, join, mode, protocol, adjacent, True)
                if mode == "translate":
                    exercise(listener, join, mode, protocol, True, False)
        except Exception:
            print(log.read_text()[-3000:])
            raise
        finally:
            if proc.poll() is None:
                try:
                    proc.communicate(b"shutdown\n", timeout=10)
                except subprocess.TimeoutExpired:
                    proc.kill()
                    proc.wait()
    transcript = log.read_text()
    assert "ERROR" not in transcript, transcript[-3000:]
    for line in transcript.splitlines():
        if "[viacarpet]" in line:
            print(line.strip())


if __name__ == "__main__":
    if not __debug__:
        raise RuntimeError("Run without -O: this harness uses assertions")
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("fixture", type=Path)
    parser.add_argument("plugin", type=Path)
    args = parser.parse_args()
    for filename, digest in HASHES.items():
        if hashlib.sha256((args.fixture / filename).read_bytes()).hexdigest() != digest:
            raise ValueError(f"Unexpected fixture hash: {filename}")
    for selected in ("block", "translate"):
        with tempfile.TemporaryDirectory(prefix="viacarpet-") as directory:
            run(Path(directory), args.fixture.resolve(), args.plugin, selected)
