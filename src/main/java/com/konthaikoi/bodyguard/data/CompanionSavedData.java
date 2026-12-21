package com.konthaikoi.bodyguard.data;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Server-authoritative persistent store for companion profiles. */
public final class CompanionSavedData extends SavedData {
    private static final String DATA_NAME = "bodyguard_companion_profiles";
    private static final int MAX_PENDING_INVITATIONS = 128;
    private final Map<UUID, CompanionProfile> profiles = new HashMap<>();
    private final Map<UUID, Invitation> invitations = new HashMap<>();

    public record Invitation(UUID inviteId, UUID companionId, UUID inviterId, UUID inviteeId,
                             CompanionRole role, boolean ownershipTransfer, long expiresAtGameTime) {
        public Invitation {
            if (inviteId == null || companionId == null || inviterId == null || inviteeId == null
                    || role == null || (ownershipTransfer ? role != CompanionRole.OWNER : role == CompanionRole.OWNER)
                    || expiresAtGameTime < 0L) {
                throw new IllegalArgumentException("Invalid Companion invitation");
            }
        }
    }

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

    public Invitation getInvitation(UUID inviteId) {
        return invitations.get(inviteId);
    }

    public boolean addInvitation(Invitation invitation) {
        if (invitation == null || invitations.size() >= MAX_PENDING_INVITATIONS
                || invitations.containsKey(invitation.inviteId())) return false;
        invitations.put(invitation.inviteId(), invitation);
        setDirty();
        return true;
    }

    public boolean removeInvitation(UUID inviteId) {
        if (inviteId == null || invitations.remove(inviteId) == null) return false;
        setDirty();
        return true;
    }

    public void pruneExpiredInvitations(long gameTime) {
        if (invitations.values().removeIf(invitation -> invitation.expiresAtGameTime() <= gameTime)) {
            setDirty();
        }
    }

    public boolean hasPendingInvitation(UUID companionId, UUID inviteeId) {
        return invitations.values().stream().anyMatch(invitation ->
                invitation.companionId().equals(companionId) && invitation.inviteeId().equals(inviteeId));
    }

    public List<Invitation> getInvitations() {
        return List.copyOf(invitations.values());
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
        ListTag pending = new ListTag();
        for (Invitation invitation : invitations.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("InviteId", invitation.inviteId());
            entry.putUUID("CompanionId", invitation.companionId());
            entry.putUUID("InviterId", invitation.inviterId());
            entry.putUUID("InviteeId", invitation.inviteeId());
            entry.putString("Role", invitation.role().name());
            entry.putBoolean("OwnershipTransfer", invitation.ownershipTransfer());
            entry.putLong("ExpiresAtGameTime", invitation.expiresAtGameTime());
            pending.add(entry);
        }
        tag.put("Invitations", pending);
        return tag;
    }

    public static CompanionSavedData load(CompoundTag tag) {
        CompanionSavedData data = new CompanionSavedData();
        ListTag list = tag.getList("Profiles", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag profileTag = list.getCompound(i);
            // A missing identity must not collapse unrelated records onto the zero UUID.
            if (!profileTag.hasUUID("CompanionId")) continue;
            try {
                CompanionProfile profile = CompanionProfile.load(profileTag);
                data.profiles.putIfAbsent(profile.getCompanionId(), profile);
            } catch (IllegalArgumentException ignored) {
                // One corrupt profile must not prevent the rest of the world data from loading.
            }
        }
        ListTag pending = tag.getList("Invitations", Tag.TAG_COMPOUND);
        for (int i = 0; i < pending.size() && data.invitations.size() < MAX_PENDING_INVITATIONS; i++) {
            CompoundTag entry = pending.getCompound(i);
            if (!entry.hasUUID("InviteId") || !entry.hasUUID("CompanionId")
                    || !entry.hasUUID("InviterId") || !entry.hasUUID("InviteeId")) continue;
            CompanionRole role = CompanionRole.fromId(entry.getString("Role"));
            try {
                Invitation invitation = new Invitation(entry.getUUID("InviteId"),
                        entry.getUUID("CompanionId"), entry.getUUID("InviterId"),
                        entry.getUUID("InviteeId"), role, entry.getBoolean("OwnershipTransfer"), entry.getLong("ExpiresAtGameTime"));
                data.invitations.putIfAbsent(invitation.inviteId(), invitation);
            } catch (IllegalArgumentException ignored) {
                // Invalid legacy/corrupt invitations are dropped; profiles remain available.
            }
        }
        return data;
    }
}
