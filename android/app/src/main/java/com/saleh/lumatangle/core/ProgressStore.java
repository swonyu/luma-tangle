package com.saleh.lumatangle.core;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/**
 * App-directory-only storage. Invalid or interrupted saves are never replaced by load().
 * save() is blocked until an explicit reset(validState) preserves the originals and commits.
 * Files are flushed before atomic replacement; the previous committed file remains as backup.
 */
public final class ProgressStore {
    private static final long MAX_RECOVERY_BYTES = 64L * 1024L * 1024L;
    private final File directory;
    private final File progress;
    private final File backup;
    private final File pending;
    private final File recoveryMarker;
    private final File firstRecovery;
    private boolean loaded;
    private boolean recovery;
    private String notice;
    private String expectedCurrentHash;

    public static final class LoadResult {
        public final ProgressState state;
        public final boolean recoveryRequired;
        public final String notice;

        private LoadResult(ProgressState state, boolean recoveryRequired, String notice) {
            this.state = state;
            this.recoveryRequired = recoveryRequired;
            this.notice = notice;
        }
    }

    public ProgressStore(File directory) {
        if (directory == null) throw new IllegalArgumentException("A private save directory is required");
        this.directory = directory;
        progress = new File(directory, "progress.bin");
        backup = new File(directory, "progress.backup.bin");
        pending = new File(directory, "progress.pending");
        recoveryMarker = new File(directory, "progress.recovery-required");
        firstRecovery = new File(directory, "progress.recovery.bin");
    }

    public synchronized boolean hasRecovery() { return recovery; }
    public synchronized String lastNotice() { return notice; }

    public synchronized LoadResult load() {
        loaded = true;
        expectedCurrentHash = null;
        try (LockedDirectory ignored = acquire()) {
            ProgressState state = null;
            boolean badCurrent = false;
            if (progress.exists()) {
                try {
                    byte[] bytes = readBounded(progress);
                    state = SaveCodec.decode(bytes);
                    expectedCurrentHash = digest(bytes);
                } catch (IOException invalid) {
                    badCurrent = true;
                }
            }
            boolean transactionPending = pending.exists() || recoveryMarker.exists();
            boolean missingOriginal = !progress.exists() && (backup.exists() || firstRecovery.exists());
            recovery = badCurrent || transactionPending || missingOriginal;
            if (!recovery) {
                notice = null;
                return new LoadResult(state == null ? new ProgressState() : state, false, null);
            }

            boolean preserved = preserveAvailableOriginals();
            markRecovery();
            boolean usingBackup = false;
            if (state == null) {
                state = decodeIfValid(backup);
                usingBackup = state != null;
            }
            if (state == null) {
                state = decodeIfValid(firstRecovery);
                usingBackup = state != null;
            }
            if (state == null) state = new ProgressState();
            String start = usingBackup ? "A previous save is available for review. "
                    : (badCurrent ? "The saved progress could not be read. " : "A save was interrupted. ");
            notice = start + (preserved ? "The original files have been kept. "
                    : "The original files remain untouched; a recovery copy could not be made safely. ")
                    + "Saving is paused until you explicitly choose which progress to keep.";
            return new LoadResult(state, true, notice);
        } catch (IOException | SecurityException unavailable) {
            recovery = true;
            notice = "Saved progress is unavailable right now. Existing files have not been replaced. "
                    + "Saving is paused; reopen the game after storage access is available.";
            return new LoadResult(new ProgressState(), true, notice);
        }
    }

    /** Returns false on failure and leaves a user-facing explanation in lastNotice(). */
    public synchronized boolean save(ProgressState state) {
        if (!loaded) load();
        if (recovery) {
            if (notice == null) notice = "Saving is paused until you choose which recovered progress to keep.";
            return false;
        }
        final byte[] bytes;
        try {
            bytes = SaveCodec.encode(state);
        } catch (IOException | IllegalArgumentException invalid) {
            notice = "This progress could not be validated. The earlier save has not been changed.";
            return false;
        }
        try (LockedDirectory ignored = acquire()) {
            if (pending.exists() || recoveryMarker.exists()) {
                recovery = true;
                notice = "An unfinished save needs attention. Reopen the game to review the preserved progress.";
                return false;
            }
            String currentHash = progress.exists() ? digest(readBounded(progress)) : null;
            if (!same(expectedCurrentHash, currentHash)) {
                recovery = true;
                preserveAvailableOriginals();
                markRecovery();
                notice = "Saved progress changed outside this screen. It has been kept; reopen the game before choosing which progress to keep.";
                return false;
            }
            commit(bytes, false);
            expectedCurrentHash = digest(bytes);
            notice = null;
            return true;
        } catch (IOException | SecurityException failure) {
            if (pending.exists() || recoveryMarker.exists()) recovery = true;
            notice = recovery
                    ? "Saving was interrupted. The earlier save and recovery files have been kept. Reopen the game to review them."
                    : "Progress could not be saved. The earlier save has not been replaced. Keep the game open and try again.";
            return false;
        }
    }

