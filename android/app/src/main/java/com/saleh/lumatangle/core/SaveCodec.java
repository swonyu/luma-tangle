package com.saleh.lumatangle.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32;

/** Deterministic, bounded save format. CRC detects accidental corruption, not hostile forgery. */
public final class SaveCodec {
    public static final int MAGIC = 0x4c54474c; // LTGL
    public static final int VERSION = 1;
    public static final int MAX_FILE_BYTES = 2_097_152;
    private static final int HEADER_BYTES = 16;

    private SaveCodec() {}

    public static byte[] encode(ProgressState state) throws IOException {
        requireValid(state);
        ByteArrayOutputStream payloadBytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(payloadBytes);
        out.writeInt(state.selectedLevel);
        out.writeByte((state.haptics ? 1 : 0) | (state.brighterPaths ? 2 : 0) | (state.auroraFrame ? 4 : 0));
        out.writeInt(state.completed.cardinality());
        for (int id = state.completed.nextSetBit(0); id >= 0; id = state.completed.nextSetBit(id + 1)) {
            out.writeInt(id);
        }
        out.writeInt(state.sessions.size());
        for (Map.Entry<Integer, ProgressState.Session> entry : new TreeMap<>(state.sessions).entrySet()) {
            out.writeInt(entry.getKey());
            ProgressState.Session session = entry.getValue();
            writeRotations(out, session.rotations);
            out.writeInt(session.moves);
            out.writeInt(session.hints);
            out.writeInt(session.history.size());
            for (int[] previous : session.history) writeRotations(out, previous);
        }
        out.writeInt(state.bestMoves.size());
        for (Map.Entry<Integer, Integer> entry : new TreeMap<>(state.bestMoves).entrySet()) {
            out.writeInt(entry.getKey());
            out.writeInt(entry.getValue());
        }
        out.flush();
        byte[] payload = payloadBytes.toByteArray();
        if (payload.length > MAX_FILE_BYTES - HEADER_BYTES) throw new IOException("Save is too large");
        CRC32 checksum = new CRC32();
        checksum.update(payload);
        ByteArrayOutputStream result = new ByteArrayOutputStream(payload.length + HEADER_BYTES);
        DataOutputStream header = new DataOutputStream(result);
        header.writeInt(MAGIC);
        header.writeInt(VERSION);
        header.writeInt(payload.length);
        header.writeInt((int) checksum.getValue());
        header.write(payload);
        header.flush();
        return result.toByteArray();
    }

    public static ProgressState decode(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length < HEADER_BYTES || bytes.length > MAX_FILE_BYTES) {
            throw new IOException("Invalid save size");
        }
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        if (in.readInt() != MAGIC) throw new IOException("Unrecognized save format");
        if (in.readInt() != VERSION) throw new IOException("Unsupported save version");
        int length = in.readInt();
        long expectedCRC = Integer.toUnsignedLong(in.readInt());
        if (length != bytes.length - HEADER_BYTES) throw new IOException("Invalid save length");
        CRC32 checksum = new CRC32();
        checksum.update(bytes, HEADER_BYTES, length);
        if (checksum.getValue() != expectedCRC) throw new IOException("Save checksum does not match");

        ProgressState state = new ProgressState();
        state.selectedLevel = in.readInt();
        int flags = in.readUnsignedByte();
        if ((flags & ~7) != 0) throw new IOException("Unsupported save flags");
        state.haptics = (flags & 1) != 0;
        state.brighterPaths = (flags & 2) != 0;
        state.auroraFrame = (flags & 4) != 0;
        int count = bounded(in.readInt(), LevelCatalog.levels().size(), "completion count");
        int previousID = 0;
        for (int i = 0; i < count; i++) {
            int id = readLevelID(in);
            if (id <= previousID) throw new IOException("Duplicate or unordered completion");
            previousID = id;
            state.completed.set(id);
        }
        count = bounded(in.readInt(), LevelCatalog.levels().size(), "session count");
        previousID = 0;
        for (int i = 0; i < count; i++) {
            int id = readLevelID(in);
            if (id <= previousID) throw new IOException("Duplicate or unordered session");
            previousID = id;
            BoardEngine.Level level = LevelCatalog.level(id);
            ProgressState.Session session = new ProgressState.Session(readRotations(in, level));
            session.moves = in.readInt();
            session.hints = in.readInt();
            int history = bounded(in.readInt(), ProgressState.HISTORY_LIMIT, "history count");
            for (int h = 0; h < history; h++) session.history.add(readRotations(in, level));
            state.sessions.put(id, session);
        }
        count = bounded(in.readInt(), LevelCatalog.levels().size(), "score count");
        previousID = 0;
        for (int i = 0; i < count; i++) {
            int id = readLevelID(in);
            if (id <= previousID) throw new IOException("Duplicate or unordered score");
            previousID = id;
            state.bestMoves.put(id, in.readInt());
        }
        if (in.available() != 0) throw new IOException("Unexpected trailing save data");
        requireValid(state);
        return state;
    }

    private static void writeRotations(DataOutputStream out, int[] rotations) throws IOException {
        out.writeInt(rotations.length);
        for (int rotation : rotations) out.writeByte(rotation);
    }

    private static int[] readRotations(DataInputStream in, BoardEngine.Level level) throws IOException {
        int length = in.readInt();
        if (length != level.tiles.length) throw new IOException("Incorrect board size");
        int[] rotations = new int[length];
        for (int i = 0; i < length; i++) rotations[i] = in.readUnsignedByte();
        if (!BoardEngine.isValidState(level, rotations)) throw new IOException("Invalid linked board state");
        return rotations;
    }

    private static int readLevelID(DataInputStream in) throws IOException {
        int id = in.readInt();
        if (!ProgressState.knownLevel(id)) throw new IOException("Unknown constellation in save");
        return id;
    }

    private static int bounded(int value, int maximum, String name) throws IOException {
        if (value < 0 || value > maximum) throw new IOException("Invalid " + name);
        return value;
    }

    private static void requireValid(ProgressState state) throws IOException {
        if (state == null || !ProgressState.knownLevel(state.selectedLevel)) throw new IOException("Invalid selected constellation");
        int levels = LevelCatalog.levels().size();
        if (state.completed.cardinality() > levels || state.sessions.size() > levels || state.bestMoves.size() > levels) {
            throw new IOException("Too many saved constellations");
        }
        for (int id = state.completed.nextSetBit(0); id >= 0; id = state.completed.nextSetBit(id + 1)) {
            if (!ProgressState.knownLevel(id)) throw new IOException("Unknown completed constellation");
        }
        for (Map.Entry<Integer, ProgressState.Session> entry : state.sessions.entrySet()) {
            if (entry.getKey() == null || !ProgressState.knownLevel(entry.getKey())
                    || !ProgressState.validSession(LevelCatalog.level(entry.getKey()), entry.getValue())) {
                throw new IOException("Invalid saved session");
            }
        }
        for (Map.Entry<Integer, Integer> entry : state.bestMoves.entrySet()) {
            if (entry.getKey() == null || !ProgressState.knownLevel(entry.getKey())
                    || entry.getValue() == null || entry.getValue() <= 0) throw new IOException("Invalid saved best score");
        }
    }
}
