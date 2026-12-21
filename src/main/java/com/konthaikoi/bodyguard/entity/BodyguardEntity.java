package com.konthaikoi.bodyguard.entity;

import java.util.UUID;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.data.CompanionProfile;
import com.konthaikoi.bodyguard.data.CompanionWorkOrder;
import com.konthaikoi.bodyguard.data.CompanionWorkStatus;
import com.konthaikoi.bodyguard.data.CompanionFoodPolicy;
import com.konthaikoi.bodyguard.data.CompanionRole;
import com.konthaikoi.bodyguard.entity.ai.CompanionWanderGoal;
import com.konthaikoi.bodyguard.entity.ai.CompanionExploreGoal;
import com.konthaikoi.bodyguard.entity.ai.OwnerFollowGoal;
import com.konthaikoi.bodyguard.entity.ai.CompanionWorkGoal;
import com.konthaikoi.bodyguard.entity.ai.CompanionBuildPlatformGoal;
import com.konthaikoi.bodyguard.entity.ai.CompanionPickupGoal;
import com.konthaikoi.bodyguard.entity.ai.CompanionItemPickup;
import com.konthaikoi.bodyguard.entity.ai.OwnerDefenseTargetGoal;
import com.konthaikoi.bodyguard.entity.ai.CompanionMeleeAttackGoal;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.SimpleContainer;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * Runtime projection of a persistent Companion record. Only the stable
 * Companion UUID and entity generation are serialized here. Skin source is
 * synchronized at runtime from the authoritative server profile.
 */
public class BodyguardEntity extends PathfinderMob {
    private static final EntityDataAccessor<String> DATA_COMPANION_ID =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_SKIN_SOURCE =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_OWNER_ID =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_FOLLOW_DISTANCE =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_WORK_RADIUS =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_QUEUED_WORK_COUNT =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> DATA_OWNER_NAME =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_WORK_ORDER =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_WORK_STATUS =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_MODE =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_AUTHORIZED_MEMBERS =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_FOOD_POLICY =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_PICKUP_ITEM_ID =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_EXPLORE_PROGRESS =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_EXPLORE_TOTAL =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_EXPLORE_STATE =
            SynchedEntityData.defineId(BodyguardEntity.class, EntityDataSerializers.INT);

    private UUID companionId;
    private long entityGeneration;
    private CompanionMode mode = CompanionMode.FOLLOW_OWNER;
    private UUID followTargetId;
    private CompanionWorkOrder workOrder = CompanionWorkOrder.NONE;
    private CompanionWorkStatus workStatus = CompanionWorkStatus.IDLE;
    private final SimpleContainer inventory = new SimpleContainer(27);
    private int threatAlertCooldown;
    private int foodUseCooldown;
    private CompanionFoodPolicy foodPolicy = CompanionFoodPolicy.AUTOMATIC;

    public BodyguardEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.goalSelector.addGoal(0, new FloatGoal(this));
        // Combat has a strictly higher priority than follow/work so it can interrupt
        // an already-running task immediately when the owner or Companion is attacked.
        this.goalSelector.addGoal(1, new CompanionMeleeAttackGoal(this, 1.2D, true));
        this.targetSelector.addGoal(1, new OwnerDefenseTargetGoal(this));
        this.goalSelector.addGoal(2, new CompanionExploreGoal(this));
        this.goalSelector.addGoal(2, new OwnerFollowGoal(this));
        this.goalSelector.addGoal(3, new CompanionWorkGoal(this));
        this.goalSelector.addGoal(3, new CompanionBuildPlatformGoal(this));
        this.goalSelector.addGoal(4, new CompanionPickupGoal(this));
        this.goalSelector.addGoal(5, new CompanionWanderGoal(this));
        // Natural idle gaze: when no higher-priority task controls movement/look,
        // the Companion notices nearby players and occasionally looks around.
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        // OwnerDefenseTargetGoal ignores passive/neutral creatures and unrelated fights.
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        // Pick up drops that the companion naturally walks past, even while a
        // work or follow goal owns movement.
        if (this.tickCount % 8 == 0) {
            CompanionItemPickup.collectNearby(this, 2.75D);
        }

