package com.witchersbestiary.quest;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtSizeTracker;

/** A replacement record is committed before its in-memory state or lock is published. */
final class QuestJournal {
    private final Path folder;
    private final long maxRecordBytes;

    QuestJournal(Path folder) { this(folder, 2 * 1024 * 1024); }

    QuestJournal(Path folder, long maxRecordBytes) {
        this.folder = folder;
        this.maxRecordBytes = maxRecordBytes;
    }

    record Entry(QuestLedger.Key key, NbtCompound state) {}

    List<Entry> read() throws IOException {
        Files.createDirectories(folder);
        var records = new ArrayList<Entry>();
        try (var files = Files.newDirectoryStream(folder, "*.dat")) {
            for (var path : files) {
                var nbt = NbtIo.readCompressed(path, NbtSizeTracker.of(maxRecordBytes));
                var key = new QuestLedger.Key(nbt.getUuid("Player"), nbt.getString("Quest"), nbt.getBoolean("Party"));
                if (!path.equals(path(key)) || nbt.getInt("Version") != 1 || !nbt.contains("State", net.minecraft.nbt.NbtElement.COMPOUND_TYPE))
                    throw new IOException("Invalid quest journal record " + path);
                records.add(new Entry(key, nbt.getCompound("State")));
            }
        }
        return records;
    }

    void write(QuestLedger.Key key, NbtCompound state) throws IOException {
        var nbt = new NbtCompound();
        nbt.putInt("Version", 1);
        nbt.putUuid("Player", key.player());
        nbt.putString("Quest", key.quest());
        if (key.party()) nbt.putBoolean("Party", true);
        nbt.put("State", state);
        writeAtomic(path(key), nbt);
    }

    static void writeAtomic(Path target, NbtCompound nbt) throws IOException {
        var temp = Files.createTempFile(target.getParent(), "write-", ".tmp");
        boolean committed = false;
        try {
            NbtIo.writeCompressed(nbt, temp);
            try (var channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            replaceAtomically(temp, target);
            committed = true;
        } finally {
            if (!committed) Files.deleteIfExists(temp);
        }
    }

    static void replaceAtomically(Path staged, Path target) throws IOException {
        for (int attempt = 0; ; attempt++) {
            try {
                Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (AccessDeniedException locked) {
                // A short-lived reader on Windows can hold the destination without delete sharing.
                if (attempt == 3 || Thread.currentThread().isInterrupted()) throw locked;
                java.util.concurrent.locks.LockSupport.parkNanos(2_000_000L << attempt);
            }
        }
    }

    private Path path(QuestLedger.Key key) {
        UUID id = UUID.nameUUIDFromBytes(((key.party() ? "party/" : "") + key.player() + "/" + key.quest()).getBytes(StandardCharsets.UTF_8));
        return folder.resolve(id + ".dat");
    }
}