    /**
     * Explicit user recovery/reset only. Accepts either reviewed current progress or a fresh state.
     * Archived recovery files are never removed, and hasRecovery() clears only after success.
     */
    public synchronized boolean reset(ProgressState state) {
        final byte[] bytes;
        try {
            bytes = SaveCodec.encode(state);
        } catch (IOException | IllegalArgumentException invalid) {
            notice = "The selected progress is invalid. No saved files were replaced.";
            return false;
        }
        try (LockedDirectory ignored = acquire()) {
            if (!preserveAvailableOriginals()) {
                recovery = true;
                markRecovery();
                notice = "The original save could not be copied safely. Nothing was reset. Free storage or restore access, then try again.";
                return false;
            }
            commit(bytes, true);
            expectedCurrentHash = digest(bytes);
            loaded = true;
            recovery = false;
            notice = null;
            return true;
        } catch (IOException | SecurityException failure) {
            recovery = true;
            notice = "The reset could not be completed safely. Original and recovery files have been kept; saving remains paused.";
            return false;
        }
    }

    private void commit(byte[] bytes, boolean explicitReset) throws IOException {
        checkLeaf(progress);
        checkLeaf(backup);
        checkLeaf(pending);
        checkLeaf(recoveryMarker);
        File temporary = File.createTempFile("progress-write-", ".tmp", directory);
        boolean marked = false;
        try {
            writeSync(temporary, bytes);
            writeAtomically(pending, ("Luma save transaction " + UUID.randomUUID() + "\n").getBytes(StandardCharsets.UTF_8));
            marked = true;
            // An explicit recovery may have a damaged primary and a valid older
            // backup. Both originals were archived before entering this method;
            // never rotate the damaged primary over that known-good fallback.
            // Ordinary commits alone advance the rolling backup.
            if (progress.exists() && !explicitReset) copyAtomically(progress, backup, true);
            atomicMove(temporary, progress, true);
            syncDirectoryIfSupported();
            if (explicitReset) Files.deleteIfExists(recoveryMarker.toPath());
            Files.deleteIfExists(pending.toPath());
            syncDirectoryIfSupported();
        } finally {
            // Keep a staged candidate after an interrupted transaction for recovery/inspection.
            // Before the transaction marker, it cannot have replaced player data.
            if (!marked && temporary.exists()) Files.deleteIfExists(temporary.toPath());
        }
    }

    private boolean preserveAvailableOriginals() {
        try {
            if (progress.exists()) preserveOriginal(progress);
            if (backup.exists()) preserveOriginal(backup);
            return true;
        } catch (IOException | SecurityException cannotPreserve) {
            return false;
        }
    }

    private void preserveOriginal(File source) throws IOException {
        checkLeaf(source);
        if (source.length() > MAX_RECOVERY_BYTES) throw new IOException("Original exceeds safe recovery-copy bound");
        String sourceHash = digest(source);
        checkLeaf(firstRecovery);
        File target = firstRecovery;
        if (firstRecovery.exists()) {
            if (sourceHash.equals(digest(firstRecovery))) return;
            target = new File(directory, "progress.recovery-" + sourceHash + ".bin");
            checkLeaf(target);
            if (target.exists()) {
                if (!sourceHash.equals(digest(target))) throw new IOException("Existing recovery copy differs");
                return;
            }
        }
        copyAtomically(source, target, false);
        if (!sourceHash.equals(digest(target))) throw new IOException("Recovery copy could not be verified");
    }

    private void markRecovery() {
        try {
            checkLeaf(recoveryMarker);
            if (!recoveryMarker.exists()) {
                writeAtomically(recoveryMarker, "Explicit recovery choice required\n".getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException | SecurityException ignored) {
            // A marker failure does not authorize changing the unreadable original.
            // The in-memory hold and original/pending evidence still prevent routine writes.
        }
    }

    private ProgressState decodeIfValid(File file) {
        try {
            return file.exists() ? SaveCodec.decode(readBounded(file)) : null;
        } catch (IOException | SecurityException invalid) {
            return null;
        }
    }

    private byte[] readBounded(File file) throws IOException {
        checkLeaf(file);
        if (file.length() > SaveCodec.MAX_FILE_BYTES) throw new IOException("Save exceeds size limit");
        try (FileInputStream in = new FileInputStream(file); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() > SaveCodec.MAX_FILE_BYTES - count) throw new IOException("Save exceeds size limit");
                out.write(buffer, 0, count);
            }
            return out.toByteArray();
        }
    }

