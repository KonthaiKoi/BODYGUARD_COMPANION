package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * Static source guard for dedicated-server classloading boundaries.
 * It confines obvious client-only package references to the client package
 * and requires the renderer subscriber to be Dist.CLIENT. Dedicated-server
 * startup CI remains a separate runtime smoke test; this is not a proof of
 * every possible transitive classloading path.
 */
public final class DedicatedServerClassloadingGateHarness {
    private static final Path SOURCE_ROOT = Path.of("src", "main", "java");
    private static final Path CLIENT_ROOT = SOURCE_ROOT.resolve(
            Path.of("com", "konthaikoi", "bodyguard", "client"));
    private static final Path RENDERER = CLIENT_ROOT.resolve("BodyguardRenderer.java");
    private static final Path MOD_ENTRY = SOURCE_ROOT.resolve(
            Path.of("com", "konthaikoi", "bodyguard", "BodyguardCompanion.java"));
    private static final List<String> CLIENT_ONLY_REFERENCES = List.of(
            "net.minecraft.client.",
            "net.minecraftforge.client.",
            "com.mojang.blaze3d."
    );

    private DedicatedServerClassloadingGateHarness() {}

    public static void main(String[] args) throws IOException {
        if (!Files.isDirectory(SOURCE_ROOT) || !Files.isRegularFile(RENDERER)
                || !Files.isRegularFile(MOD_ENTRY)) {
            throw new IOException("Cannot locate expected source files under " + SOURCE_ROOT);
        }

        List<Path> javaFiles;
        try (Stream<Path> paths = Files.walk(SOURCE_ROOT)) {
            javaFiles = paths.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .toList();
        }
        if (javaFiles.isEmpty()) throw new IOException("No production Java files found.");

        for (Path path : javaFiles) {
            if (path.startsWith(CLIENT_ROOT)) continue;
            String source = Files.readString(path, StandardCharsets.UTF_8);
            for (String reference : CLIENT_ONLY_REFERENCES) {
                if (source.contains(reference)) {
                    throw new AssertionError(path + " references client-only API " + reference
                            + " outside the client package.");
                }
            }
            if (source.contains("BodyguardRenderer")) {
                throw new AssertionError(path + " directly references BodyguardRenderer.");
            }
        }

        String renderer = Files.readString(RENDERER, StandardCharsets.UTF_8);
        require(renderer.contains("@Mod.EventBusSubscriber"),
                "renderer must use a Forge event subscriber");
        require(renderer.contains("value = Dist.CLIENT"),
                "renderer subscriber must be restricted to Dist.CLIENT");
        require(renderer.contains("EntityRenderersEvent.RegisterRenderers"),
                "renderer registration hook is missing");

        String entry = Files.readString(MOD_ENTRY, StandardCharsets.UTF_8);
        require(!entry.contains("BodyguardRenderer"),
                "common mod entry point must not resolve the client renderer");

        System.out.println("DedicatedServerClassloadingGateHarness: scanned "
                + javaFiles.size() + " production Java files; obvious client-only references "
                + "are confined to the client package and renderer registration is Dist.CLIENT.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
