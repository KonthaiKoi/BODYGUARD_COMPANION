package com.konthaikoi.bodyguard.verification;

import com.konthaikoi.bodyguard.data.CompanionRole;
import com.konthaikoi.bodyguard.data.CompanionProfile;
import com.konthaikoi.bodyguard.data.CompanionSavedData;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/** Runtime NBT round-trip test for bounded role and ownership invitations. */
public final class CompanionInvitationPersistenceHarness {
    private CompanionInvitationPersistenceHarness() {}

    public static void main(String[] args) {
        CompanionSavedData data = new CompanionSavedData();
        UUID profileId = UUID.randomUUID();
        CompanionProfile stableProfile = new CompanionProfile(profileId, UUID.randomUUID());
        stableProfile.setDisplayName("Stable Companion");
        data.putProfile(stableProfile);
        UUID inviteId = UUID.randomUUID();
        UUID companionId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID inviteeId = UUID.randomUUID();
        CompanionSavedData.Invitation roleInvite = new CompanionSavedData.Invitation(
                inviteId, companionId, ownerId, inviteeId, CompanionRole.MANAGER, false, 100L);
        check(data.addInvitation(roleInvite), "role invitation should be stored");

        UUID transferId = UUID.randomUUID();
        CompanionSavedData.Invitation transferInvite = new CompanionSavedData.Invitation(
                transferId, companionId, ownerId, UUID.randomUUID(), CompanionRole.OWNER, true, 200L);
        check(data.addInvitation(transferInvite), "ownership transfer invitation should be stored");

        CompoundTag encoded = data.save(new CompoundTag());
        ListTag profileTags = encoded.getList("Profiles", net.minecraft.nbt.Tag.TAG_COMPOUND);
        profileTags.add(new CompoundTag()); // Missing CompanionId must be ignored.
        CompoundTag duplicateProfile = stableProfile.save();
        duplicateProfile.putString("DisplayName", "Corrupt duplicate");
        profileTags.add(duplicateProfile);
        CompanionSavedData decoded = CompanionSavedData.load(encoded);
        check(decoded.getProfiles().size() == 1, "malformed profile IDs must not create a zero-UUID profile");
        check("Stable Companion".equals(decoded.getProfile(profileId).getDisplayName()),
                "duplicate profile IDs must not overwrite the first valid record");
        CompoundTag damagedLocation = stableProfile.save();
        damagedLocation.putString("Dimension", "not a valid dimension id");
        damagedLocation.putDouble("LastX", Double.NaN);
        damagedLocation.putDouble("LastY", Double.POSITIVE_INFINITY);
        damagedLocation.putDouble("LastZ", Double.NEGATIVE_INFINITY);
        CompanionProfile sanitized = CompanionProfile.load(damagedLocation);
        check("minecraft:overworld".equals(sanitized.getDimension()),
                "invalid dimension IDs must fall back to the safe default");
        check(Double.isFinite(sanitized.getLastX()) && Double.isFinite(sanitized.getLastY())
                        && Double.isFinite(sanitized.getLastZ()),
                "non-finite saved coordinates must never reach spawn logic");
        damagedLocation.putDouble("LastX", 30_000_001.0D);
        damagedLocation.putDouble("LastY", 5000.0D);
        damagedLocation.putDouble("LastZ", -30_000_001.0D);
        CompanionProfile outOfBounds = CompanionProfile.load(damagedLocation);
        check(outOfBounds.getLastX() == 0.0D && outOfBounds.getLastY() == 0.0D
                        && outOfBounds.getLastZ() == 0.0D,
                "out-of-world coordinates must be reset before lifecycle snapshots are created");
        check(roleInvite.equals(decoded.getInvitation(inviteId)),
                "role invitations must survive SavedData serialization");
        check(transferInvite.equals(decoded.getInvitation(transferId)),
                "ownership invitations must survive SavedData serialization");
        decoded.pruneExpiredInvitations(100L);
        check(decoded.getInvitation(inviteId) == null, "invitations expire at their deadline");
        check(decoded.getInvitation(transferId) != null, "later invitations remain pending");

        CompanionSavedData bounded = new CompanionSavedData();
        for (int i = 0; i < 128; i++) {
            check(bounded.addInvitation(new CompanionSavedData.Invitation(
                    UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                    CompanionRole.VIEWER, false, 1000L)), "invitation capacity should accept the first 128");
        }
        check(!bounded.addInvitation(new CompanionSavedData.Invitation(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                CompanionRole.VIEWER, false, 1000L)), "invitation store must reject entries over its fixed bound");

        System.out.println("CompanionInvitationPersistenceHarness: NBT round-trip, expiry and bounds passed.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
