package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Test-only Stage D process-restart/replay simulation.
 * Child JVMs halt at controlled transaction boundaries; all data lives in
 * disposable temporary directories. This is not the production journal.
 */
public final class JournalProcessRestartHarness {
    private static final String OPERATION = "stage-d-operation-001";
    private static final int CRASH_EXIT = 23;

    private JournalProcessRestartHarness() {}

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && "child-crash".equals(args[0])) {
            childCrash(Path.of(args[1]), Fault.valueOf(args[2]));
            return;
        }
        if (args.length > 0 && "child-recover".equals(args[0])) {
            System.out.println(recover(Path.of(args[1])));
            return;
        }

        int scenarios = 0;
        for (Fault fault : Fault.values()) {
            verifyCrashAndRepeatedRestart(fault);
            scenarios++;
        }
        System.out.println("JournalProcessRestartHarness: " + scenarios
                + " separate-process crash/restart scenarios passed.");
    }

    private static void verifyCrashAndRepeatedRestart(Fault fault) throws Exception {
        Path dir = Files.createTempDirectory("bgc-process-restart-");
        try {
            ProcessResult crashed = runChild("child-crash", dir.toString(), fault.name());
            check(crashed.exitCode == CRASH_EXIT,
                    fault + ": child must halt at the selected crash point; exit=" + crashed.exitCode
                            + " output=" + crashed.output);

            String first = runRecovery(dir);
            String second = runRecovery(dir);
            String expected = fault.expectedRecovery;
            check(expected.equals(first), fault + ": expected " + expected + " but got " + first);
            check(first.equals(second), fault + ": repeated restart must converge; "
                    + first + " != " + second);

            boolean effectExists = Files.exists(dir.resolve("simulated-effect.marker"));
            check(effectExists == fault.effectWritten,
                    fault + ": replay must not create or remove the simulated side-effect marker");
            if (effectExists) {
                byte[] marker = Files.readAllBytes(dir.resolve("simulated-effect.marker"));
                check(new String(marker, StandardCharsets.UTF_8).equals(OPERATION),
                        fault + ": side-effect marker remains byte-stable");
            }
            verifySnapshotBoundary(dir, fault);
        } finally {
            deleteTree(dir);
        }
    }

    private static void childCrash(Path dir, Fault fault) throws Exception {
        Files.createDirectories(dir);
        Path journal = dir.resolve("journal.log");
        if (fault == Fault.BEFORE_PREPARE) halt();
        if (fault == Fault.DURING_PREPARE_APPEND) {
            appendForced(journal, "PREPARE|");
            halt();
        }
        appendForced(journal, "PREPARE|" + OPERATION + "\n");
        if (fault == Fault.AFTER_PREPARE_FORCE) halt();

        if (fault.effectWritten) {
            Path marker = dir.resolve("simulated-effect.marker");
            try (FileChannel channel = FileChannel.open(marker,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                ByteBuffer data = StandardCharsets.UTF_8.encode(OPERATION);
                while (data.hasRemaining()) channel.write(data);
                channel.force(true);
            }
        }
        if (fault == Fault.AFTER_EFFECT_BEFORE_COMMIT) halt();
        if (fault == Fault.DURING_COMMIT_APPEND) {
            appendForced(journal, "COMMIT|");
            halt();
        }
        appendForced(journal, "COMMIT|" + OPERATION + "\n");
        if (fault == Fault.AFTER_COMMIT_FORCE) halt();
        if (fault == Fault.DURING_SNAPSHOT_REPLACEMENT) {
            writeForced(dir.resolve("snapshot.dat"), "SNAPSHOT|previous\n");
            writeForced(dir.resolve("snapshot.tmp"), "SNAPSHOT|" + OPERATION);
            halt();
        }
        if (fault == Fault.AFTER_VALIDATED_SNAPSHOT_REPLACEMENT_BEFORE_CLEANUP) {
            writeForced(dir.resolve("snapshot.dat"), "SNAPSHOT|previous\n");
            Path temp = dir.resolve("snapshot.tmp");
            writeForced(temp, "SNAPSHOT|" + OPERATION + "\n");
            String staged = Files.readString(temp, StandardCharsets.UTF_8);
            if (!("SNAPSHOT|" + OPERATION + "\n").equals(staged)) {
                throw new IOException("staged snapshot validation failed");
            }
            Files.move(temp, dir.resolve("snapshot.dat"),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            halt();
        }
        halt();
    }

    private static void verifySnapshotBoundary(Path dir, Fault fault) throws IOException {
        Path snapshot = dir.resolve("snapshot.dat");
        Path temp = dir.resolve("snapshot.tmp");
        if (fault == Fault.DURING_SNAPSHOT_REPLACEMENT) {
            check(Files.readString(snapshot, StandardCharsets.UTF_8).equals("SNAPSHOT|previous\n"),
                    "interrupted pre-replacement staging must preserve the previous snapshot");
            check(Files.exists(temp), "staged temporary snapshot must remain for diagnosis");
            check(Files.exists(dir.resolve("journal.log")),
                    "journal must remain until replacement is validated");
        } else if (fault == Fault.AFTER_VALIDATED_SNAPSHOT_REPLACEMENT_BEFORE_CLEANUP) {
            check(Files.readString(snapshot, StandardCharsets.UTF_8)
                            .equals("SNAPSHOT|" + OPERATION + "\n"),
                    "validated replacement snapshot must be visible after restart");
            check(!Files.exists(temp), "atomic replacement must consume the temporary snapshot");
            check(Files.exists(dir.resolve("journal.log")),
                    "journal must remain until post-replacement cleanup is authorized");
        }
    }

    private static void writeForced(Path path, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        try (FileChannel channel = FileChannel.open(path,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) channel.write(buffer);
            channel.force(true);
        }
    }

    private static String recover(Path dir) throws IOException {
        Path journal = dir.resolve("journal.log");
        if (!Files.exists(journal)) return "NO_OPERATION";
        byte[] bytes = Files.readAllBytes(journal);
        String content = new String(bytes, StandardCharsets.UTF_8);
        boolean prepare = false;
        boolean commit = false;
        int completeEnd = content.lastIndexOf('\n') + 1;
        String complete = content.substring(0, completeEnd);
        for (String line : complete.split("\n")) {
            if (line.isEmpty()) continue;
            if (("PREPARE|" + OPERATION).equals(line)) {
                prepare = true;
            } else if (("COMMIT|" + OPERATION).equals(line)) {
                if (!prepare) throw new IOException("COMMIT without PREPARE");
                commit = true;
            } else {
                throw new IOException("invalid complete journal record");
            }
        }
        // Any non-newline-terminated suffix is a simulated torn final append.
        if (!prepare) return "NO_OPERATION";
        if (commit) return "COMMITTED";
        return Files.exists(dir.resolve("simulated-effect.marker"))
                ? "AMBIGUOUS_RECONCILIATION" : "PENDING_RECONCILIATION";
    }

    private static String runRecovery(Path dir) throws Exception {
        ProcessResult result = runChild("child-recover", dir.toString());
        check(result.exitCode == 0, "recovery child failed: " + result.output);
        return result.output.trim();
    }

    private static ProcessResult runChild(String... childArgs) throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
        List<String> command = new ArrayList<>();
        command.add(java.toString());
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add(JournalProcessRestartHarness.class.getName());
        command.addAll(List.of(childArgs));

        Path outputFile = Files.createTempFile("bgc-child-process-", ".log");
        Process process = null;
        try {
            process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .redirectOutput(outputFile.toFile())
                    .start();

            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
                String output = Files.readString(outputFile, StandardCharsets.UTF_8);
                throw new IOException("child process timed out after 30 seconds: "
                        + String.join(" ", command) + "\\n" + output);
            }

            int exit = process.exitValue();
            String output = Files.readString(outputFile, StandardCharsets.UTF_8);
            return new ProcessResult(exit, output);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
            Files.deleteIfExists(outputFile);
        }
    }

    private static void appendForced(Path path, String record) throws IOException {
        byte[] bytes = record.getBytes(StandardCharsets.UTF_8);
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.CREATE,
                StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) channel.write(buffer);
            channel.force(true);
        }
    }

    private static void halt() {
        System.out.flush();
        System.err.flush();
        Runtime.getRuntime().halt(CRASH_EXIT);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (var paths = Files.walk(root)) {
            paths.sorted((a, b) -> b.compareTo(a)).forEach(path -> {
                try { Files.deleteIfExists(path); }
                catch (IOException e) { throw new RuntimeException(e); }
            });
        }
    }

    private enum Fault {
        BEFORE_PREPARE("NO_OPERATION", false),
        DURING_PREPARE_APPEND("NO_OPERATION", false),
        AFTER_PREPARE_FORCE("PENDING_RECONCILIATION", false),
        AFTER_EFFECT_BEFORE_COMMIT("AMBIGUOUS_RECONCILIATION", true),
        DURING_COMMIT_APPEND("AMBIGUOUS_RECONCILIATION", true),
        AFTER_COMMIT_FORCE("COMMITTED", true),
        DURING_SNAPSHOT_REPLACEMENT("COMMITTED", true),
        AFTER_VALIDATED_SNAPSHOT_REPLACEMENT_BEFORE_CLEANUP("COMMITTED", true);

        private final String expectedRecovery;
        private final boolean effectWritten;

        Fault(String expectedRecovery, boolean effectWritten) {
            this.expectedRecovery = expectedRecovery;
            this.effectWritten = effectWritten;
        }
    }

    private static final class ProcessResult {
        private final int exitCode;
        private final String output;
        private ProcessResult(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }
}
