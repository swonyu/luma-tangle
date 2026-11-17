import com.saleh.lumatangle.core.BoardEngine;
import com.saleh.lumatangle.core.LevelCatalog;
import com.saleh.lumatangle.core.ProgressState;
import com.saleh.lumatangle.core.ProgressStore;
import com.saleh.lumatangle.core.SaveCodec;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.zip.CRC32;
import java.util.stream.Stream;

/** Plain JVM acceptance tests. Every filesystem scenario owns a fresh temporary directory. */
public final class PersistenceTests {
    private static int assertions;
    private static int scenarios;

    public static void main(String[] args) throws Exception {
        roundTripAndDeepCopies();
        completionUndoAndBounds();
        malformedCodecInputs();
        linkedGroupStateRejected();
        firstLaunchAndAtomicBackup();
        corruptRecoveryRequiresExplicitChoice();
        multipleOriginalsNeverReplaceFirstRecovery();
        futureChecksumAndOversizeRecovery();
        interruptedTransactionStates();
        explicitRecoveryKeepsKnownGoodBackup();
        staleWriterCannotOverwriteNewerProgress();
        unavailableStorageAndLockContention();
        System.out.println("PersistenceTests PASS: " + assertions + " assertions, " + scenarios + " scenarios");
    }

    private static void roundTripAndDeepCopies() throws Exception {
        scenarios++;
        ProgressState state = example();
        byte[] bytes = SaveCodec.encode(state);
        check(Arrays.equals(bytes, SaveCodec.encode(state)), "encoding is deterministic");
        ProgressState decoded = SaveCodec.decode(bytes);
        check(Arrays.equals(bytes, SaveCodec.encode(decoded)), "all saved fields round-trip");
        check(decoded.selectedLevel == 12 && decoded.auroraFrame && decoded.brighterPaths && !decoded.haptics,
                "preferences and selected level survive");
        ProgressState copy = decoded.copy();
        int original = decoded.session(LevelCatalog.level(1)).rotations[0];
        copy.session(LevelCatalog.level(1)).rotations[0] = (original + 1) % 4;
        check(decoded.session(LevelCatalog.level(1)).rotations[0] == original, "copy owns independent rotations");
        check(copy.completed != decoded.completed && copy.sessions != decoded.sessions, "copy owns collections");
        int[] originalHistory = decoded.session(LevelCatalog.level(1)).history.get(0);
        copy.sessions.get(1).history.get(0)[0] = (originalHistory[0] + 1) % 4;
        check(!Arrays.equals(copy.sessions.get(1).history.get(0), originalHistory), "copy owns undo arrays");
        check(SaveCodec.decode(SaveCodec.encode(new ProgressState())).totalCompleted() == 0, "fresh state codec");
    }

