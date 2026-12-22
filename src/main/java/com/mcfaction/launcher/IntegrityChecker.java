package com.mcfaction.launcher;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Re-hashes every file a manifest (see tools/assemble-bundle.ps1 / assemble-base-bundle.ps1) says should
 * be installed, and reports which ones are missing or don't match any more - this is the actual
 * tamper/corruption check {@link FuryMcLauncher#onPlay()} runs on every launch, not just when
 * version.txt is stale. Catches a replaced/patched furymc-client.jar (or any other shipped file) even
 * when the version string on disk still reads correctly, which a plain version-string compare (see
 * {@link UpdateManager#needsModUpdate}) can never do by itself.
 *
 * <p>
 * Deliberately only verifies files the manifest actually lists (never walks installDir looking for
 * "extra" files): everything on the classpath is named explicitly in libraries.txt and loaded by name
 * (see GameLauncher), so an uninvited extra file sitting next to it is inert - it's never loaded unless
 * it replaces a name the manifest already covers, which the hash catches regardless. This also means
 * player-owned state (saves/, options.txt, screenshots/, logs/, servers.dat...) is never touched: none
 * of it is ever in a manifest to begin with, since assemble-bundle.ps1/assemble-base-bundle.ps1 only
 * hash what they themselves stage.
 */
public class IntegrityChecker {

    /** One line per manifest entry so a mismatch can be reported with its real path, not just a count. */
    public static final class Mismatch {

        public final String relativePath;
        public final String reason;

        Mismatch(String relativePath, String reason) {
            this.relativePath = relativePath;
            this.reason = reason;
        }

        @Override
        public String toString() {
            return relativePath + " (" + reason + ")";
        }
    }

    /**
     * @param manifestText the raw "sha256  relative/path" lines (see UpdateManager#fetchFileManifest)
     * @return every entry that's missing or whose content no longer matches; empty when everything checks out
     */
    public List<Mismatch> verify(Path installDir, String manifestText, ProgressListener listener) {
        List<String[]> entries = parse(manifestText);
        if (entries.isEmpty()) {
            return List.of();
        }

        ConcurrentLinkedQueue<Mismatch> mismatches = new ConcurrentLinkedQueue<>();
        AtomicInteger done = new AtomicInteger(0);
        int total = entries.size();

        // Hashing thousands of small files (the base track's Mojang assets especially) is bound by
        // filesystem/syscall overhead more than CPU, so a handful of threads keeps this down to a
        // genuine few seconds instead of a long single-threaded walk - fast enough to run on every
        // launch, still slow enough to actually mean something (unlike the version-string check it
        // backs up).
        int threads = Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors()));
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> tasks = new ArrayList<>(entries.size());
            for (String[] entry : entries) {
                String expectedHash = entry[0];
                String relativePath = entry[1];
                tasks.add(pool.submit(() -> {
                    checkOne(installDir, expectedHash, relativePath, mismatches);
                    int count = done.incrementAndGet();
                    listener.onProgress(count * 100 / total, "Contrôle de l'intégrité... " + count + "/" + total);
                }));
            }
            for (Future<?> task : tasks) {
                try {
                    task.get();
                } catch (Exception e) {
                    throw new LauncherException("Échec du contrôle d'intégrité", e);
                }
            }
        } finally {
            pool.shutdown();
            try {
                pool.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return new ArrayList<>(mismatches);
    }

    private void checkOne(Path installDir, String expectedHash, String relativePath, ConcurrentLinkedQueue<Mismatch> mismatches) {
        Path file = installDir.resolve(relativePath);
        if (!Files.isRegularFile(file)) {
            mismatches.add(new Mismatch(relativePath, "manquant"));
            return;
        }
        String actualHash;
        try {
            actualHash = sha256(file);
        } catch (IOException e) {
            mismatches.add(new Mismatch(relativePath, "illisible"));
            return;
        }
        if (!actualHash.equalsIgnoreCase(expectedHash)) {
            mismatches.add(new Mismatch(relativePath, "modifié"));
        }
    }

    private static String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buffer = new byte[1 << 16];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new LauncherException("SHA-256 unavailable on this JVM", e);
        }
    }

    /** "sha256  relative/path" per line, same shape sha256sum/Get-FileHash output lines in - blank lines
     *  and anything that doesn't split into exactly two tokens are skipped rather than failing the whole
     *  manifest (forward-compatible with a stray trailing newline or comment line added later). */
    private static List<String[]> parse(String manifestText) {
        List<String[]> entries = new ArrayList<>();
        for (String line : manifestText.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String[] parts = trimmed.split("\\s+", 2);
            if (parts.length == 2) {
                entries.add(new String[] {parts[0], parts[1]});
            }
        }
        return entries;
    }
}
