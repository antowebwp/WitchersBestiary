package com.witchersbestiary.quest;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

record QuestCatalog(Map<String, QuestDefinition> definitions, int rejected) {
    private static final List<String> BUILTINS = List.of("missing_hunter", "blood_at_old_mill", "bell_for_the_dead", "roadside_trail");

    static QuestCatalog load(Path folder) {
        var definitions = new LinkedHashMap<String, QuestDefinition>();
        var duplicates = new HashSet<String>();
        int rejected = 0;
        for (String name : BUILTINS) {
            String resource = "/witchersbestiary/quests/" + name + ".json";
            try (var input = QuestCatalog.class.getResourceAsStream(resource)) {
                if (input == null) throw new IOException("Resource missing");
                var definition = decode(input);
                definitions.put(definition.id(), definition);
            } catch (IOException | RuntimeException e) {
                reject(resource, e);
                rejected++;
            }
        }
        var builtinIds = Set.copyOf(definitions.keySet());
        try {
            Files.createDirectories(folder);
            List<Path> files;
            try (var paths = Files.list(folder)) {
                files = paths.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                        && path.getFileName().toString().endsWith(".json")).limit(257).toList();
            }
            if (files.size() > 256) throw new IOException("At most 256 user quest files are supported");
            for (var path : files.stream().sorted().toList()) {
                try (var input = Files.newInputStream(path)) {
                    var definition = decode(input);
                    if (builtinIds.contains(definition.id()) || duplicates.contains(definition.id()))
                        throw new IllegalArgumentException("Duplicate quest ID " + definition.id());
                    if (definitions.putIfAbsent(definition.id(), definition) != null) {
                        definitions.remove(definition.id());
                        duplicates.add(definition.id());
                        rejected++;
                        throw new IllegalArgumentException("Duplicate quest ID " + definition.id()
                                + "; both custom files rejected");
                    }
                } catch (IOException | RuntimeException e) {
                    reject(path.toString(), e);
                    rejected++;
                }
            }
        } catch (IOException | UncheckedIOException e) {
            reject(folder.toString(), e);
            rejected++;
        }
        return new QuestCatalog(Collections.unmodifiableMap(definitions), rejected);
    }

    static QuestDefinition decode(InputStream input) throws IOException {
        return QuestJson.parse(readSource(input));
    }

    static String readSource(InputStream input) throws IOException {
        byte[] bytes = input.readNBytes(QuestJson.MAX_BYTES + 1);
        if (bytes.length > QuestJson.MAX_BYTES) throw new IOException("Quest exceeds 128 KiB");
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }

    private static void reject(String source, Exception error) {
        QuestServer.LOG.warn("Quest definition rejected [{}]: {}", source, error.getMessage());
    }
}