    private static void completionUndoAndBounds() throws Exception {
        scenarios++;
        BoardEngine.Level level = LevelCatalog.level(1);
        ProgressState state = new ProgressState();
        ProgressState.Session session = state.session(level);
        check(!state.turn(level, -1, 1, false), "invalid index is not a move");
        check(!state.turn(level, 0, 4, false), "whole rotation is not a move");
        int budget = 200;
        while (!BoardEngine.trace(level, session.rotations).solved && budget-- > 0) {
            BoardEngine.Hint hint = BoardEngine.hint(level, session.rotations);
            check(hint != null && state.turn(level, hint.index, hint.steps, false), "route action applied");
        }
        check(budget > 0 && state.completed.get(1), "finishing marks completion");
        check(state.bestMoves.get(1) == session.moves, "unassisted attempt records score");
        int winningMoves = session.moves;
        check(!state.turn(level, 1, 1, false), "completed board cannot keep spending turns");
        check(state.undo(level) && state.completed.get(1), "undo restores board without deleting completion");
        check(session.moves == winningMoves - 1, "undo decrements move count");
        state.restart(level);
        check(state.session(level).moves == 0 && state.completed.get(1), "restart preserves campaign achievement");
        check(state.bestMoves.get(1) == winningMoves, "restart preserves best score");

        BoardEngine.Level complex = LevelCatalog.level(36);
        session = state.session(complex);
        session.moves = Integer.MAX_VALUE;
        session.hints = Integer.MAX_VALUE;
        for (int i = 0; i < ProgressState.HISTORY_LIMIT; i++) session.history.add(complex.initialRotations());
        BoardEngine.Hint hint = BoardEngine.hint(complex, session.rotations);
        check(hint != null && state.turn(complex, hint.index, hint.steps, true), "bounded-count action applies");
        check(session.moves == Integer.MAX_VALUE && session.hints == Integer.MAX_VALUE, "counts saturate without overflow");
        check(session.history.size() == 300, "undo history is capped at 300");
        SaveCodec.decode(SaveCodec.encode(state));
        check(state.undo(complex) && session.hints == Integer.MAX_VALUE, "undo retains hint usage");
        state.completed.set(0);
        state.completed.set(999);
        state.selectedLevel = -5;
        state.sessions.put(1, new ProgressState.Session(new int[]{9}));
        state.bestMoves.put(999, 2);
        state.sanitize();
        check(!state.completed.get(0) && !state.completed.get(999) && state.selectedLevel == 1, "sanitize removes unknown IDs");
        check(!state.sessions.containsKey(1) && !state.bestMoves.containsKey(999), "sanitize discards invalid sessions/scores");
    }

    private static void malformedCodecInputs() throws Exception {
        scenarios++;
        byte[] valid = SaveCodec.encode(new ProgressState());
        reject(() -> SaveCodec.decode(null), "null");
        reject(() -> SaveCodec.decode(new byte[0]), "empty");
        reject(() -> SaveCodec.decode(Arrays.copyOf(valid, valid.length - 1)), "truncated");
        reject(() -> SaveCodec.decode(Arrays.copyOf(valid, valid.length + 1)), "trailing bytes");
        byte[] badMagic = valid.clone(); badMagic[0] ^= 1;
        reject(() -> SaveCodec.decode(badMagic), "wrong magic");
        byte[] future = valid.clone(); ByteBuffer.wrap(future).putInt(4, SaveCodec.VERSION + 1);
        reject(() -> SaveCodec.decode(future), "future format");
        byte[] badCRC = valid.clone(); badCRC[badCRC.length - 1] ^= 1;
        reject(() -> SaveCodec.decode(badCRC), "checksum mismatch");
        byte[] reserved = valid.clone(); reserved[20] = (byte) 0x80; recheck(reserved);
        reject(() -> SaveCodec.decode(reserved), "reserved flags with valid checksum");
        byte[] negative = valid.clone(); ByteBuffer.wrap(negative).putInt(21, -1); recheck(negative);
        reject(() -> SaveCodec.decode(negative), "negative count with valid checksum");
        byte[] unknown = valid.clone(); ByteBuffer.wrap(unknown).putInt(16, 999); recheck(unknown);
        reject(() -> SaveCodec.decode(unknown), "unknown level with valid checksum");
        reject(() -> SaveCodec.decode(new byte[SaveCodec.MAX_FILE_BYTES + 1]), "oversized file");
        ProgressState badState = new ProgressState(); badState.completed.set(999);
        reject(() -> SaveCodec.encode(badState), "unknown completion cannot encode");
        badState.completed.clear(); badState.session(LevelCatalog.level(1)).moves = -1;
        reject(() -> SaveCodec.encode(badState), "negative moves cannot encode");
        badState.sessions.clear(); ProgressState.Session session = badState.session(LevelCatalog.level(1));
        for (int i = 0; i < 301; i++) session.history.add(LevelCatalog.level(1).initialRotations());
        reject(() -> SaveCodec.encode(badState), "oversized history cannot encode");
    }

