package top.shenjack.viacarpet;

import com.moandjiezana.toml.Toml;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

record BridgeConfig(boolean enabled, boolean debug, Map<String, Mode> backends) {
    enum Mode { PASSTHROUGH, BLOCK, TRANSLATE }

    static BridgeConfig load(Path directory) throws IOException {
        Path file = Files.createDirectories(directory).resolve("config.toml");
        if (Files.notExists(file)) {
            try (var resource = BridgeConfig.class.getResourceAsStream("/config.toml")) {
                Files.copy(resource, file);
            }
        }
        return parse(Files.readString(file));
    }

    static BridgeConfig parse(String input) {
        Map<String, Object> root;
        try {
            root = new Toml().read(input).toMap();
        } catch (RuntimeException malformed) {
            throw new IllegalArgumentException("Invalid TOML syntax");
        }
        if (!Set.of("general", "backends").containsAll(root.keySet())) {
            throw new IllegalArgumentException("Expected [general] and [backends.<name>] tables");
        }
        var general = table(root.getOrDefault("general", Map.of()));
        if (!Set.of("enabled", "debug").containsAll(general.keySet())) {
            throw new IllegalArgumentException("Unknown [general] setting");
        }
        var backends = new HashMap<String, Mode>();
        table(root.getOrDefault("backends", Map.of())).forEach((key, value) -> {
            var backend = table(value);
            if (!(key instanceof String name) || !name.matches("[A-Za-z0-9_-]+")
                    || backend.size() != 1 || !(backend.get("mode") instanceof String mode)) {
                throw new IllegalArgumentException("Expected [backends.<name>] with only a mode string");
            }
            Mode selected;
            try {
                selected = Mode.valueOf(mode.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException("Expected block, translate or passthrough for " + name);
            }
            if (backends.put(name.toLowerCase(Locale.ROOT), selected) != null) {
                throw new IllegalArgumentException("Duplicate backend " + name);
            }
        });
        return new BridgeConfig(flag(general, "enabled", true), flag(general, "debug", false),
                Map.copyOf(backends));
    }

    private static Map<?, ?> table(Object value) {
        if (value instanceof Map<?, ?> map) return map;
        throw new IllegalArgumentException("Expected a TOML table");
    }

    private static boolean flag(Map<?, ?> table, String key, boolean fallback) {
        if (!table.containsKey(key)) return fallback;
        if (table.get(key) instanceof Boolean value) return value;
        throw new IllegalArgumentException("Expected a boolean for " + key);
    }

    Mode mode(String server, int protocol) {
        if (!enabled || protocol == 754) return Mode.PASSTHROUGH;
        var mode = backends.getOrDefault(server.toLowerCase(Locale.ROOT), Mode.PASSTHROUGH);
        return protocol != 777 && mode == Mode.TRANSLATE ? Mode.BLOCK : mode;
    }
}
