package com.konthaikoi.bodyguard.client;

import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.data.CompanionProfile;
import com.konthaikoi.bodyguard.data.CompanionWorkOrder;
import com.konthaikoi.bodyguard.data.CompanionWorkStatus;
import com.konthaikoi.bodyguard.data.CompanionRole;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.network.CompanionActionPacket;
import com.konthaikoi.bodyguard.network.CompanionNetwork;
import java.util.Locale;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.EquipmentSlot;

/** Main in-world management GUI. All mutations are sent as allow-listed server requests. */
public final class CompanionScreen extends Screen {
    private enum Tab { OVERVIEW, BEHAVIOR, WORK, BUILDING, EQUIPMENT, IDENTITY, APPEARANCE, SETTINGS, OWNERSHIP, SEARCH, ACCESS }

    private final BodyguardEntity companion;
    private Tab tab = Tab.OVERVIEW;
    private boolean queueMode;
    private EditBox nameInput;
    private EditBox playerInput;
    private EditBox ownerInput;
    private EditBox memberInput;
    private String memberDraft = "";
    private CompanionRole memberRoleDraft = CompanionRole.MANAGER;
    private int memberPage;
    private EditBox localSkinInput;
    private EditBox biomeSearchInput;
    private EditBox structureSearchInput;
    private EditBox itemSearchInput;
    private String biomeSearchDraft = "";
    private String structureSearchDraft = "";
    private String itemSearchDraft = "";
    private String localSkinDraft = "";
    private Component skinStatus = Component.empty();
    private Component searchStatus = Component.empty();
    private String nameDraft = "";
    private String followPlayerDraft = "";
    private String skinPlayerDraft = "";
    private String ownerDraft = "";
    private String transferTargetDraft = "";
    private boolean transferArmed;

    public CompanionScreen(BodyguardEntity companion) {
        super(Component.translatable("bodyguard_companion.gui.title"));
        this.companion = companion;
    }

    private boolean isOwner() {
        Player player = minecraft == null ? null : minecraft.player;
        if (player == null) return false;
        CompanionRole role = companion.getRoleFor(player.getUUID());
        return role != null && role.canManage();
    }

    private boolean isPrimaryOwner() {
        Player player = minecraft == null ? null : minecraft.player;
        UUID owner = companion.getOwnerId();
        return player != null && owner != null && owner.equals(player.getUUID());
    }

    private boolean canUseEveryday() {
        Player player = minecraft == null ? null : minecraft.player;
        if (player == null) return false;
        CompanionRole role = companion.getRoleFor(player.getUUID());
        return role != null && role.canUseEverydayCommands();
    }

    public void setSearchResult(Component message) {
        searchStatus = message == null ? Component.empty() : message;
    }

    private void send(String action, String value) {
        if (minecraft == null || minecraft.player == null) return;
        CompanionNetwork.CHANNEL.sendToServer(
                new CompanionActionPacket(companion.getId(), action, value));
    }

    @Override
    protected void init() {
        buildWidgets();
    }