    private static void linkedGroupStateRejected() throws Exception {
        scenarios++;
        BoardEngine.Level linked = null;
        int index = -1;
        for (BoardEngine.Level level : LevelCatalog.levels()) {
            for (int i = 0; i < level.tiles.length; i++) {
                if (level.tiles[i].group != null) { linked = level; index = i; break; }
            }
            if (linked != null) break;
        }
        check(linked != null, "catalog contains linked groups");
        ProgressState state = new ProgressState();
        ProgressState.Session session = state.session(linked);
        byte[] valid = SaveCodec.encode(state);
        session.rotations[index] = (session.rotations[index] + 1) % 4;
        check(!BoardEngine.isValidState(linked, session.rotations), "single linked-tile mutation is invalid");
        reject(() -> SaveCodec.encode(state), "invalid linked group cannot encode");
        // With no completions, the first session rotation bytes start at byte 37.
        valid[37 + index] = (byte) session.rotations[index];
        recheck(valid);
        reject(() -> SaveCodec.decode(valid), "invalid group rejected despite correct CRC");
    }

    private static void firstLaunchAndAtomicBackup() throws Exception {
        scenarios++;
        withDirectory(dir -> {
            ProgressStore store = new ProgressStore(dir);
            ProgressStore.LoadResult fresh = store.load();
            check(!fresh.recoveryRequired && fresh.notice == null && !new File(dir, "progress.bin").exists(), "first launch leaves save absent");
            ProgressState state = example();
            check(store.save(state), "initial save");
            byte[] first = Files.readAllBytes(new File(dir, "progress.bin").toPath());
            state.selectedLevel = 8;
            check(store.save(state), "atomic replacement save");
            check(Arrays.equals(first, Files.readAllBytes(new File(dir, "progress.backup.bin").toPath())), "previous committed bytes remain in backup");
            ProgressStore.LoadResult restored = new ProgressStore(dir).load();
            check(!restored.recoveryRequired && restored.state.selectedLevel == 8, "newest complete save reloads");
            check(!new File(dir, "progress.pending").exists(), "successful commit clears pending marker");
            byte[] before = Files.readAllBytes(new File(dir, "progress.bin").toPath());
            state.session(LevelCatalog.level(1)).hints = -1;
            check(!store.save(state) && store.lastNotice() != null, "invalid state fails visibly");
            check(Arrays.equals(before, Files.readAllBytes(new File(dir, "progress.bin").toPath())), "invalid state does not alter earlier save");
        });
    }

    private static void corruptRecoveryRequiresExplicitChoice() throws Exception {
        scenarios++;
        withDirectory(dir -> {
            byte[] damaged = {1, 9, 3, 7, 0, 6};
            Path original = new File(dir, "progress.bin").toPath();
            Files.write(original, damaged);
            ProgressStore store = new ProgressStore(dir);
            ProgressStore.LoadResult load = store.load();
            check(load.recoveryRequired && store.hasRecovery() && load.notice != null, "damaged save enters visible recovery");
            check(Arrays.equals(damaged, Files.readAllBytes(original)), "load does not replace damaged original");
            Path recovery = new File(dir, "progress.recovery.bin").toPath();
            check(Arrays.equals(damaged, Files.readAllBytes(recovery)), "first original copied exactly");
            check(!store.save(new ProgressState()), "ordinary save blocked during recovery");
            check(new ProgressStore(dir).load().recoveryRequired, "recovery hold survives relaunch");
            load.state.selectedLevel = 4;
            check(store.reset(load.state.copy()), "explicit keep-reviewed-progress resolves recovery");
            check(!store.hasRecovery() && store.lastNotice() == null, "resolved archive does not keep banner active");
            check(Arrays.equals(damaged, Files.readAllBytes(recovery)), "explicit reset keeps original archive");
            ProgressStore.LoadResult result = new ProgressStore(dir).load();
            check(!result.recoveryRequired && result.state.selectedLevel == 4, "chosen state restored after reset");
        });
    }

