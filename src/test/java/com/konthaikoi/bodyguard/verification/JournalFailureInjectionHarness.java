package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Test-only model of the Stage B append/force failure matrix.
 * It does not implement or write the production Companion journal.
 */
public final class JournalFailureInjectionHarness {
    private JournalFailureInjectionHarness() {}

    public static void main(String[] args) throws Exception {
        int scenarios = 0;
        for (Fault fault : Fault.values()) {
            verifyFailureBlocksMutationAndPreventsSideEffect(fault);
            scenarios++;
        }
        verifySuccessfulPrepareAllowsSideEffect();
        scenarios++;
        System.out.println("JournalFailureInjectionHarness: " + scenarios + " scenarios passed.");
    }

    private static void verifyFailureBlocksMutationAndPreventsSideEffect(Fault fault) throws Exception {
        FakeStorage storage = new FakeStorage(fault);
        ProbeCoordinator coordinator = new ProbeCoordinator(storage);
        boolean[] sideEffect = {false};

        try {
            coordinator.prepareThenApply(() -> sideEffect[0] = true);
            throw new AssertionError("expected injected failure at " + fault);
        } catch (IOException expected) {
            if (!expected.getMessage().contains(fault.name())) {
                throw new AssertionError("failure stage not identified for " + fault, expected);
            }
        }

        if (sideEffect[0]) throw new AssertionError("side effect ran after " + fault);
        if (!coordinator.isBlocked()) throw new AssertionError("coordinator not blocked after " + fault);

        int callsAfterFailure = storage.calls.size();
        try {
            coordinator.prepareThenApply(() -> {
                throw new AssertionError("blocked retry must not run side effect");
            });
            throw new AssertionError("conflicting mutation was not rejected after " + fault);
        } catch (IOException expected) {
            if (!expected.getMessage().contains("blocked")) throw expected;
        }
        if (storage.calls.size() != callsAfterFailure) {
            throw new AssertionError("storage touched after coordinator entered blocked state");
        }
    }

    private static void verifySuccessfulPrepareAllowsSideEffect() throws Exception {
        FakeStorage storage = new FakeStorage(null);
        ProbeCoordinator coordinator = new ProbeCoordinator(storage);
        boolean[] sideEffect = {false};
        coordinator.prepareThenApply(() -> sideEffect[0] = true);
        if (!sideEffect[0]) throw new AssertionError("side effect did not run after successful force");
        if (coordinator.isBlocked()) throw new AssertionError("successful operation unexpectedly blocked");
        int force = storage.calls.indexOf("force");
        int close = storage.calls.indexOf("close");
        if (force < 0 || close < 0 || force > close) {
            throw new AssertionError("force must complete before close");
        }
    }

    private enum Fault {
        ROTATION, BEFORE_OPEN, AFTER_OPEN, PARTIAL_WRITE, BEFORE_FORCE, FORCE, CLOSE
    }

    @FunctionalInterface
    private interface SideEffect { void run(); }

    private interface Storage {
        void rotate() throws IOException;
        void open() throws IOException;
        void write(byte[] bytes) throws IOException;
        void force() throws IOException;
        void close() throws IOException;
    }

    private static final class ProbeCoordinator {
        private final Storage storage;
        private boolean blocked;

        private ProbeCoordinator(Storage storage) { this.storage = storage; }

        private void prepareThenApply(SideEffect sideEffect) throws IOException {
            if (blocked) throw new IOException("coordinator blocked after ambiguous storage failure");
            boolean opened = false;
            IOException failure = null;
            try {
                storage.rotate();
                storage.open();
                opened = true;
                storage.write(new byte[] {1, 2, 3, 4});
                storage.force();
            } catch (IOException e) {
                failure = e;
            } finally {
                if (opened) {
                    try {
                        storage.close();
                    } catch (IOException closeFailure) {
                        if (failure == null) failure = closeFailure;
                        else failure.addSuppressed(closeFailure);
                    }
                }
            }
            if (failure != null) {
                blocked = true;
                throw failure;
            }
            sideEffect.run();
        }

        private boolean isBlocked() { return blocked; }
    }

    private static final class FakeStorage implements Storage {
        private final Fault fault;
        private final List<String> calls = new ArrayList<>();
        private boolean opened;

        private FakeStorage(Fault fault) { this.fault = fault; }

        private void fail(Fault point) throws IOException {
            if (fault == point) throw new IOException("injected " + point.name());
        }

        @Override public void rotate() throws IOException {
            calls.add("rotate");
            fail(Fault.ROTATION);
        }

        @Override public void open() throws IOException {
            calls.add("open");
            fail(Fault.BEFORE_OPEN);
            opened = true;
        }

        @Override public void write(byte[] bytes) throws IOException {
            if (!opened) throw new IOException("write before open");
            calls.add("write");
            fail(Fault.AFTER_OPEN);
            if (fault == Fault.PARTIAL_WRITE) {
                calls.add("partial-write");
                throw new IOException("injected " + Fault.PARTIAL_WRITE.name());
            }
            calls.add("all-bytes-written");
        }

        @Override public void force() throws IOException {
            calls.add("before-force");
            fail(Fault.BEFORE_FORCE);
            calls.add("force");
            fail(Fault.FORCE);
        }

        @Override public void close() throws IOException {
            calls.add("close");
            opened = false;
            fail(Fault.CLOSE);
        }
    }
}