        // Self-care: use ordinary food from the Companion's own inventory when
        // health is meaningfully low. This is a non-combat survival behavior.
        if (foodUseCooldown > 0) foodUseCooldown--;
        if (this.getFoodPolicy() == CompanionFoodPolicy.AUTOMATIC
                && this.tickCount % 20 == 0 && foodUseCooldown <= 0
                && this.getHealth() > 0.0F && this.getHealth() <= this.getMaxHealth() * 0.55F) {
            ItemStack bestFood = ItemStack.EMPTY;
            int bestNutrition = 0;
            float bestSaturation = 0.0F;
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                ItemStack candidate = inventory.getItem(slot);
                if (candidate.isEmpty() || !candidate.getItem().isEdible()) continue;
                FoodProperties food = candidate.getFoodProperties(this);
                if (food == null || food.getNutrition() <= 0 || !food.getEffects().isEmpty()) continue;
                float saturation = food.getSaturationModifier();
                if (food.getNutrition() < bestNutrition
                        || (food.getNutrition() == bestNutrition && saturation <= bestSaturation)) continue;
                bestFood = candidate;
                bestNutrition = food.getNutrition();
                bestSaturation = saturation;
            }
            if (!bestFood.isEmpty()) {
                bestFood.shrink(1);
                float restoredHealth = Math.min(this.getMaxHealth() - this.getHealth(),
                        Math.max(1.0F, bestNutrition * 0.75F));
                this.heal(restoredHealth);
                this.playSound(SoundEvents.GENERIC_EAT, 0.8F, 0.9F + this.getRandom().nextFloat() * 0.2F);
                foodUseCooldown = 100;
            }
        }

        // Non-combat threat awareness: detect creatures already targeting the
        // owner/companion, look toward them, and warn the owner without initiating
        // an attack or changing the creature's target.
        if (this.tickCount % 20 == 0) {
            threatAlertCooldown = Math.max(0, threatAlertCooldown - 20);
            if (this.level() instanceof ServerLevel level && getOwnerId() != null) {
                ServerPlayer owner = level.getServer().getPlayerList().getPlayer(getOwnerId());
                if (owner != null && owner.isAlive()) {
                    List<Mob> threats = level.getEntitiesOfClass(Mob.class,
                            owner.getBoundingBox().inflate(16.0D),
                            mob -> mob.isAlive() && (mob.getTarget() == owner || mob.getTarget() == this));
                    if (!threats.isEmpty()) {
                        threats.sort(Comparator.comparingDouble(this::distanceToSqr));
                        Mob nearest = threats.get(0);
                        this.getLookControl().setLookAt(nearest, 20.0F, this.getMaxHeadXRot());
                        if (threatAlertCooldown <= 0) {
                            owner.displayClientMessage(
                                    Component.translatable("bodyguard_companion.alert.threat_nearby"), true);
                            threatAlertCooldown = 100;
                        }
                    }
                }
            }
        }
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_COMPANION_ID, "");
        this.entityData.define(DATA_SKIN_SOURCE, "");
        this.entityData.define(DATA_OWNER_ID, "");
        this.entityData.define(DATA_FOLLOW_DISTANCE, 5);
        this.entityData.define(DATA_WORK_RADIUS, 12);
        this.entityData.define(DATA_QUEUED_WORK_COUNT, 0);
        this.entityData.define(DATA_OWNER_NAME, "");
        this.entityData.define(DATA_WORK_ORDER, CompanionWorkOrder.NONE.name());
        this.entityData.define(DATA_WORK_STATUS, CompanionWorkStatus.IDLE.name());
        this.entityData.define(DATA_MODE, CompanionMode.FOLLOW_OWNER.name());
        this.entityData.define(DATA_PICKUP_ITEM_ID, "");
        this.entityData.define(DATA_FOOD_POLICY, CompanionFoodPolicy.AUTOMATIC.name());
        this.entityData.define(DATA_AUTHORIZED_MEMBERS, "");
        this.entityData.define(DATA_EXPLORE_PROGRESS, 0);
        this.entityData.define(DATA_EXPLORE_TOTAL, 0);
        this.entityData.define(DATA_EXPLORE_STATE, 0);
    }

    public void setCompanionIdentity(UUID companionId, UUID ownerId, long generation) {
        this.companionId = companionId;
        this.entityData.set(DATA_COMPANION_ID, companionId == null ? "" : companionId.toString());
        this.entityData.set(DATA_OWNER_ID, ownerId == null ? "" : ownerId.toString());
        String ownerName = "";
        if (ownerId != null && this.level() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            net.minecraft.server.level.ServerPlayer player = serverLevel.getServer()
                    .getPlayerList().getPlayer(ownerId);
            if (player != null) ownerName = player.getGameProfile().getName();
        }
        if (!ownerName.isBlank()) this.entityData.set(DATA_OWNER_NAME, ownerName);
        this.entityGeneration = generation;
        this.setPersistenceRequired();
    }

    public UUID getCompanionId() {
        String value = this.entityData.get(DATA_COMPANION_ID);
        if (value != null && !value.isBlank()) {
            try { return UUID.fromString(value); }
            catch (IllegalArgumentException ignored) { return companionId; }
        }
        return companionId;
    }
    public UUID getOwnerId() {
        String value = this.entityData.get(DATA_OWNER_ID);
        if (value == null || value.isBlank()) return null;
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException ignored) { return null; }
    }
    public String getOwnerName() { return this.entityData.get(DATA_OWNER_NAME); }
    public long getEntityGeneration() { return entityGeneration; }
    public int getFollowDistance() { return this.entityData.get(DATA_FOLLOW_DISTANCE); }
    public void setFollowDistance(int distance) {
        this.entityData.set(DATA_FOLLOW_DISTANCE, Math.max(3, Math.min(128, distance)));
    }
    public int getWorkRadius() { return this.entityData.get(DATA_WORK_RADIUS); }
    public int getQueuedWorkCount() { return this.entityData.get(DATA_QUEUED_WORK_COUNT); }
    public void setQueuedWorkCount(int count) {
        this.entityData.set(DATA_QUEUED_WORK_COUNT,
                Math.max(0, Math.min(CompanionProfile.MAX_QUEUED_WORK_ORDERS, count)));
    }
    public void setWorkRadius(int radius) {
        this.entityData.set(DATA_WORK_RADIUS, Math.max(4, Math.min(16, radius)));
    }
    public CompanionMode getMode() {
        try {
            return CompanionMode.valueOf(this.entityData.get(DATA_MODE));
        } catch (IllegalArgumentException ignored) {
            return mode;
        }
    }
    public UUID getFollowTargetId() { return followTargetId; }
    public CompanionWorkOrder getWorkOrder() {
        try {
            return CompanionWorkOrder.valueOf(this.entityData.get(DATA_WORK_ORDER));
        } catch (IllegalArgumentException ignored) {
            return workOrder;
        }
    }
    public CompanionWorkStatus getWorkStatus() {
        return CompanionWorkStatus.fromId(this.entityData.get(DATA_WORK_STATUS));
    }
    public void setWorkStatus(CompanionWorkStatus status) {
        this.workStatus = status == null ? CompanionWorkStatus.IDLE : status;
        this.entityData.set(DATA_WORK_STATUS, this.workStatus.name());
    }
    public boolean hasInventoryCapacity() {
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty() || stack.getCount() < stack.getMaxStackSize()) return true;
        }
        return false;
    }
    public SimpleContainer getInventory() { return inventory; }
    public void setAuthorizedMembers(Map<UUID, CompanionRole> members) {
        TreeMap<String, String> sorted = new TreeMap<>();
        if (members != null) {
            members.forEach((playerId, role) -> {
                if (playerId != null && role != null && role != CompanionRole.OWNER) {
                    sorted.put(playerId.toString(), role.name());
                }
            });
        }
        String encoded = sorted.entrySet().stream()
                .map(entry -> entry.getKey() + ":" + entry.getValue())
                .collect(java.util.stream.Collectors.joining(";"));
        this.entityData.set(DATA_AUTHORIZED_MEMBERS, encoded);
    }

    public Map<UUID, CompanionRole> getAuthorizedMembers() {
        Map<UUID, CompanionRole> members = new TreeMap<>();
        for (String entry : this.entityData.get(DATA_AUTHORIZED_MEMBERS).split(";")) {
            int separator = entry.indexOf(':');
            if (separator <= 0) continue;
            try {
                UUID playerId = UUID.fromString(entry.substring(0, separator));
                CompanionRole role = CompanionRole.fromId(entry.substring(separator + 1));
                if (role != null && role != CompanionRole.OWNER) members.put(playerId, role);
            } catch (IllegalArgumentException ignored) {
                // Ignore malformed synchronized cache data; server profile remains authoritative.
            }
        }
        return Map.copyOf(members);
    }

    public CompanionRole getRoleFor(UUID playerId) {
        if (playerId == null) return null;
        if (playerId.equals(getOwnerId())) return CompanionRole.OWNER;
        String encoded = this.entityData.get(DATA_AUTHORIZED_MEMBERS);
        String prefix = playerId.toString() + ":";
        for (String member : encoded.split(";")) {
            if (member.startsWith(prefix)) {
                return CompanionRole.fromId(member.substring(prefix.length()));
            }
        }
        return null;
    }

    public CompanionFoodPolicy getFoodPolicy() {
        return CompanionFoodPolicy.fromId(this.entityData.get(DATA_FOOD_POLICY));
    }
    public void setFoodPolicy(CompanionFoodPolicy policy) {
        this.foodPolicy = policy == null ? CompanionFoodPolicy.AUTOMATIC : policy;
        this.entityData.set(DATA_FOOD_POLICY, this.foodPolicy.name());
    }
    public String getPickupItemId() { return this.entityData.get(DATA_PICKUP_ITEM_ID); }
    public int getExplorationProgress() { return this.entityData.get(DATA_EXPLORE_PROGRESS); }
    public int getExplorationTotal() { return this.entityData.get(DATA_EXPLORE_TOTAL); }
    /** 0=idle, 1=exploring, 2=paused, 3=complete, 4=travelling to a search target. */
    public int getExplorationState() { return this.entityData.get(DATA_EXPLORE_STATE); }
    public void setExplorationState(int progress, int total, int state) {
        this.entityData.set(DATA_EXPLORE_PROGRESS, Math.max(0, Math.min(10_000, progress)));
        this.entityData.set(DATA_EXPLORE_TOTAL, Math.max(0, Math.min(10_000, total)));
        this.entityData.set(DATA_EXPLORE_STATE, Math.max(0, Math.min(4, state)));
    }

    public void setPickupItemId(String itemId) {
        String value = itemId == null ? "" : itemId.strip();
        ResourceLocation parsed = value.isEmpty() ? null : ResourceLocation.tryParse(value);
        this.entityData.set(DATA_PICKUP_ITEM_ID,
                value.isEmpty() || (value.length() <= 256 && parsed != null) ? value : "");
    }

    public boolean acceptsPickupItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        String requested = getPickupItemId();
        if (requested == null || requested.isBlank()) return true;
        ResourceLocation actual = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return actual != null && requested.equals(actual.toString());
    }
    public CompoundTag saveLoadout() {
        CompoundTag result = new CompoundTag();
        ListTag storedItems = new ListTag();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty()) {
                CompoundTag itemTag = stack.save(new CompoundTag());
                itemTag.putByte("Slot", (byte) slot);
                storedItems.add(itemTag);
            }
        }
        result.put("CompanionInventory", storedItems);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.getType() == EquipmentSlot.Type.HAND || slot.getType() == EquipmentSlot.Type.ARMOR) {
                ItemStack stack = getItemBySlot(slot);
                if (!stack.isEmpty()) result.put("Equipment_" + slot.name(), stack.save(new CompoundTag()));
            }
        }
        return result;
    }

    public void loadLoadout(CompoundTag loadout) {
        inventory.clearContent();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.getType() == EquipmentSlot.Type.HAND || slot.getType() == EquipmentSlot.Type.ARMOR) {
                setItemSlot(slot, ItemStack.EMPTY);
                String key = "Equipment_" + slot.name();
                if (loadout.contains(key, 10)) setItemSlot(slot, ItemStack.of(loadout.getCompound(key)));
            }
        }
        ListTag storedItems = loadout.getList("CompanionInventory", 10);
        for (int i = 0; i < storedItems.size(); i++) {
            CompoundTag itemTag = storedItems.getCompound(i);
            int slot = itemTag.getByte("Slot") & 255;
            if (slot < inventory.getContainerSize()) inventory.setItem(slot, ItemStack.of(itemTag));
        }
    }

    /** Clears all stored items without spawning drops; callers must already have a durable escrow copy. */
    public void clearCompanionLoadout() {
        inventory.clearContent();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.getType() == EquipmentSlot.Type.HAND || slot.getType() == EquipmentSlot.Type.ARMOR) {
                setItemSlot(slot, ItemStack.EMPTY);
            }
        }
    }

    public void dropCompanionLoadout() {
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty()) spawnAtLocation(stack.copy());
            inventory.setItem(slot, ItemStack.EMPTY);
        }
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.getType() == EquipmentSlot.Type.HAND || slot.getType() == EquipmentSlot.Type.ARMOR) {
                ItemStack stack = getItemBySlot(slot);
                if (!stack.isEmpty()) {
                    spawnAtLocation(stack.copy());
                    setItemSlot(slot, ItemStack.EMPTY);
                }
            }
        }
    }

    public void setWorkOrder(CompanionWorkOrder order) {
        this.workOrder = order == null ? CompanionWorkOrder.NONE : order;
        this.entityData.set(DATA_WORK_ORDER, this.workOrder.name());
        setWorkStatus(this.workOrder == CompanionWorkOrder.NONE
                ? CompanionWorkStatus.IDLE : CompanionWorkStatus.SEARCHING);
        this.getNavigation().stop();
    }

    public UUID getSkinSourceId() {
        String value = this.entityData.get(DATA_SKIN_SOURCE);
        if (value == null || value.isBlank()) return null;
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException ignored) { return null; }
    }

    public void setSkinSourceId(UUID skinSourceId) {
        this.entityData.set(DATA_SKIN_SOURCE, skinSourceId == null ? "" : skinSourceId.toString());
    }

    public void setFollowTargetId(UUID followTargetId) {
        this.followTargetId = followTargetId;
    }

    public void setMode(CompanionMode mode) {
        this.mode = mode == null ? CompanionMode.FOLLOW_OWNER : mode;
        this.entityData.set(DATA_MODE, this.mode.name());
        this.getNavigation().stop();
        if (this.mode == CompanionMode.PASSIVE) this.setTarget(null);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (companionId != null) tag.putUUID("CompanionId", companionId);
        UUID ownerId = getOwnerId();
        if (ownerId != null) tag.putUUID("OwnerIdCache", ownerId);
        tag.putString("OwnerNameCache", getOwnerName());
        tag.putLong("EntityGeneration", entityGeneration);
        tag.putString("PickupItemId", getPickupItemId());
        // Persist the complete GUI loadout in the entity chunk as well as
        // the owner profile, so equipment survives ordinary chunk unload/reload.
        tag.put("CompanionLoadout", saveLoadout());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        companionId = tag.hasUUID("CompanionId") ? tag.getUUID("CompanionId") : null;
        entityGeneration = tag.getLong("EntityGeneration");
        setPickupItemId(tag.getString("PickupItemId"));
        if (tag.contains("CompanionLoadout", 10)) {
            loadLoadout(tag.getCompound("CompanionLoadout"));
        } else {
            // Backward compatibility with entities saved before equipment
            // was included in the chunk-level loadout compound.
            ListTag storedItems = tag.getList("CompanionInventory", 10);
            for (int i = 0; i < storedItems.size(); i++) {
                CompoundTag itemTag = storedItems.getCompound(i);
                int slot = itemTag.getByte("Slot") & 255;
                if (slot < inventory.getContainerSize()) {
                    inventory.setItem(slot, ItemStack.of(itemTag));
                }
            }
        }
        // Owner UUID is a cache for immediate client synchronization only.
        // Server authorization always checks the authoritative SavedData profile.
        UUID cachedOwner = tag.hasUUID("OwnerIdCache") ? tag.getUUID("OwnerIdCache") : null;
        this.entityData.set(DATA_OWNER_ID, cachedOwner == null ? "" : cachedOwner.toString());
        this.entityData.set(DATA_OWNER_NAME, tag.getString("OwnerNameCache"));
        this.entityData.set(DATA_FOLLOW_DISTANCE, 5);
        this.workOrder = CompanionWorkOrder.NONE;
        this.entityData.set(DATA_WORK_ORDER, CompanionWorkOrder.NONE.name());
        this.workStatus = CompanionWorkStatus.IDLE;
        this.entityData.set(DATA_WORK_STATUS, CompanionWorkStatus.IDLE.name());
        mode = CompanionMode.FOLLOW_OWNER;
        this.entityData.set(DATA_MODE, CompanionMode.FOLLOW_OWNER.name());
        followTargetId = null;
        setSkinSourceId(null);
    }
}