    private static void multipleOriginalsNeverReplaceFirstRecovery() throws Exception {
        scenarios++;
        withDirectory(dir -> {
            byte[] first = {11, 22, 33}; byte[] second = {44, 55, 66, 77};
            Path original = new File(dir, "progress.bin").toPath();
            Files.write(original, first);
            new ProgressStore(dir).load();
            Files.write(original, second);
            ProgressStore store = new ProgressStore(dir);
            check(store.load().recoveryRequired, "second damage remains held");
            check(Arrays.equals(first, Files.readAllBytes(new File(dir, "progress.recovery.bin").toPath())), "first recovery is never overwritten");
            boolean secondPreserved = false;
            for (File file : dir.listFiles()) {
                if (file.getName().startsWith("progress.recovery-") && file.getName().endsWith(".bin")) {
                    secondPreserved |= Arrays.equals(second, Files.readAllBytes(file.toPath()));
                }
            }
            check(secondPreserved, "different later original gets separate recovery copy");
            check(store.reset(new ProgressState()), "explicit fresh start after multiple originals");
            check(Arrays.equals(first, Files.readAllBytes(new File(dir, "progress.recovery.bin").toPath())), "reset retains first recovery bytes");
        });
    }

    private static void futureChecksumAndOversizeRecovery() throws Exception {
        scenarios++;
        byte[] future = SaveCodec.encode(example()); ByteBuffer.wrap(future).putInt(4, 999);
        byte[] checksum = SaveCodec.encode(example()); checksum[checksum.length - 1] ^= 8;
        byte[] oversized = new byte[SaveCodec.MAX_FILE_BYTES + 1]; Arrays.fill(oversized, (byte) 91);
        for (byte[] invalid : new byte[][]{future, checksum, oversized}) {
            withDirectory(dir -> {
                Path original = new File(dir, "progress.bin").toPath(); Files.write(original, invalid);
                ProgressStore store = new ProgressStore(dir);
                check(store.load().recoveryRequired, "unsupported/corrupt/oversize data held");
                check(Arrays.equals(invalid, Files.readAllBytes(new File(dir, "progress.recovery.bin").toPath())), "invalid original preserved exactly");
                check(!store.save(example()), "invalid original cannot be silently replaced");
                check(Arrays.equals(invalid, Files.readAllBytes(original)), "blocked write leaves original bytes");
            });
        }
    }

    private static void interruptedTransactionStates() throws Exception {
        scenarios++;
        // Simulated on-disk interruption states; these are not hardware power-loss tests.
        withDirectory(dir -> {
            ProgressStore store = new ProgressStore(dir); ProgressState old = example();
            check(store.save(old), "interruption baseline saved");
            byte[] oldBytes = Files.readAllBytes(new File(dir, "progress.bin").toPath());
            ProgressState next = old.copy(); next.selectedLevel = 21;
            check(store.save(next), "second committed save establishes backup");
            Files.delete(new File(dir, "progress.bin").toPath());
            Files.write(new File(dir, "progress.pending").toPath(), new byte[]{1});
            File staged = new File(dir, "progress-write-interrupted.tmp"); Files.write(staged.toPath(), SaveCodec.encode(next));
            ProgressStore interrupted = new ProgressStore(dir);
            ProgressStore.LoadResult result = interrupted.load();
            check(result.recoveryRequired && result.state.selectedLevel == old.selectedLevel, "missing primary exposes valid backup for review");
            check(!new File(dir, "progress.bin").exists(), "load never promotes staged or backup state silently");
            check(Arrays.equals(oldBytes, Files.readAllBytes(new File(dir, "progress.backup.bin").toPath())), "backup survives interruption");
            check(staged.exists() && !interrupted.save(result.state), "staged candidate retained and ordinary writes held");
            check(interrupted.reset(result.state.copy()), "explicit choice commits reviewed backup");
            check(staged.exists(), "explicit reset leaves abandoned candidate evidence");
            check(!new ProgressStore(dir).load().recoveryRequired, "recovery completes after explicit choice");
        });
        withDirectory(dir -> {
            ProgressStore store = new ProgressStore(dir); check(store.save(example()), "post-replace baseline");
            Files.write(new File(dir, "progress.pending").toPath(), new byte[]{2});
            ProgressStore interrupted = new ProgressStore(dir); ProgressStore.LoadResult result = interrupted.load();
            check(result.recoveryRequired && result.state.selectedLevel == 12, "valid primary plus pending marker still requires review");
            check(interrupted.reset(result.state) && !interrupted.hasRecovery(), "post-replace interruption explicitly resolved");
        });
        withDirectory(dir -> {
            Files.write(new File(dir, "progress.pending").toPath(), new byte[]{3});
            File staged = new File(dir, "progress-write-first.tmp"); Files.write(staged.toPath(), new byte[]{8, 8});
            ProgressStore store = new ProgressStore(dir);
            check(store.load().recoveryRequired && !store.save(new ProgressState()), "first interrupted save is held");
            check(staged.exists() && store.reset(new ProgressState()), "fresh start requires explicit choice and keeps staged file");
        });
    }

