package com.konthaikoi.bodyguard.data;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Server-authoritative persistent store for companion profiles. */
public final class CompanionSavedData extends SavedData {
    private static final String DATA_NAME = "bodyguard_companion_profiles";
    private final Map<UUID, CompanionProfile> profiles = new HashMap<>();

    public static CompanionSavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(CompanionSavedData::load, CompanionSavedData::new, DATA_NAME);
    }

    public CompanionProfile getProfile(UUID companionId) {
        return profiles.get(companionId);
    }

    public Collection<CompanionProfile> getProfiles() {
        return profiles.values();
    }

    public void putProfile(CompanionProfile profile) {
        profiles.put(profile.getCompanionId(), profile);
        setDirty();
    }

    public void removeProfile(UUID companionId) {
        if (profiles.remove(companionId) != null) setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (CompanionProfile profile : profiles.values()) {
            list.add(profile.save());
        }
        tag.put("Profiles", list);
        return tag;
    }

    public static CompanionSavedData load(CompoundTag tag) {
        CompanionSavedData data = new CompanionSavedData();
        ListTag list = tag.getList("Profiles", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompanionProfile profile = CompanionProfile.load(list.getCompound(i));
            data.profiles.put(profile.getCompanionId(), profile);
        }
        return data;
    }
}
