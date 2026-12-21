package com.konthaikoi.bodyguard.data;

import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.StringTag;
import com.konthaikoi.bodyguard.data.CompanionFoodPolicy;
import com.konthaikoi.bodyguard.persistence.LifecycleSnapshotCodec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/** Persistent server-side identity, behavior and lifecycle metadata for one Companion. */
public final class CompanionProfile {
    public static final String DEFAULT_DISPLAY_NAME = "Bodyguard";
    public static final int MAX_DISPLAY_NAME_LENGTH = 32;
    public static final int MAX_AUTHORIZED_MEMBERS = 24;
    public static final int MAX_QUEUED_WORK_ORDERS = 8;

    private final UUID companionId;
    private UUID ownerId;
    private long entityGeneration;
    private UUID activeEntityId;
    private CompanionMode mode = CompanionMode.FOLLOW_OWNER;
    private UUID followTargetId;
    private CompanionLifecycleState lifecycleState = CompanionLifecycleState.PARKED;
    private String dimension = "minecraft:overworld";
    private double lastX;
    private double lastY;
    private double lastZ;
    private String displayName = DEFAULT_DISPLAY_NAME;
    private UUID skinSourceId;
    private int followDistance = 5;
    private int workRadius = 12;
    private CompanionWorkOrder workOrder = CompanionWorkOrder.NONE;
    private String pickupItemId = "";
    private CompanionFoodPolicy foodPolicy = CompanionFoodPolicy.AUTOMATIC;
    private final Map<UUID, CompanionRole> authorizedMembers = new LinkedHashMap<>();
    private final List<CompanionWorkOrder> queuedWorkOrders = new ArrayList<>();
    private CompoundTag loadout = new CompoundTag();
    private CompoundTag corpseRecords = new CompoundTag();

    public CompanionProfile(UUID companionId, UUID ownerId) {
        if (companionId == null) throw new IllegalArgumentException("companionId is required");
        this.companionId = companionId;
        this.ownerId = ownerId;
        this.entityGeneration = 0L;
        if (ownerId == null) this.lifecycleState = CompanionLifecycleState.ERROR;
    }