    private static void staleWriterCannotOverwriteNewerProgress() throws Exception {
        scenarios++;
        withDirectory(dir -> {
            ProgressStore first = new ProgressStore(dir); ProgressState a = example(); check(first.save(a), "stale writer baseline");
            ProgressStore second = new ProgressStore(dir); ProgressState b = second.load().state; b.selectedLevel = 30;
            check(second.save(b), "other instance commits newer progress");
            byte[] newer = Files.readAllBytes(new File(dir, "progress.bin").toPath());
            a.selectedLevel = 2;
            check(!first.save(a) && first.hasRecovery(), "stale writer refuses overwrite");
            check(Arrays.equals(newer, Files.readAllBytes(new File(dir, "progress.bin").toPath())), "newer save is preserved");
            ProgressStore.LoadResult review = first.load();
            check(review.recoveryRequired && review.state.selectedLevel == 30, "newer progress available for explicit review");
            check(first.reset(review.state), "explicit reviewed choice resolves conflict");
        });
    }

    private static void explicitRecoveryKeepsKnownGoodBackup() throws Exception {
        scenarios++;
        withDirectory(dir -> {
            ProgressStore store = new ProgressStore(dir);
            ProgressState previous = example(); previous.selectedLevel = 9;
            check(store.save(previous), "explicit-recovery baseline");
            byte[] validBackup = SaveCodec.encode(previous);
            ProgressState current = previous.copy(); current.selectedLevel = 17;
            check(store.save(current), "new primary with retained previous backup");
            byte[] damaged = {8, 5, 0, 4, 3};
            Files.write(new File(dir, "progress.bin").toPath(), damaged);
            ProgressStore recovery = new ProgressStore(dir);
            ProgressStore.LoadResult review = recovery.load();
            check(review.recoveryRequired && review.state.selectedLevel == 9, "valid backup is offered despite damaged primary");
            ProgressState chosen = review.state.copy(); chosen.selectedLevel = 22;
            check(recovery.reset(chosen), "explicit recovery commit");
            check(Arrays.equals(validBackup, Files.readAllBytes(new File(dir, "progress.backup.bin").toPath())),
                    "explicit reset never rotates damaged primary over known-good backup");
            check(Arrays.equals(damaged, Files.readAllBytes(new File(dir, "progress.recovery.bin").toPath())),
                    "damaged primary remains in first recovery archive");

            // Represent interruption after recovery archiving but before the new
            // primary replacement. The preceding assertion verifies the actual
            // commit preserves precisely the backup used by this fixture.
            Files.write(new File(dir, "progress.bin").toPath(), damaged);
            Files.write(new File(dir, "progress.pending").toPath(), new byte[]{4});
            Files.write(new File(dir, "progress-write-explicit-reset.tmp").toPath(), SaveCodec.encode(chosen));
            ProgressStore afterInterruption = new ProgressStore(dir);
            ProgressStore.LoadResult result = afterInterruption.load();
            check(result.recoveryRequired && result.state.selectedLevel == 9,
                    "interrupted explicit recovery still exposes the known-good backup");
            check(!afterInterruption.save(result.state), "interrupted explicit recovery stays protected");
            check(Arrays.equals(validBackup, Files.readAllBytes(new File(dir, "progress.backup.bin").toPath())),
                    "reviewing interrupted recovery cannot change backup");
        });
    }