    private void writeAtomically(File target, byte[] bytes) throws IOException {
        checkLeaf(target);
        File temporary = File.createTempFile("progress-marker-", ".tmp", directory);
        try {
            writeSync(temporary, bytes);
            atomicMove(temporary, target, true);
            syncDirectoryIfSupported();
        } finally {
            Files.deleteIfExists(temporary.toPath());
        }
    }

    private void copyAtomically(File source, File target, boolean replace) throws IOException {
        checkLeaf(source);
        checkLeaf(target);
        File temporary = File.createTempFile("progress-copy-", ".tmp", directory);
        try {
            try (FileInputStream in = new FileInputStream(source); FileOutputStream out = new FileOutputStream(temporary)) {
                byte[] buffer = new byte[8192];
                int count;
                long total = 0;
                while ((count = in.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_RECOVERY_BYTES) throw new IOException("Recovery copy exceeds size limit");
                    out.write(buffer, 0, count);
                }
                out.flush();
                out.getFD().sync();
            }
            atomicMove(temporary, target, replace);
            syncDirectoryIfSupported();
        } finally {
            Files.deleteIfExists(temporary.toPath());
        }
    }

    private static void writeSync(File file, byte[] bytes) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(bytes);
            out.flush();
            out.getFD().sync();
        }
    }

    private static void atomicMove(File source, File target, boolean replace) throws IOException {
        if (!replace && target.exists()) throw new IOException("Recovery file already exists");
        if (replace) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } else {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
        }
        // No non-atomic overwrite fallback: an unsupported filesystem leaves originals intact.
    }

    private void syncDirectoryIfSupported() {
        try (FileChannel channel = FileChannel.open(directory.toPath(), StandardOpenOption.READ)) {
            channel.force(true);
        } catch (IOException | UnsupportedOperationException ignored) {
            // Java/Android providers differ in directory-fsync support. File data is always synced.
            // The retained backup and pending marker support recovery after interrupted replacement.
        }
    }

    private LockedDirectory acquire() throws IOException {
        if ((!directory.exists() && !directory.mkdirs()) || !directory.isDirectory()
                || Files.isSymbolicLink(directory.toPath())) throw new IOException("Save directory is unavailable");
        File lockFile = new File(directory, "progress.lock");
        checkLeaf(lockFile);
        RandomAccessFile access = new RandomAccessFile(lockFile, "rw");
        try {
            FileLock lock = access.getChannel().tryLock();
            if (lock == null) throw new IOException("Another save operation is active");
            return new LockedDirectory(access, lock);
        } catch (IOException | OverlappingFileLockException failure) {
            access.close();
            throw new IOException("Save directory is in use", failure);
        }
    }

    private static void checkLeaf(File file) throws IOException {
        if (Files.isSymbolicLink(file.toPath()) || (file.exists() && !file.isFile())) {
            throw new IOException("Unsafe save-file destination");
        }
    }

    private static String digest(byte[] bytes) {
        MessageDigest hash = newDigest();
        return hex(hash.digest(bytes));
    }

    private static String digest(File file) throws IOException {
        checkLeaf(file);
        if (file.length() > MAX_RECOVERY_BYTES) throw new IOException("File exceeds recovery bound");
        MessageDigest hash = newDigest();
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[8192];
            int count;
            long total = 0;
            while ((count = in.read(buffer)) != -1) {
                total += count;
                if (total > MAX_RECOVERY_BYTES) throw new IOException("File exceeds recovery bound");
                hash.update(buffer, 0, count);
            }
        }
        return hex(hash.digest());
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the platform", impossible);
        }
    }

    private static String hex(byte[] bytes) {
        char[] digits = "0123456789abcdef".toCharArray();
        char[] result = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            result[i * 2] = digits[(bytes[i] >>> 4) & 15];
            result[i * 2 + 1] = digits[bytes[i] & 15];
        }
        return new String(result);
    }

    private static boolean same(String a, String b) { return a == null ? b == null : a.equals(b); }

    private static final class LockedDirectory implements Closeable {
        private final RandomAccessFile file;
        private final FileLock lock;
        LockedDirectory(RandomAccessFile file, FileLock lock) { this.file = file; this.lock = lock; }
        @Override public void close() throws IOException {
            try { lock.release(); } finally { file.close(); }
        }
    }
}
