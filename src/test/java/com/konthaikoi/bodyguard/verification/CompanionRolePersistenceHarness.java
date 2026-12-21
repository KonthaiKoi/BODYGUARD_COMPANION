package com.konthaikoi.bodyguard.verification;

import com.konthaikoi.bodyguard.data.CompanionRole;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source regression gate for persisted role model and schema migration. */
public final class CompanionRolePersistenceHarness {
    private CompanionRolePersistenceHarness() {}

    public static void main(String[] args) throws IOException {
        String profile = read("src/main/java/com/konthaikoi/bodyguard/data/CompanionProfile.java");
        String codec = read("src/main/java/com/konthaikoi/bodyguard/persistence/LifecycleSnapshotCodec.java");
        String role = read("src/main/java/com/konthaikoi/bodyguard/data/CompanionRole.java");
        String lifecycleTests = read("src/test/java/com/konthaikoi/bodyguard/verification/LifecycleSnapshotCodecHarness.java");

        require(profile, "MAX_AUTHORIZED_MEMBERS = 24", "bounded authorized-member list");
        require(profile, "getRole(UUID playerId)", "role lookup with implicit owner");
        require(profile, "playerId.equals(ownerId)", "prevent owner from being stored as a secondary member");
        require(profile, "authorizedMembers.remove(ownerId)", "remove newly promoted owner from member list");
        require(profile, "tag.put(\"AuthorizedMembers\", memberTags)", "NBT member persistence");
        require(profile, "profile.authorizedMembers.size() < MAX_AUTHORIZED_MEMBERS", "bounded NBT restore");
        require(codec, "private static final int VERSION = 11", "versioned role, queued work-order and permanent corpse schema");
        require(codec, "snapshot.authorizedMembers().size()", "journal member count");
        require(codec, "if (version >= 8)", "old journal compatibility");
        require(codec, "memberCount > CompanionProfile.MAX_AUTHORIZED_MEMBERS", "bounded journal decoder");
        require(codec, "members.putIfAbsent(playerId, role) != null", "reject duplicate member identities");
        require(role, "OWNER", "owner role");
        require(role, "MANAGER", "manager role");
        require(role, "MEMBER", "member role");
        require(role, "VIEWER", "viewer role");
        require(role, "canManage()", "manager capability");
        require(role, "canUseEverydayCommands()", "member capability");
        require(lifecycleTests, "authorizedMembersPersistAcrossNbtAndJournal()", "role NBT and journal round-trip test");
        require(lifecycleTests, "legacyVersionSevenSnapshotDefaultsMembers()", "legacy snapshot migration test");

        if (CompanionRole.fromId("not_a_role") != null
                || CompanionRole.fromId("VIEWER") != CompanionRole.VIEWER
                || !CompanionRole.MANAGER.canManage()
                || CompanionRole.MEMBER.canManage()
                || !CompanionRole.MEMBER.canUseEverydayCommands()
                || CompanionRole.VIEWER.canUseEverydayCommands()) {
            throw new AssertionError("Role parser/capability contract changed unexpectedly.");
        }
        System.out.println("CompanionRolePersistenceHarness: role model, bounds and migrations passed.");
    }

    private static String read(String relative) throws IOException {
        return Files.readString(Path.of(relative), StandardCharsets.UTF_8);
    }

    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing " + label + ": " + fragment);
    }
}