    private static void unavailableStorageAndLockContention() throws Exception {
        scenarios++;
        withDirectory(dir -> {
            File notDirectory = new File(dir, "not-a-folder"); byte[] original = {3, 2, 1}; Files.write(notDirectory.toPath(), original);
            ProgressStore unavailable = new ProgressStore(notDirectory);
            check(unavailable.load().recoveryRequired && !unavailable.save(new ProgressState()) && !unavailable.reset(new ProgressState()), "unavailable storage never pretends to save");
            check(Arrays.equals(original, Files.readAllBytes(notDirectory.toPath())), "unavailable path untouched");

            File safe = new File(dir, "safe"); ProgressStore store = new ProgressStore(safe); ProgressState state = example();
            check(store.save(state), "lock test baseline");
            byte[] before = Files.readAllBytes(new File(safe, "progress.bin").toPath());
            try (RandomAccessFile lockFile = new RandomAccessFile(new File(safe, "progress.lock"), "rw");
                 FileLock ignored = lockFile.getChannel().lock()) {
                state.selectedLevel = 19;
                check(!store.save(state) && store.lastNotice() != null, "contending save reports failure");
                check(Arrays.equals(before, Files.readAllBytes(new File(safe, "progress.bin").toPath())), "contending write never changes progress");
            }
            check(store.save(state), "save can retry after lock release");

            File recoveryBlocked = new File(dir, "blocked-recovery"); check(recoveryBlocked.mkdir(), "isolated recovery directory");
            Files.write(new File(recoveryBlocked, "progress.bin").toPath(), original);
            check(new File(recoveryBlocked, "progress.recovery.bin").mkdir(), "inject unavailable recovery destination");
            ProgressStore protectedStore = new ProgressStore(recoveryBlocked);
            check(protectedStore.load().recoveryRequired, "failed preservation remains held");
            check(!protectedStore.reset(new ProgressState()), "failed preservation blocks explicit reset too");
            check(Arrays.equals(original, Files.readAllBytes(new File(recoveryBlocked, "progress.bin").toPath())), "failed preservation leaves original intact");
        });
    }

    private static ProgressState example() {
        ProgressState state = new ProgressState();
        state.selectedLevel = 12; state.haptics = false; state.brighterPaths = true; state.auroraFrame = true;
        state.completed.set(2); state.completed.set(36); state.bestMoves.put(2, 7);
        BoardEngine.Level level = LevelCatalog.level(1);
        ProgressState.Session session = state.session(level);
        session.moves = 2; session.hints = 1; session.history.add(level.initialRotations());
        state.session(LevelCatalog.level(36));
        return state;
    }

    private static void recheck(byte[] bytes) {
        CRC32 crc = new CRC32(); crc.update(bytes, 16, bytes.length - 16);
        ByteBuffer.wrap(bytes).putInt(12, (int) crc.getValue());
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    private interface Checked { void run() throws Exception; }
    private interface DirectoryTest { void run(File directory) throws Exception; }

    private static void reject(Checked action, String message) throws Exception {
        try { action.run(); } catch (IOException expected) { check(true, message); return; }
        throw new AssertionError("Expected rejected save: " + message);
    }

    private static void withDirectory(DirectoryTest test) throws Exception {
        Path root = Files.createTempDirectory("luma-persistence-tests-");
        try { test.run(root.toFile()); }
        finally {
            try (Stream<Path> paths = Files.walk(root)) {
                for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
            }
        }
    }
}
