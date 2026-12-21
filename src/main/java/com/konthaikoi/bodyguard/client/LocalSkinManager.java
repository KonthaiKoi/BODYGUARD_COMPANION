package com.konthaikoi.bodyguard.client;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.regex.Pattern;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraftforge.fml.loading.FMLPaths;

/**
 * Per-client offline skin overrides.
 *
 * Only a PNG file name and Companion entity UUID are stored in the local client
 * config. Skin pixels never go through packets, server NBT, chat, or logs.
 */
public final class LocalSkinManager {
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    private static final long MAX_FILE_BYTES = 1_048_576L;
    private static final Map<UUID, ResourceLocation> LOADED_TEXTURES = new HashMap<>();
    private static final Properties ASSIGNMENTS = new Properties();
    private static boolean loaded;

    private LocalSkinManager() {}

    private static Path skinDirectory() {
        return FMLPaths.CONFIGDIR.get().resolve(BodyguardCompanion.MOD_ID).resolve("skins");
    }

    private static Path assignmentFile() {
        return FMLPaths.CONFIGDIR.get().resolve(BodyguardCompanion.MOD_ID).resolve("local_skins.properties");
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            Files.createDirectories(skinDirectory());
            Path file = assignmentFile();
            if (Files.isRegularFile(file)) {
                try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    ASSIGNMENTS.load(reader);
                }
            }
        } catch (IOException ignored) {
            // Missing or unreadable local config means the default/online skin is used.
        }
    }

    private static String normalizeName(String raw) {
        if (raw == null) return null;
        String name = raw.strip();
        if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".png")) {
            name = name.substring(0, name.length() - 4);
        }
        if (!SAFE_NAME.matcher(name).matches() || name.equals(".") || name.equals("..")) return null;
        return name;
    }

    private static Path resolveSkinFile(String name) {
        Path directory = skinDirectory().toAbsolutePath().normalize();
        Path file = directory.resolve(name + ".png").normalize();
        if (!directory.equals(file.getParent())) return null;
        return file;
    }

    private static ResourceLocation textureId(UUID entityId) {
        return new ResourceLocation(BodyguardCompanion.MOD_ID,
                "local_skins/" + entityId.toString().replace("-", ""));
    }

    private static void releaseTexture(UUID entityId) {
        ResourceLocation old = LOADED_TEXTURES.remove(entityId);
        if (old != null) Minecraft.getInstance().getTextureManager().release(old);
    }

    private static ResourceLocation loadTexture(UUID entityId, String name) {
        Path file = resolveSkinFile(name);
        if (file == null || !Files.isRegularFile(file)) return null;
        try {
            // Apply() validates file size before loading, but getTexture() also
            // reaches this method after a restart. Keep the limit here so lazy
            // reloads cannot bypass the PNG size guard.
            long size = Files.size(file);
            if (size <= 0 || size > MAX_FILE_BYTES) return null;
            try (InputStream input = Files.newInputStream(file)) {
                NativeImage image = NativeImage.read(input);
                if (image.getWidth() != 64 || image.getHeight() != 64) {
                    image.close();
                    return null;
                }
                ResourceLocation id = textureId(entityId);
                releaseTexture(entityId);
                Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(image));
                LOADED_TEXTURES.put(entityId, id);
                return id;
            }
        } catch (IOException | RuntimeException failure) {
            return null;
        }
    }

    private static void saveAssignments() throws IOException {
        Path file = assignmentFile();
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
            ASSIGNMENTS.store(writer, "Local Bodyguard Companion skin choices; never uploaded");
        }
        try {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Applies a local 64x64 PNG without making any network request. */
    public static Component apply(UUID entityId, String rawName) {
        if (entityId == null) return Component.translatable("bodyguard_companion.local_skin.invalid");
        String name = normalizeName(rawName);
        if (name == null) return Component.translatable("bodyguard_companion.local_skin.invalid_name");
        ensureLoaded();
        Path file = resolveSkinFile(name);
        if (file == null || !Files.isRegularFile(file)) {
            return Component.translatable("bodyguard_companion.local_skin.missing");
        }
        try {
            long size = Files.size(file);
            if (size <= 0 || size > MAX_FILE_BYTES) {
                return Component.translatable("bodyguard_companion.local_skin.too_large");
            }
            ResourceLocation texture = loadTexture(entityId, name);
            if (texture == null) {
                return Component.translatable("bodyguard_companion.local_skin.invalid_png");
            }
            ASSIGNMENTS.setProperty(entityId.toString(), name);
            saveAssignments();
            return Component.translatable("bodyguard_companion.local_skin.applied");
        } catch (IOException failure) {
            return Component.translatable("bodyguard_companion.local_skin.error");
        }
    }

    /** Returns a cached local texture, loading it lazily after a client restart. */
    public static ResourceLocation getTexture(UUID entityId) {
        if (entityId == null) return null;
        ensureLoaded();
        ResourceLocation cached = LOADED_TEXTURES.get(entityId);
        if (cached != null) return cached;
        String name = ASSIGNMENTS.getProperty(entityId.toString());
        return name == null ? null : loadTexture(entityId, name);
    }

    public static void reset(UUID entityId) {
        if (entityId == null) return;
        ensureLoaded();
        ASSIGNMENTS.remove(entityId.toString());
        releaseTexture(entityId);
        try {
            saveAssignments();
        } catch (IOException ignored) {
            // Reset still takes effect for this session even if persistence fails.
        }
    }

    public static Component openSkinFolder() {
        try {
            Files.createDirectories(skinDirectory());
            Util.getPlatform().openFile(skinDirectory().toFile());
            return Component.translatable("bodyguard_companion.local_skin.folder_opened");
        } catch (RuntimeException | IOException failure) {
            return Component.translatable("bodyguard_companion.local_skin.folder_error");
        }
    }
}
