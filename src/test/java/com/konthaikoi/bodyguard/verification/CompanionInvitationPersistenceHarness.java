package com.konthaikoi.bodyguard.verification;

import com.konthaikoi.bodyguard.data.CompanionRole;
import com.konthaikoi.bodyguard.data.CompanionSavedData;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Runtime NBT round-trip test for bounded role and ownership invitations. */
public final class CompanionInvitationPersistenceHarness {
    private CompanionInvitationPersistenceHarness() {}

    public static void main(String[] args) {
        CompanionSavedData data = new CompanionSavedData();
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
        CompanionSavedData decoded = CompanionSavedData.load(encoded);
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