    private void buildWidgets() {
        // Rebuilding tabs must also release the previous text-field focus.
        // Otherwise an old EditBox can keep keyboard focus after its tab is gone.
        setFocused(null);
        clearWidgets();
        nameInput = null;
        playerInput = null;
        ownerInput = null;
        memberInput = null;
        localSkinInput = null;
        biomeSearchInput = null;
        structureSearchInput = null;
        itemSearchInput = null;
        if (tab != Tab.APPEARANCE) skinStatus = Component.empty();
        int left = width / 2 - 184;
        int top = height / 2 - 130;
        Tab[] tabs = Tab.values();
        for (int i = 0; i < tabs.length; i++) {
            final Tab selected = tabs[i];
            int column = i % 4;
            int row = i / 4;
            Component tabLabel = Component.translatable("bodyguard_companion.gui.tab."
                    + selected.name().toLowerCase());
            if (selected == tab) {
                tabLabel = Component.literal("◆ ").append(tabLabel);
            }
            addRenderableWidget(Button.builder(
                    tabLabel,
                    button -> { tab = selected; buildWidgets(); })
                    .bounds(left + 4 + column * 90, top + 34 + row * 22, 86, 20).build());
        }

        int contentTop = top + 24;
        switch (tab) {
            case OVERVIEW -> buildOverview(left, contentTop);
            case BEHAVIOR -> buildBehavior(left, contentTop);
            case WORK -> buildWork(left, contentTop);
            case BUILDING -> buildBuilding(left, contentTop);
            case EQUIPMENT -> buildEquipment(left, contentTop);
            case IDENTITY -> buildIdentity(left, contentTop);
            case APPEARANCE -> buildAppearance(left, contentTop);
            case SETTINGS -> buildSettings(left, contentTop);
            case OWNERSHIP -> buildOwnership(left, contentTop);
            case SEARCH -> buildSearch(left, contentTop);
            case ACCESS -> buildAccess(left, contentTop);
        }

        Button emergencyStop = Button.builder(Component.translatable("bodyguard_companion.gui.stop"),
                button -> send("stop", ""))
                .bounds(left + 8, top + 232, 108, 20).build();
        emergencyStop.active = isOwner();
        addRenderableWidget(emergencyStop);
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
                .bounds(width / 2 - 45, top + 232, 90, 20).build());
    }

    private void buildOverview(int left, int top) {
        addRenderableWidget(Button.builder(Component.translatable("bodyguard_companion.gui.talk"),
                button -> send("talk", "")).bounds(left + 12, top + 186, 150, 20).build()).active = canUseEveryday();
        addRenderableWidget(Button.builder(Component.translatable("bodyguard_companion.gui.tab.behavior"),
                button -> { tab = Tab.BEHAVIOR; buildWidgets(); })
                .bounds(left + 170, top + 186, 150, 20).build()).active = canUseEveryday();
    }

    private void buildBehavior(int left, int top) {
        addModeButton(left + 12, top + 72, "follow_owner", CompanionMode.FOLLOW_OWNER);
        addModeButton(left + 170, top + 72, "stay_guard", CompanionMode.STAY_GUARD);
        addModeButton(left + 12, top + 98, "wander", CompanionMode.WANDER);
        addModeButton(left + 170, top + 98, "passive", CompanionMode.PASSIVE);

        Button foodPolicy = Button.builder(Component.translatable("bodyguard_companion.gui.food_policy",
                        Component.translatable("bodyguard_companion.food_policy."
                                + companion.getFoodPolicy().name().toLowerCase(Locale.ROOT))),
                button -> send("food_policy", companion.getFoodPolicy().next().name()))
                .bounds(left + 12, top + 176, 308, 20).build();
        foodPolicy.active = isOwner();
        addRenderableWidget(foodPolicy);

        playerInput = new EditBox(font, left + 12, top + 145, 205, 20,
                Component.translatable("bodyguard_companion.gui.player_name"));
        playerInput.setMaxLength(16);
        playerInput.setValue(followPlayerDraft);
        playerInput.setHint(Component.translatable("bodyguard_companion.gui.player_name"));
        addRenderableWidget(playerInput);
        addRenderableWidget(Button.builder(Component.translatable("bodyguard_companion.gui.follow_player"),
                button -> { followPlayerDraft = playerInput.getValue(); send("follow_player", followPlayerDraft); })
                .bounds(left + 224, top + 145, 96, 20).build()).active = isOwner();
        playerInput.active = isOwner();
    }

    private void addModeButton(int x, int y, String key, CompanionMode mode) {
        Button button = Button.builder(Component.translatable("bodyguard_companion.mode." + key),
                ignored -> send("mode", mode.name())).bounds(x, y, 150, 20).build();
        button.active = isOwner()
                || (canUseEveryday() && (mode == CompanionMode.FOLLOW_OWNER || mode == CompanionMode.STAY_GUARD));
        addRenderableWidget(button);
    }

    private void buildBuilding(int left, int top) {
        addWorkButton(left + 12, top + 88, "build_platform");
        addWorkButton(left + 170, top + 88, "build_wall");
        addQueueModeToggle(left + 12, top + 166, 308);
    }

    private void buildWork(int left, int top) {
        addWorkButton(left + 12, top + 88, "woodcutting");
        addWorkButton(left + 170, top + 88, "stone_mining");
        addWorkButton(left + 12, top + 114, "ore_mining");
        addWorkButton(left + 170, top + 114, "farming");
        addWorkButton(left + 12, top + 140, "planting");
        addWorkButton(left + 170, top + 140, "collect_items");
        addQueueModeToggle(left + 12, top + 166, 308);
    }

    private void addQueueModeToggle(int x, int y, int buttonWidth) {
        String key = queueMode ? "bodyguard_companion.gui.queue_mode_enabled"
                : "bodyguard_companion.gui.queue_mode_disabled";
        Button toggle = Button.builder(Component.translatable(key), button -> {
            queueMode = !queueMode;
            buildWidgets();
        }).bounds(x, y, buttonWidth, 20).build();
        toggle.active = isOwner();
        addRenderableWidget(toggle);
    }

    private void addWorkButton(int x, int y, String order) {
        Button button = Button.builder(Component.translatable("bodyguard_companion.work_order." + order),
                ignored -> send(queueMode ? "queue_work" : "work", order.toUpperCase(Locale.ROOT)))
                .bounds(x, y, 150, 20).build();
        button.active = isOwner();
        addRenderableWidget(button);
    }

    private void drawEquipmentLine(GuiGraphics graphics, int x, int y, String slotName, EquipmentSlot slot) {
        Component itemName = companion.getItemBySlot(slot).isEmpty()
                ? Component.translatable("bodyguard_companion.gui.equipment.empty")
                : companion.getItemBySlot(slot).getHoverName();
        graphics.drawString(font, Component.translatable("bodyguard_companion.gui.equipment.item",
                Component.translatable("bodyguard_companion.gui.equipment.slot." + slotName), itemName),
                x, y, 0xFFFFFF, false);
    }

    private void buildEquipment(int left, int top) {
        addUnequipButton(left + 12, top + 82, "mainhand", EquipmentSlot.MAINHAND);
        addUnequipButton(left + 170, top + 82, "offhand", EquipmentSlot.OFFHAND);
        addUnequipButton(left + 12, top + 110, "head", EquipmentSlot.HEAD);
        addUnequipButton(left + 170, top + 110, "chest", EquipmentSlot.CHEST);
        addUnequipButton(left + 12, top + 138, "legs", EquipmentSlot.LEGS);
        addUnequipButton(left + 170, top + 138, "feet", EquipmentSlot.FEET);
        Button inventory = Button.builder(Component.translatable("bodyguard_companion.gui.inventory.open"),
                button -> send("open_inventory", ""))
                .bounds(left + 12, top + 164, 308, 20).build();
        inventory.active = isOwner();
        addRenderableWidget(inventory);

        Button sort = Button.builder(Component.translatable("bodyguard_companion.gui.inventory.sort"),
                button -> send("sort_inventory", ""))
                .bounds(left + 12, top + 190, 308, 20).build();
        sort.active = isOwner();
        addRenderableWidget(sort);
    }

    private void addUnequipButton(int x, int y, String slotName, EquipmentSlot slot) {
        Button button = Button.builder(Component.translatable("bodyguard_companion.gui.equipment.remove",
                        Component.translatable("bodyguard_companion.gui.equipment.slot." + slotName)),
                ignored -> send("unequip", slot.name()))
                .bounds(x, y, 150, 20).build();
        button.active = isOwner() && !companion.getItemBySlot(slot).isEmpty();
        addRenderableWidget(button);
    }

    private void buildIdentity(int left, int top) {
        nameInput = new EditBox(font, left + 12, top + 92, 210, 20,
                Component.translatable("bodyguard_companion.companion.name"));
        nameInput.setMaxLength(32);
        nameInput.setValue(nameDraft);
        nameInput.setHint(Component.translatable("bodyguard_companion.companion.name"));
        nameInput.active = isOwner();
        addRenderableWidget(nameInput);
        Button apply = Button.builder(Component.translatable("bodyguard_companion.companion.rename"),
                button -> { nameDraft = nameInput.getValue(); send("rename", nameDraft); })
                .bounds(left + 230, top + 92, 90, 20).build();
        apply.active = isOwner();
        addRenderableWidget(apply);
        Button reset = Button.builder(Component.translatable("bodyguard_companion.companion.rename.reset"),
                button -> { nameDraft = ""; send("rename_reset", ""); })
                .bounds(left + 12, top + 122, 150, 20).build();
        reset.active = isOwner();
        addRenderableWidget(reset);
    }

    private void buildAppearance(int left, int top) {
        // Online skin copy remains available, but is no longer the only option.
        playerInput = new EditBox(font, left + 12, top + 92, 210, 20,
                Component.translatable("bodyguard_companion.gui.skin_player"));
        playerInput.setMaxLength(16);
        playerInput.setValue(skinPlayerDraft);
        playerInput.setHint(Component.translatable("bodyguard_companion.gui.skin_player"));
        playerInput.active = isOwner();
        addRenderableWidget(playerInput);
        Button applyOnline = Button.builder(Component.translatable("bodyguard_companion.gui.apply_skin"),
                button -> { skinPlayerDraft = playerInput.getValue(); send("skin_player", skinPlayerDraft); })
                .bounds(left + 230, top + 92, 90, 20).build();
        applyOnline.active = isOwner();
        addRenderableWidget(applyOnline);

        Button copyOwnerSkin = Button.builder(Component.translatable("bodyguard_companion.gui.skin.copy_owner"),
                button -> {
                    UUID companionKey = companion.getCompanionId() == null
                            ? companion.getUUID() : companion.getCompanionId();
                    // A local offline PNG has higher render priority; clear it so
                    // copying the owner's online skin takes effect immediately.
                    LocalSkinManager.reset(companionKey);
                    send("skin_owner", "");
                    skinStatus = Component.translatable("bodyguard_companion.local_skin.owner_applied");
                }).bounds(left + 12, top + 118, 308, 20).build();
        copyOwnerSkin.active = isOwner();
        addRenderableWidget(copyOwnerSkin);

        localSkinInput = new EditBox(font, left + 12, top + 154, 210, 20,
                Component.translatable("bodyguard_companion.gui.local_skin_file"));
        localSkinInput.setMaxLength(64);
        localSkinInput.setValue(localSkinDraft);
        localSkinInput.setHint(Component.translatable("bodyguard_companion.gui.local_skin_file"));
        localSkinInput.active = isOwner();
        addRenderableWidget(localSkinInput);
        Button applyLocal = Button.builder(Component.translatable("bodyguard_companion.gui.local_skin_apply"),
                button -> {
                    localSkinDraft = localSkinInput.getValue();
                    UUID companionKey = companion.getCompanionId() == null
                            ? companion.getUUID() : companion.getCompanionId();
                    skinStatus = LocalSkinManager.apply(companionKey, localSkinDraft);
                }).bounds(left + 230, top + 154, 90, 20).build();
        applyLocal.active = isOwner();
        addRenderableWidget(applyLocal);

        Button openFolder = Button.builder(Component.translatable("bodyguard_companion.gui.local_skin_folder"),
                button -> skinStatus = LocalSkinManager.openSkinFolder())
                .bounds(left + 12, top + 182, 150, 20).build();
        openFolder.active = isOwner();
        addRenderableWidget(openFolder);
        Button reset = Button.builder(Component.translatable("bodyguard_companion.companion.skin.default"),
                button -> {
                    UUID companionKey = companion.getCompanionId() == null
                            ? companion.getUUID() : companion.getCompanionId();
                    LocalSkinManager.reset(companionKey);
                    send("skin_reset", "");
                    skinStatus = Component.translatable("bodyguard_companion.local_skin.reset");
                }).bounds(left + 170, top + 182, 150, 20).build();
        reset.active = isOwner();
        addRenderableWidget(reset);
    }

    private void buildSettings(int left, int top) {
        Tooltip followDistanceTooltip = Tooltip.create(
                Component.translatable("bodyguard_companion.gui.follow_distance.tooltip"));
        Button closer = Button.builder(Component.translatable("bodyguard_companion.gui.follow_closer"),
                button -> send("follow_distance",
                        Integer.toString(Math.max(3, companion.getFollowDistance() - 8))))
                .tooltip(followDistanceTooltip)
                .bounds(left + 12, top + 92, 150, 20).build();
        closer.active = isOwner();
        addRenderableWidget(closer);
        Button farther = Button.builder(Component.translatable("bodyguard_companion.gui.follow_farther"),
                button -> send("follow_distance",
                        Integer.toString(Math.min(128, companion.getFollowDistance() + 8))))
                .tooltip(followDistanceTooltip)
                .bounds(left + 170, top + 92, 150, 20).build();
        farther.active = isOwner();
        addRenderableWidget(farther);

        Button smallerArea = Button.builder(Component.translatable("bodyguard_companion.gui.work_radius_smaller"),
                button -> send("work_radius",
                        Integer.toString(Math.max(4, companion.getWorkRadius() - 2))))
                .bounds(left + 12, top + 124, 150, 20).build();
        smallerArea.active = isOwner();
        addRenderableWidget(smallerArea);
        Button largerArea = Button.builder(Component.translatable("bodyguard_companion.gui.work_radius_larger"),
                button -> send("work_radius",
                        Integer.toString(Math.min(16, companion.getWorkRadius() + 2))))
                .bounds(left + 170, top + 124, 150, 20).build();
        largerArea.active = isOwner();
        addRenderableWidget(largerArea);

        // Language follows the local Minecraft client. AI credentials are not
        // requested or transmitted by this offline-first build.
    }

    private void buildSearch(int left, int top) {
        biomeSearchInput = new EditBox(font, left + 12, top + 88, 210, 20,
                Component.translatable("bodyguard_companion.gui.search.biome.placeholder"));
        biomeSearchInput.setMaxLength(128);
        biomeSearchInput.setValue(biomeSearchDraft);
        biomeSearchInput.setHint(Component.translatable("bodyguard_companion.gui.search.biome.placeholder"));
        biomeSearchInput.active = isPrimaryOwner();
        addRenderableWidget(biomeSearchInput);
        Button findBiome = Button.builder(Component.translatable("bodyguard_companion.gui.search.find"),
                button -> {
                    biomeSearchDraft = biomeSearchInput.getValue().strip();
                    send("find_biome", biomeSearchDraft);
                }).bounds(left + 230, top + 88, 90, 20).build();
        findBiome.active = isPrimaryOwner();
        addRenderableWidget(findBiome);

        structureSearchInput = new EditBox(font, left + 12, top + 128, 210, 20,
                Component.translatable("bodyguard_companion.gui.search.structure.placeholder"));
        structureSearchInput.setMaxLength(128);
        structureSearchInput.setValue(structureSearchDraft);
        structureSearchInput.setHint(Component.translatable("bodyguard_companion.gui.search.structure.placeholder"));
        structureSearchInput.active = isPrimaryOwner();
        addRenderableWidget(structureSearchInput);
        Button findStructure = Button.builder(Component.translatable("bodyguard_companion.gui.search.find"),
                button -> {
                    structureSearchDraft = structureSearchInput.getValue().strip();
                    send("find_structure", structureSearchDraft);
                }).bounds(left + 230, top + 128, 90, 20).build();
        findStructure.active = isPrimaryOwner();
        addRenderableWidget(findStructure);

        itemSearchInput = new EditBox(font, left + 12, top + 168, 210, 20,
                Component.translatable("bodyguard_companion.gui.search.item.placeholder"));
        itemSearchInput.setMaxLength(128);
        itemSearchInput.setValue(itemSearchDraft);
        itemSearchInput.setHint(Component.translatable("bodyguard_companion.gui.search.item.placeholder"));
        itemSearchInput.active = isOwner();
        addRenderableWidget(itemSearchInput);
        Button collectItem = Button.builder(Component.translatable("bodyguard_companion.gui.search.collect"),
                button -> {
                    itemSearchDraft = itemSearchInput.getValue().strip();
                    send("collect_item", itemSearchDraft);
                }).bounds(left + 230, top + 168, 90, 20).build();
        collectItem.active = isOwner();
        addRenderableWidget(collectItem);
    }

    private void buildOwnership(int left, int top) {
        ownerInput = new EditBox(font, left + 12, top + 104, 205, 20,
                Component.translatable("bodyguard_companion.gui.transfer_player"));
        ownerInput.setMaxLength(16);
        ownerInput.setValue(ownerDraft);
        ownerInput.setHint(Component.translatable("bodyguard_companion.gui.transfer_player"));
        ownerInput.active = isPrimaryOwner();
        addRenderableWidget(ownerInput);

        Button transfer = Button.builder(Component.translatable(transferArmed
                        ? "bodyguard_companion.gui.confirm_transfer"
                        : "bodyguard_companion.gui.transfer"),
                button -> {
                    if (!transferArmed) {
                        ownerDraft = ownerInput.getValue().strip();
                        if (!ownerDraft.isBlank()) {
                            transferTargetDraft = ownerDraft;
                            transferArmed = true;
                            buildWidgets();
                        }
                    } else {
                        send("transfer_owner", transferTargetDraft);
                        transferArmed = false;
                        transferTargetDraft = "";
                        ownerDraft = "";
                        buildWidgets();
                    }
                }).bounds(left + 230, top + 104, 90, 20).build();
        transfer.active = isPrimaryOwner();
        addRenderableWidget(transfer);

        Button cancel = Button.builder(Component.translatable("bodyguard_companion.gui.cancel"),
                button -> {
                    transferArmed = false;
                    transferTargetDraft = "";
                    ownerDraft = "";
                    buildWidgets();
                }).bounds(left + 12, top + 134, 150, 20).build();
        cancel.active = isPrimaryOwner() && transferArmed;
        addRenderableWidget(cancel);
    }

    private void buildAccess(int left, int top) {
        if (!isPrimaryOwner()) {
            Button denied = Button.builder(Component.translatable("bodyguard_companion.access.owner_only"),
                    button -> {}).bounds(left + 12, top + 96, 308, 20).build();
            denied.active = false;
            addRenderableWidget(denied);
            return;
        }

        memberInput = new EditBox(font, left + 12, top + 92, 205, 20,
                Component.translatable("bodyguard_companion.access.player"));
        memberInput.setMaxLength(16);
        memberInput.setValue(memberDraft);
        memberInput.setResponder(value -> memberDraft = value);
        memberInput.setHint(Component.translatable("bodyguard_companion.access.player"));
        addRenderableWidget(memberInput);

        Button role = Button.builder(Component.translatable("bodyguard_companion.access.role",
                        Component.translatable("bodyguard_companion.access.role."
                                + memberRoleDraft.name().toLowerCase(Locale.ROOT))),
                button -> {
                    memberRoleDraft = memberRoleDraft == CompanionRole.MANAGER ? CompanionRole.MEMBER
                            : memberRoleDraft == CompanionRole.MEMBER ? CompanionRole.VIEWER : CompanionRole.MANAGER;
                    buildWidgets();
                }).bounds(left + 12, top + 120, 150, 20).build();
        addRenderableWidget(role);

        Button invite = Button.builder(Component.translatable("bodyguard_companion.access.invite"),
                button -> {
                    String playerName = memberInput.getValue().strip();
                    if (!playerName.isBlank()) send("invite_member", playerName + "|" + memberRoleDraft.name());
                }).bounds(left + 170, top + 120, 150, 20).build();
        invite.active = companion.getAuthorizedMembers().size() < 24;
        addRenderableWidget(invite);

        ArrayList<Map.Entry<UUID, CompanionRole>> members =
                new ArrayList<>(companion.getAuthorizedMembers().entrySet());
        members.sort(Comparator.comparing(entry -> entry.getKey().toString()));
        int pageCount = Math.max(1, (members.size() + 3) / 4);
        memberPage = Math.max(0, Math.min(memberPage, pageCount - 1));
        int start = memberPage * 4;
        for (int i = 0; i < 4 && start + i < members.size(); i++) {
            Map.Entry<UUID, CompanionRole> entry = members.get(start + i);
            UUID playerId = entry.getKey();
            CompanionRole currentRole = entry.getValue();
            int y = top + 140 + i * 17;
            String shortId = playerId.toString().substring(0, 8);
            Button identity = Button.builder(Component.literal(shortId), button -> {})
                    .bounds(left + 12, y, 82, 16).build();
            identity.active = false;
            addRenderableWidget(identity);
            CompanionRole nextRole = currentRole == CompanionRole.MANAGER ? CompanionRole.MEMBER
                    : currentRole == CompanionRole.MEMBER ? CompanionRole.VIEWER : CompanionRole.MANAGER;
            addRenderableWidget(Button.builder(Component.translatable("bodyguard_companion.access.role."
                            + currentRole.name().toLowerCase(Locale.ROOT)),
                    button -> send("member_role", playerId + "|" + nextRole.name()))
                    .bounds(left + 100, y, 132, 16).build());
            addRenderableWidget(Button.builder(Component.translatable("bodyguard_companion.access.revoke"),
                    button -> send("revoke_member", playerId.toString()))
                    .bounds(left + 238, y, 82, 16).build());
        }
        if (pageCount > 1) {
            Button previous = Button.builder(Component.literal("<"), button -> {
                memberPage = Math.max(0, memberPage - 1);
                buildWidgets();
            }).bounds(left + 12, top + 212, 26, 14).build();
            previous.active = memberPage > 0;
            addRenderableWidget(previous);
            Button page = Button.builder(Component.literal((memberPage + 1) + "/" + pageCount),
                    button -> {}).bounds(left + 42, top + 212, 42, 14).build();
            page.active = false;
            addRenderableWidget(page);
            Button next = Button.builder(Component.literal(">"), button -> {
                memberPage = Math.min(pageCount - 1, memberPage + 1);
                buildWidgets();
            }).bounds(left + 88, top + 212, 26, 14).build();
            next.active = memberPage + 1 < pageCount;
            addRenderableWidget(next);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        int left = width / 2 - 184;
        int top = height / 2 - 130;
        // Layered, low-contrast surfaces keep the management screen readable
        // without hiding the world completely.
        graphics.fill(left - 2, top - 2, left + 370, top + 262, 0x66000000);
        graphics.fill(left, top, left + 368, top + 260, 0xF0121A26);
        graphics.fillGradient(left, top, left + 368, top + 28, 0xFF344B62, 0xFF202D3D);
        graphics.fill(left, top + 28, left + 3, top + 260, 0xFF5B9A91);
        graphics.fill(left + 3, top + 82, left + 365, top + 83, 0xFF34495D);
        graphics.fill(left + 8, top + 90, left + 360, top + 228, 0xAA1B2633);
        graphics.fill(left + 8, top + 90, left + 360, top + 91, 0xFF31465A);
        graphics.drawCenteredString(font, title, width / 2, top + 9, 0xFFF3F6FA);
        Player viewer = minecraft == null ? null : minecraft.player;
        CompanionRole viewerRole = viewer == null ? null : companion.getRoleFor(viewer.getUUID());
        Component roleLabel = Component.translatable(viewerRole == null
                ? "bodyguard_companion.gui.read_only"
                : "bodyguard_companion.gui.role." + viewerRole.name().toLowerCase(Locale.ROOT));
        graphics.drawString(font, Component.translatable("bodyguard_companion.gui.owner_status", roleLabel),
                left + 12, top + 84, 0xD0D8E0, false);
        Component queueCount = Component.translatable("bodyguard_companion.gui.queue_count",
                companion.getQueuedWorkCount(), CompanionProfile.MAX_QUEUED_WORK_ORDERS);
        graphics.drawString(font, queueCount, left + 360 - font.width(queueCount), top + 84, 0xD0D8E0, false);

        if (tab == Tab.OVERVIEW) {
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.owner_name",
                    companion.getOwnerName().isBlank() ? "—" : companion.getOwnerName()),
                    left + 12, top + 92, 0xD0D8E0, false);
            Component displayName = companion.getCustomName() == null
                    ? companion.getDisplayName() : companion.getCustomName();
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.name_value", displayName),
                    left + 12, top + 106, 0xFFFFFF, false);
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.entity_status",
                    companion.isAlive() ? Component.translatable("bodyguard_companion.gui.active") :
                            Component.translatable("bodyguard_companion.gui.unavailable")),
                    left + 12, top + 122, 0xD0D8E0, false);
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.mode_value",
                    Component.translatable("bodyguard_companion.mode."
                            + companion.getMode().name().toLowerCase(Locale.ROOT))),
                    left + 12, top + 138, 0xD0D8E0, false);
            float maxHealth = Math.max(1.0F, companion.getMaxHealth());
            float health = Math.max(0.0F, Math.min(maxHealth, companion.getHealth()));
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.health",
                    (int) health, (int) maxHealth), left + 12, top + 154, 0xFFFFFF, false);
            int barWidth = 320;
            int filledWidth = Math.round(barWidth * (health / maxHealth));
            graphics.fill(left + 12, top + 169, left + 12 + barWidth, top + 175, 0xFF4A2630);
            if (filledWidth > 0) {
                graphics.fill(left + 12, top + 169, left + 12 + filledWidth, top + 175, 0xFF52B788);
            }
            Component activeWork = Component.translatable("bodyguard_companion.work_order."
                    + companion.getWorkOrder().name().toLowerCase(Locale.ROOT));
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.work.current", activeWork),
                    left + 12, top + 186, 0xFFF3F6FA, false);
            Component taskStatus = Component.translatable(companion.getWorkStatus().translationKey());
            Component statusLine = Component.translatable("bodyguard_companion.gui.work.status", taskStatus);
            graphics.drawString(font, font.split(statusLine, 336).get(0),
                    left + 12, top + 201, 0xFFB8DCCF, false);
        } else if (tab == Tab.BEHAVIOR) {
            // The four mode controls and follow-player field are self-explanatory;
            // avoid placing helper text over the first row of buttons.
        } else if (tab == Tab.WORK) {
            Component activeWork = Component.translatable("bodyguard_companion.work_order."
                    + companion.getWorkOrder().name().toLowerCase(Locale.ROOT));
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.work.current", activeWork),
                    left + 12, top + 96, 0xFFF3F6FA, false);
            Component taskStatus = Component.translatable(companion.getWorkStatus().translationKey());
            Component statusLine = Component.translatable("bodyguard_companion.gui.work.status", taskStatus);
            graphics.drawString(font, font.split(statusLine, 336).get(0),
                    left + 12, top + 216, 0xFFB8DCCF, false);
        } else if (tab == Tab.EQUIPMENT) {
            drawEquipmentLine(graphics, left + 12, top + 94, "mainhand", EquipmentSlot.MAINHAND);
            drawEquipmentLine(graphics, left + 170, top + 94, "offhand", EquipmentSlot.OFFHAND);
            drawEquipmentLine(graphics, left + 12, top + 122, "head", EquipmentSlot.HEAD);
            drawEquipmentLine(graphics, left + 170, top + 122, "chest", EquipmentSlot.CHEST);
            drawEquipmentLine(graphics, left + 12, top + 150, "legs", EquipmentSlot.LEGS);
            drawEquipmentLine(graphics, left + 170, top + 150, "feet", EquipmentSlot.FEET);
        } else if (tab == Tab.IDENTITY) {
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.name_hint"),
                    left + 12, top + 96, 0xD0D8E0, false);
        } else if (tab == Tab.APPEARANCE) {
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.skin_hint"),
                    left + 12, top + 96, 0xD0D8E0, false);
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.local_skin_hint"),
                    left + 12, top + 166, 0xD0D8E0, false);
            if (!skinStatus.getString().isBlank()) {
                graphics.drawString(font, font.split(skinStatus, 120).get(0),
                        left + 12, top + 236, 0xFFE4C76B, false);
            }
        } else if (tab == Tab.OWNERSHIP) {
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.ownership_hint"),
                    left + 12, top + 96, 0xFFFFFF, false);
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.ownership_warning"),
                    left + 12, top + 114, 0xD0D8E0, false);
            if (transferArmed) {
                graphics.drawString(font, Component.translatable("bodyguard_companion.gui.confirm_transfer_to",
                        transferTargetDraft), left + 12, top + 186, 0xFFFFCC66, false);
            }
        } else if (tab == Tab.SEARCH) {
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.search.biome.label"),
                    left + 12, top + 100, 0xFFFFFF, false);
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.search.structure.label"),
                    left + 12, top + 140, 0xFFFFFF, false);
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.search.item.label"),
                    left + 12, top + 180, 0xFFFFFF, false);
            if (!searchStatus.getString().isBlank()) {
                graphics.drawString(font, font.split(searchStatus, 336).get(0),
                        left + 12, top + 214, 0xFFB8DCCF, false);
            }
        } else if (tab == Tab.SETTINGS) {
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.follow_distance",
                    companion.getFollowDistance()), left + 12, top + 106, 0xFFFFFF, false);
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.work_radius",
                    companion.getWorkRadius()), left + 12, top + 138, 0xFFFFFF, false);
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.language_hint"),
                    left + 12, top + 166, 0xFFFFFF, false);
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.ai_hint"),
                    left + 12, top + 184, 0xD0D8E0, false);
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.death_hint"),
                    left + 12, top + 202, 0xFFFFFF, false);
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.hiring_hint"),
                    left + 12, top + 218, 0xD0D8E0, false);
        }

        if (!canUseEveryday()) {
            graphics.drawCenteredString(font,
                    Component.translatable("bodyguard_companion.error.not_authorized"),
                    width / 2, top + 192, 0xFFFF7777);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Match the configured inventory key (E by default), just like vanilla
        // inventory screens. Keep the key available to a focused EditBox so
        // typing a name/username/filename cannot accidentally close this screen.
        boolean typing = getFocused() instanceof EditBox editBox && editBox.isFocused();
        if (!typing && minecraft != null
                && minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void removed() {
        setFocused(null);
        searchStatus = Component.empty();
        nameInput = null;
        playerInput = null;
        ownerInput = null;
        localSkinInput = null;
        biomeSearchInput = null;
        structureSearchInput = null;
        itemSearchInput = null;
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