    public UUID getCompanionId() { return companionId; }
    public UUID getOwnerId() { return ownerId; }
    public long getEntityGeneration() { return entityGeneration; }
    public UUID getActiveEntityId() { return activeEntityId; }
    public CompanionMode getMode() { return mode; }
    public void setMode(CompanionMode mode) { this.mode = mode == null ? CompanionMode.FOLLOW_OWNER : mode; }
    public UUID getFollowTargetId() { return followTargetId; }
    public void setFollowTargetId(UUID followTargetId) { this.followTargetId = followTargetId; }
    public CompanionLifecycleState getLifecycleState() { return lifecycleState; }
    public void setLifecycleState(CompanionLifecycleState state) {
        this.lifecycleState = state == null ? CompanionLifecycleState.ERROR : state;
    }
    public String getDimension() { return dimension; }
    public double getLastX() { return lastX; }
    public double getLastY() { return lastY; }
    public double getLastZ() { return lastZ; }
    public String getDisplayName() { return displayName; }
    public UUID getSkinSourceId() { return skinSourceId; }
    public int getFollowDistance() { return followDistance; }
    public int getWorkRadius() { return workRadius; }
    public CompanionWorkOrder getWorkOrder() { return workOrder; }
    public List<CompanionWorkOrder> getQueuedWorkOrders() { return List.copyOf(queuedWorkOrders); }
    public boolean enqueueWorkOrder(CompanionWorkOrder order) {
        if (order == null || order == CompanionWorkOrder.NONE
                || queuedWorkOrders.size() >= MAX_QUEUED_WORK_ORDERS) return false;
        queuedWorkOrders.add(order);
        return true;
    }
    public CompanionWorkOrder pollQueuedWorkOrder() {
        return queuedWorkOrders.isEmpty() ? null : queuedWorkOrders.remove(0);
    }
    public void clearQueuedWorkOrders() { queuedWorkOrders.clear(); }
    public void setQueuedWorkOrders(List<CompanionWorkOrder> orders) {
        queuedWorkOrders.clear();
        if (orders == null) return;
        for (CompanionWorkOrder order : orders) {
            if (queuedWorkOrders.size() >= MAX_QUEUED_WORK_ORDERS) break;
            if (order != null && order != CompanionWorkOrder.NONE) queuedWorkOrders.add(order);
        }
    }
    public String getPickupItemId() { return pickupItemId; }
    public CompanionFoodPolicy getFoodPolicy() { return foodPolicy; }
    public void setFoodPolicy(CompanionFoodPolicy policy) {
        this.foodPolicy = policy == null ? CompanionFoodPolicy.AUTOMATIC : policy;
    }
    public CompoundTag getLoadout() { return loadout.copy(); }
    public void setLoadout(CompoundTag loadout) { this.loadout = loadout == null ? new CompoundTag() : loadout.copy(); }
    public UUID getCorpseId() {
        return UUID.nameUUIDFromBytes((companionId.toString() + ":" + entityGeneration)
                .getBytes(StandardCharsets.UTF_8));
    }
    public CompoundTag getCorpseRecord(UUID corpseId) {
        return corpseId == null || !corpseRecords.contains(corpseId.toString(), 10)
                ? null : corpseRecords.getCompound(corpseId.toString()).copy();
    }
    public CompoundTag getCorpseRecords() { return corpseRecords.copy(); }
    public void putCorpseRecord(UUID corpseId, CompoundTag record) {
        if (corpseId == null || record == null) throw new IllegalArgumentException("Corpse identity and record are required");
        corpseRecords.put(corpseId.toString(), record.copy());
    }
    public void setCorpseRecordItems(UUID corpseId, CompoundTag items) {
        CompoundTag record = getCorpseRecord(corpseId);
        if (record == null || items == null) throw new IllegalArgumentException("Unknown corpse record");
        record.put("Items", items.copy());
        boolean empty = items.getList("CompanionInventory", net.minecraft.nbt.Tag.TAG_COMPOUND).isEmpty();
        for (String key : List.of("Equipment_MAINHAND", "Equipment_OFFHAND", "Equipment_HEAD",
                "Equipment_CHEST", "Equipment_LEGS", "Equipment_FEET")) {
            if (items.contains(key, 10)) empty = false;
        }
        record.putString("State", empty ? "EMPTY" : "AVAILABLE");
        corpseRecords.put(corpseId.toString(), record);
    }
    public void setWorkOrder(CompanionWorkOrder order) {
        this.workOrder = order == null ? CompanionWorkOrder.NONE : order;
        if (this.workOrder != CompanionWorkOrder.COLLECT_ITEMS) pickupItemId = "";
    }
    public void setPickupItemId(String itemId) {
        String value = itemId == null ? "" : itemId.strip();
        if (value.length() > 256 || value.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid pickup item ID");
        pickupItemId = value;
    }
    public void setFollowDistance(int distance) {
        if (distance < 3 || distance > 128) {
            throw new IllegalArgumentException("Follow distance must be between 3 and 128 blocks");
        }
        this.followDistance = distance;
    }
    public void setWorkRadius(int radius) {
        if (radius < 4 || radius > 16) throw new IllegalArgumentException("Work radius must be 4..16");
        this.workRadius = radius;
    }

    public void setDisplayName(String displayName) {
        String normalized = displayName == null ? "" : displayName.strip();
        if (!isValidDisplayName(normalized)) throw new IllegalArgumentException("Invalid Companion display name");
        this.displayName = normalized;
    }

    public static boolean isValidDisplayName(String name) {
        if (name == null || name.isBlank() || name.codePointCount(0, name.length()) > MAX_DISPLAY_NAME_LENGTH) return false;
        for (int offset = 0; offset < name.length();) {
            int codePoint = name.codePointAt(offset);
            if (Character.isISOControl(codePoint) || codePoint == 0x00A7) return false;
            offset += Character.charCount(codePoint);
        }
        return true;
    }

    public void setSkinSourceId(UUID skinSourceId) { this.skinSourceId = skinSourceId; }

    public Map<UUID, CompanionRole> getAuthorizedMembers() { return Map.copyOf(authorizedMembers); }
    public CompanionRole getRole(UUID playerId) {
        if (playerId == null) return null;
        if (playerId.equals(ownerId)) return CompanionRole.OWNER;
        return authorizedMembers.get(playerId);
    }
    public boolean setAuthorizedMember(UUID playerId, CompanionRole role) {
        if (playerId == null || role == null || role == CompanionRole.OWNER || playerId.equals(ownerId)) return false;
        if (!authorizedMembers.containsKey(playerId) && authorizedMembers.size() >= MAX_AUTHORIZED_MEMBERS) return false;
        authorizedMembers.put(playerId, role);
        return true;
    }
    public boolean removeAuthorizedMember(UUID playerId) { return playerId != null && authorizedMembers.remove(playerId) != null; }

    public void setOwnerId(UUID ownerId) {
        if (ownerId == null) throw new IllegalArgumentException("ownerId");
        this.ownerId = ownerId;
        authorizedMembers.remove(ownerId);
    }

    public long beginNewEntityGeneration(UUID entityId) {
        return beginNewEntityGeneration(entityId, dimension, lastX, lastY, lastZ);
    }

    public long beginNewEntityGeneration(UUID entityId, String dimension,
                                         double x, double y, double z) {
        if (ownerId == null || entityId == null || dimension == null || dimension.isBlank())
            throw new IllegalArgumentException("Owner, entity identity and dimension are required");
        this.entityGeneration++;
        this.activeEntityId = entityId;
        this.lifecycleState = CompanionLifecycleState.CREATING;
        setLastLocation(dimension, x, y, z);
        return this.entityGeneration;
    }

    public void markActive() {
        if (activeEntityId == null) throw new IllegalStateException("Cannot activate a profile without an entity UUID");
        lifecycleState = CompanionLifecycleState.ACTIVE;
    }

    public void markParked() {
        activeEntityId = null;
        lifecycleState = CompanionLifecycleState.PARKED;
    }

    public void markError() { lifecycleState = CompanionLifecycleState.ERROR; }

    public void setLastLocation(String dimension, double x, double y, double z) {
        if (dimension != null && !dimension.isBlank()) this.dimension = dimension;
        if (Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && Math.abs(x) <= 30_000_000.0D && Math.abs(z) <= 30_000_000.0D
                && y >= -2048.0D && y <= 4096.0D) {
            this.lastX = x;
            this.lastY = y;
            this.lastZ = z;
        }
    }

    /** Marks this generation permanently dead; replacement requires a separate explicit hiring action. */
    public void markDead() {
        this.activeEntityId = null;
        this.lifecycleState = CompanionLifecycleState.DEAD;
    }

    public CompanionProfile copy() { return load(save()); }

    public LifecycleSnapshotCodec.Snapshot toSnapshot() {
        if (ownerId == null) throw new IllegalStateException("Ownerless legacy profile cannot enter lifecycle journal");
        return new LifecycleSnapshotCodec.Snapshot(companionId, ownerId, activeEntityId,
                entityGeneration, lifecycleState, mode, followTargetId, dimension,
                lastX, lastY, lastZ, displayName, skinSourceId, followDistance, workRadius, workOrder, pickupItemId, foodPolicy, authorizedMembers, loadout, queuedWorkOrders, corpseRecords);
    }

    public void applySnapshot(LifecycleSnapshotCodec.Snapshot snapshot, boolean restoreBehavior) {
        if (!companionId.equals(snapshot.companionId()))
            throw new IllegalArgumentException("Snapshot Companion ID does not match profile");
        CompanionMode existingMode = mode;
        UUID existingTarget = followTargetId;
        ownerId = snapshot.ownerId();
        entityGeneration = snapshot.generation();
        activeEntityId = snapshot.entityId();
        lifecycleState = snapshot.state();
        dimension = snapshot.dimension();
        lastX = snapshot.x();
        lastY = snapshot.y();
        lastZ = snapshot.z();
        // Customization belongs to the authoritative profile snapshot even
        // when behavior restoration is intentionally skipped.
        displayName = snapshot.displayName();
        skinSourceId = snapshot.skinSourceId();
        followDistance = snapshot.followDistance();
        workRadius = snapshot.workRadius();
        workOrder = snapshot.workOrder();
        pickupItemId = snapshot.pickupItemId();
        foodPolicy = snapshot.foodPolicy();
        authorizedMembers.clear();
        authorizedMembers.putAll(snapshot.authorizedMembers());
        loadout = snapshot.loadout();
        corpseRecords = snapshot.corpseRecords();
        setQueuedWorkOrders(snapshot.queuedWorkOrders());
        if (restoreBehavior) {
            mode = snapshot.mode();
            followTargetId = snapshot.followTargetId();
        } else {
            mode = existingMode;
            followTargetId = existingTarget;
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("SchemaVersion", 13);
        tag.putUUID("CompanionId", companionId);
        if (ownerId != null) tag.putUUID("OwnerId", ownerId);
        tag.putLong("EntityGeneration", entityGeneration);
        if (activeEntityId != null) tag.putUUID("ActiveEntityId", activeEntityId);
        tag.putString("Mode", mode.name());
        if (followTargetId != null) tag.putUUID("FollowTargetId", followTargetId);
        tag.putString("LifecycleState", lifecycleState.name());
        tag.putString("Dimension", dimension);
        tag.putDouble("LastX", lastX);
        tag.putDouble("LastY", lastY);
        tag.putDouble("LastZ", lastZ);
        tag.putString("DisplayName", displayName);
        if (skinSourceId != null) tag.putUUID("SkinSourceId", skinSourceId);
        tag.putInt("FollowDistance", followDistance);
        tag.putInt("WorkRadius", workRadius);
        tag.putString("WorkOrder", workOrder.name());
        tag.putString("PickupItemId", pickupItemId);
        tag.putString("FoodPolicy", foodPolicy.name());
        net.minecraft.nbt.ListTag memberTags = new net.minecraft.nbt.ListTag();
        authorizedMembers.forEach((playerId, role) -> {
            CompoundTag member = new CompoundTag();
            member.putUUID("PlayerId", playerId);
            member.putString("Role", role.name());
            memberTags.add(member);
        });
        tag.put("AuthorizedMembers", memberTags);
        tag.put("Loadout", loadout.copy());
        tag.put("CorpseRecords", corpseRecords.copy());
        net.minecraft.nbt.ListTag queued = new net.minecraft.nbt.ListTag();
        for (CompanionWorkOrder order : queuedWorkOrders) queued.add(StringTag.valueOf(order.name()));
        tag.put("QueuedWorkOrders", queued);
        return tag;
    }

    public static CompanionProfile load(CompoundTag tag) {
        UUID companionId = tag.getUUID("CompanionId");
        UUID ownerId = tag.hasUUID("OwnerId") ? tag.getUUID("OwnerId") : null;
        CompanionProfile profile = new CompanionProfile(companionId, ownerId);
        profile.entityGeneration = Math.max(0L, tag.getLong("EntityGeneration"));
        profile.activeEntityId = tag.hasUUID("ActiveEntityId")
                ? tag.getUUID("ActiveEntityId") : null;
        try {
            profile.mode = CompanionMode.valueOf(tag.getString("Mode"));
        } catch (IllegalArgumentException ignored) {
            profile.mode = CompanionMode.FOLLOW_OWNER;
        }
        profile.followTargetId = tag.hasUUID("FollowTargetId")
                ? tag.getUUID("FollowTargetId") : null;
        String savedDimension = tag.contains("Dimension") ? tag.getString("Dimension") : "minecraft:overworld";
        if (ResourceLocation.tryParse(savedDimension) != null) profile.dimension = savedDimension;
        // Reject NaN/infinite coordinates from damaged NBT before they reach spawn/navigation logic.
        profile.setLastLocation(profile.dimension, tag.getDouble("LastX"),
                tag.getDouble("LastY"), tag.getDouble("LastZ"));
        try {
            profile.lifecycleState = CompanionLifecycleState.valueOf(tag.getString("LifecycleState"));
        } catch (IllegalArgumentException ignored) {
            profile.lifecycleState = profile.activeEntityId == null
                    ? CompanionLifecycleState.PARKED : CompanionLifecycleState.ACTIVE;
        }
        String savedName = tag.getString("DisplayName");
        if (isValidDisplayName(savedName)) profile.displayName = savedName;
        profile.skinSourceId = tag.hasUUID("SkinSourceId") ? tag.getUUID("SkinSourceId") : null;
        int savedFollowDistance = tag.contains("FollowDistance") ? tag.getInt("FollowDistance") : 5;
        profile.followDistance = Math.max(3, Math.min(128, savedFollowDistance));
        int savedWorkRadius = tag.contains("WorkRadius") ? tag.getInt("WorkRadius") : 12;
        profile.workRadius = Math.max(4, Math.min(16, savedWorkRadius));
        profile.workOrder = CompanionWorkOrder.fromId(tag.getString("WorkOrder"));
        profile.foodPolicy = CompanionFoodPolicy.fromId(tag.getString("FoodPolicy"));
        net.minecraft.nbt.ListTag members = tag.getList("AuthorizedMembers", 10);
        for (int i = 0; i < members.size() && profile.authorizedMembers.size() < MAX_AUTHORIZED_MEMBERS; i++) {
            CompoundTag member = members.getCompound(i);
            if (!member.hasUUID("PlayerId")) continue;
            CompanionRole role = CompanionRole.fromId(member.getString("Role"));
            profile.setAuthorizedMember(member.getUUID("PlayerId"), role);
        }
        String savedPickupItemId = tag.getString("PickupItemId");
        if (savedPickupItemId.length() <= 256
                && savedPickupItemId.chars().noneMatch(Character::isISOControl)
                && profile.workOrder == CompanionWorkOrder.COLLECT_ITEMS) {
            profile.pickupItemId = savedPickupItemId;
        }
        profile.loadout = tag.contains("Loadout", 10) ? tag.getCompound("Loadout").copy() : new CompoundTag();
        profile.corpseRecords = tag.contains("CorpseRecords", 10) ? tag.getCompound("CorpseRecords").copy() : new CompoundTag();
        net.minecraft.nbt.ListTag queued = tag.getList("QueuedWorkOrders", net.minecraft.nbt.Tag.TAG_STRING);
        for (int i = 0; i < queued.size() && profile.queuedWorkOrders.size() < MAX_QUEUED_WORK_ORDERS; i++) {
            profile.enqueueWorkOrder(CompanionWorkOrder.fromId(queued.getString(i)));
        }
        if (ownerId == null) profile.lifecycleState = CompanionLifecycleState.ERROR;
        return profile;
    }
}
