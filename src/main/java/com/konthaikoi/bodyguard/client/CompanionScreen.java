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
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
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
    private enum Tab { OVERVIEW, BEHAVIOR, WORK, EQUIPMENT, PROFILE, SETTINGS, EXPLORE, MANAGEMENT }
    private enum SearchCategory { ITEMS, BIOMES, PLACES }
    private enum ExploreView { SEARCH, ROUTE }
    private enum ManagementView { MEMBERS, TRANSFER }
    private record SearchEntry(String id, String label) {}

    private final BodyguardEntity companion;
    private Tab tab = Tab.OVERVIEW;
    private ExploreView exploreView = ExploreView.SEARCH;
    private ManagementView managementView = ManagementView.MEMBERS;
    private boolean queueMode;
    private EditBox nameInput;
    private EditBox playerInput;
    private EditBox ownerInput;
    private EditBox memberInput;
    private String memberDraft = "";
    private CompanionRole memberRoleDraft = CompanionRole.MANAGER;
    private int memberPage;
    private EditBox localSkinInput;
    private EditBox searchQueryInput;
    private EditBox scanChunkInput;
    private String searchQueryDraft = "";
    private String scanChunkDraft = "256";
    private SearchCategory searchCategory = SearchCategory.ITEMS;
    private SearchCategory cachedSearchCategory;
    private List<SearchEntry> searchCatalogCache = List.of();
    private List<SearchEntry> filteredSearchEntries = List.of();
    private final List<Button> searchResultButtons = new ArrayList<>();
    private Button searchPreviousButton;
    private Button searchNextButton;
    private int searchScrollOffset;
    private double searchDrawerTop;
    private double searchDrawerBottom;
    private double searchDrawerLeft;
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
        searchQueryInput = null;
        scanChunkInput = null;
        searchResultButtons.clear();
        searchPreviousButton = null;
        searchNextButton = null;
        if (tab != Tab.PROFILE) skinStatus = Component.empty();
        if (tab != Tab.EXPLORE) searchStatus = Component.empty();
        int left = width / 2 - 184;
        int top = height / 2 - 130;
        Tab[] tabs = Tab.values();
        for (int i = 0; i < tabs.length; i++) {
            final Tab selected = tabs[i];
            int column = i % 4;
            int row = i / 4;
            Component tabLabel = Component.translatable("bodyguard_companion.gui.tab."
                    + selected.name().toLowerCase(Locale.ROOT));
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
            case EQUIPMENT -> buildEquipment(left, contentTop);
            case PROFILE -> buildProfile(left, contentTop);
            case SETTINGS -> buildSettings(left, contentTop);
            case EXPLORE -> buildExplorePage(left, contentTop);
            case MANAGEMENT -> buildManagementPage(left, contentTop);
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

    private void buildWork(int left, int top) {
        // Gathering, farming and construction are all work orders, so keep
        // them together in one predictable two-column grid.
        addWorkButton(left + 12, top + 88, "woodcutting");
        addWorkButton(left + 170, top + 88, "stone_mining");
        addWorkButton(left + 12, top + 110, "ore_mining");
        addWorkButton(left + 170, top + 110, "farming");
        addWorkButton(left + 12, top + 132, "planting");
        addWorkButton(left + 170, top + 132, "collect_items");
        addWorkButton(left + 12, top + 154, "build_platform");
        addWorkButton(left + 170, top + 154, "build_wall");
        addQueueModeToggle(left + 12, top + 180, 308);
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

    private void buildProfile(int left, int top) {
        nameInput = new EditBox(font, left + 12, top + 72, 210, 20,
                Component.translatable("bodyguard_companion.companion.name"));
        nameInput.setMaxLength(32);
        nameInput.setValue(nameDraft);
        nameInput.setHint(Component.translatable("bodyguard_companion.companion.name"));
        nameInput.active = isOwner();
        addRenderableWidget(nameInput);

        Button rename = Button.builder(Component.translatable("bodyguard_companion.companion.rename"),
                button -> { nameDraft = nameInput.getValue(); send("rename", nameDraft); })
                .bounds(left + 230, top + 72, 90, 20).build();
        rename.active = isOwner();
        addRenderableWidget(rename);

        Button resetName = Button.builder(Component.translatable("bodyguard_companion.companion.rename.reset"),
                button -> { nameDraft = ""; send("rename_reset", ""); })
                .bounds(left + 12, top + 95, 308, 18).build();
        resetName.active = isOwner();
        addRenderableWidget(resetName);

        playerInput = new EditBox(font, left + 12, top + 118, 210, 20,
                Component.translatable("bodyguard_companion.gui.skin_player"));
        playerInput.setMaxLength(16);
        playerInput.setValue(skinPlayerDraft);
        playerInput.setHint(Component.translatable("bodyguard_companion.gui.skin_player"));
        playerInput.active = isOwner();
        addRenderableWidget(playerInput);

        Button applyOnline = Button.builder(Component.translatable("bodyguard_companion.gui.apply_skin"),
                button -> { skinPlayerDraft = playerInput.getValue(); send("skin_player", skinPlayerDraft); })
                .bounds(left + 230, top + 118, 90, 20).build();
        applyOnline.active = isOwner();
        addRenderableWidget(applyOnline);

        Button copyOwnerSkin = Button.builder(Component.translatable("bodyguard_companion.gui.skin.copy_owner"),
                button -> {
                    UUID companionKey = companion.getCompanionId() == null
                            ? companion.getUUID() : companion.getCompanionId();
                    LocalSkinManager.reset(companionKey);
                    send("skin_owner", "");
                    showSkinStatus(Component.translatable("bodyguard_companion.local_skin.owner_applied"));
                }).bounds(left + 12, top + 141, 308, 18).build();
        copyOwnerSkin.active = isOwner();
        addRenderableWidget(copyOwnerSkin);

        localSkinInput = new EditBox(font, left + 12, top + 164, 210, 20,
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
                    showSkinStatus(LocalSkinManager.apply(companionKey, localSkinDraft));
                }).bounds(left + 230, top + 164, 90, 20).build();
        applyLocal.active = isOwner();
        addRenderableWidget(applyLocal);

        Button openFolder = Button.builder(Component.translatable("bodyguard_companion.gui.local_skin_folder"),
                button -> showSkinStatus(LocalSkinManager.openSkinFolder()))
                .bounds(left + 12, top + 187, 150, 18).build();
        openFolder.active = isOwner();
        addRenderableWidget(openFolder);

        Button resetSkin = Button.builder(Component.translatable("bodyguard_companion.companion.skin.default"),
                button -> {
                    UUID companionKey = companion.getCompanionId() == null
                            ? companion.getUUID() : companion.getCompanionId();
                    LocalSkinManager.reset(companionKey);
                    send("skin_reset", "");
                    showSkinStatus(Component.translatable("bodyguard_companion.local_skin.reset"));
                }).bounds(left + 170, top + 187, 150, 18).build();
        resetSkin.active = isOwner();
        addRenderableWidget(resetSkin);
    }

    private void showSkinStatus(Component message) {
        skinStatus = message == null ? Component.empty() : message;
        if (minecraft != null && minecraft.player != null && !skinStatus.getString().isBlank()) {
            minecraft.player.displayClientMessage(skinStatus, false);
        }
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

    private void buildExplorePage(int left, int top) {
        addExploreViewButton(left + 12, top + 68, ExploreView.SEARCH,
                "bodyguard_companion.gui.explore.view.search");
        addExploreViewButton(left + 170, top + 68, ExploreView.ROUTE,
                "bodyguard_companion.gui.explore.view.route");
        if (exploreView == ExploreView.SEARCH) {
            buildSearchDrawer(left, top);
        } else {
            buildExploreControls(left, top);
        }
    }

    private void addExploreViewButton(int x, int y, ExploreView view, String key) {
        Component label = Component.translatable(key);
        if (exploreView == view) label = Component.literal("◆ ").append(label);
        addRenderableWidget(Button.builder(label, button -> {
            exploreView = view;
            if (view == ExploreView.SEARCH) {
                searchScrollOffset = 0;
                searchStatus = Component.empty();
                searchCatalogCache = List.of();
                cachedSearchCategory = null;
            }
            buildWidgets();
        }).bounds(x, y, 150, 18).build());
    }

    private void buildSearchDrawer(int left, int top) {
        searchDrawerLeft = left + 12;
        searchDrawerTop = top + 132;
        searchDrawerBottom = top + 190;

        SearchCategory[] categories = SearchCategory.values();
        for (int i = 0; i < categories.length; i++) {
            SearchCategory selected = categories[i];
            Button categoryButton = Button.builder(
                    Component.translatable("bodyguard_companion.gui.search.category."
                            + selected.name().toLowerCase(Locale.ROOT)),
                    button -> {
                        searchCategory = selected;
                        searchScrollOffset = 0;
                        searchQueryDraft = "";
                        searchStatus = Component.empty();
                        searchCatalogCache = List.of();
                        cachedSearchCategory = null;
                        buildWidgets();
                    }).bounds(left + 12 + i * 104, top + 90, 96, 16).build();
            categoryButton.active = isOwner();
            addRenderableWidget(categoryButton);
        }

        searchQueryInput = new EditBox(font, left + 12, top + 110, 308, 18,
                Component.translatable("bodyguard_companion.gui.search.query.placeholder"));
        searchQueryInput.setMaxLength(128);
        searchQueryInput.setValue(searchQueryDraft);
        searchQueryInput.setHint(Component.translatable("bodyguard_companion.gui.search.query.placeholder"));
        searchQueryInput.active = isOwner();
        searchQueryInput.setResponder(value -> {
            searchQueryDraft = value;
            searchScrollOffset = 0;
            refreshSearchRows();
        });
        addRenderableWidget(searchQueryInput);

        for (int row = 0; row < 3; row++) {
            final int selectedRow = row;
            Button result = Button.builder(Component.empty(),
                    button -> selectSearchEntry(selectedRow))
                    .bounds(left + 12, top + 132 + row * 18, 308, 16).build();
            result.visible = false;
            result.active = false;
            searchResultButtons.add(result);
            addRenderableWidget(result);
        }

        searchPreviousButton = Button.builder(Component.literal("<"),
                button -> scrollSearchResults(-3))
                .bounds(left + 12, top + 190, 82, 16).build();
        searchNextButton = Button.builder(Component.literal(">"),
                button -> scrollSearchResults(3))
                .bounds(left + 238, top + 190, 82, 16).build();
        searchPreviousButton.active = false;
        searchNextButton.active = false;
        addRenderableWidget(searchPreviousButton);
        addRenderableWidget(searchNextButton);
        refreshSearchRows();
    }

    private void buildExploreControls(int left, int top) {
        scanChunkInput = new EditBox(font, left + 12, top + 112, 92, 18,
                Component.translatable("bodyguard_companion.gui.explore.count"));
        scanChunkInput.setMaxLength(5);
        scanChunkInput.setValue(scanChunkDraft);
        scanChunkInput.setHint(Component.literal("1-10000"));
        scanChunkInput.active = isOwner();
        addRenderableWidget(scanChunkInput);

        Button start = Button.builder(Component.translatable("bodyguard_companion.gui.explore.start"), button -> {
            scanChunkDraft = scanChunkInput.getValue().strip();
            send("explore_start", scanChunkDraft);
        }).bounds(left + 112, top + 112, 208, 18).build();
        start.active = isOwner();
        addRenderableWidget(start);

        Button pause = Button.builder(Component.translatable("bodyguard_companion.gui.explore.pause"),
                button -> send("explore_pause", ""))
                .bounds(left + 12, top + 138, 96, 18).build();
        pause.active = isOwner() && (companion.getExplorationState() == 1
                || companion.getExplorationState() == 4);
        addRenderableWidget(pause);

        Button resume = Button.builder(Component.translatable("bodyguard_companion.gui.explore.resume"),
                button -> send("explore_resume", ""))
                .bounds(left + 116, top + 138, 96, 18).build();
        resume.active = isOwner() && companion.getExplorationState() == 2;
        addRenderableWidget(resume);

        Button stop = Button.builder(Component.translatable("bodyguard_companion.gui.explore.stop"),
                button -> send("explore_stop", ""))
                .bounds(left + 220, top + 138, 100, 18).build();
        stop.active = isOwner() && (companion.getExplorationState() == 1
                || companion.getExplorationState() == 2 || companion.getExplorationState() == 4);
        addRenderableWidget(stop);
    }

    private void ensureSearchCatalog() {
        if (cachedSearchCategory == searchCategory) return;
        List<SearchEntry> entries = new ArrayList<>();
        if (searchCategory == SearchCategory.ITEMS) {
            for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
                Item item = BuiltInRegistries.ITEM.get(id);
                if (!isSearchableResourceItem(id, item)) continue;
                String display = Component.translatable(item.getDescriptionId()).getString();
                entries.add(new SearchEntry(id.toString(), display));
            }
        } else if (minecraft != null && minecraft.level != null
                && searchCategory == SearchCategory.BIOMES) {
            var registry = minecraft.level.registryAccess().registryOrThrow(Registries.BIOME);
            for (ResourceLocation id : registry.keySet()) {
                entries.add(new SearchEntry(id.toString(), prettyRegistryName(id)));
            }
        } else if (minecraft != null && minecraft.level != null
                && searchCategory == SearchCategory.PLACES) {
            var registry = minecraft.level.registryAccess().registryOrThrow(Registries.STRUCTURE);
            registry.getTagNames().map(TagKey::location).distinct().sorted()
                    .forEach(id -> entries.add(new SearchEntry(id.toString(), "#" + prettyRegistryName(id))));
        }
        entries.sort(Comparator.comparing(SearchEntry::label, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(SearchEntry::id));
        searchCatalogCache = List.copyOf(entries);
        cachedSearchCategory = searchCategory;
        filterSearchCatalog();
    }

    private boolean isSearchableResourceItem(ResourceLocation id, Item item) {
        if (item == null) return false;
        String path = id.getPath().toLowerCase(Locale.ROOT);
        List<String> excluded = List.of("sword", "bow", "crossbow", "trident", "weapon",
                "gun", "rifle", "pistol", "shotgun", "knife", "dagger", "ammo", "bullet",
                "grenade", "explosive", "tnt", "bomb", "launcher", "firearm", "potion",
                "drug", "cannabis", "marijuana", "cigarette", "tobacco", "vape",
                "beer", "wine", "vodka", "whiskey", "firework");
        if (excluded.stream().anyMatch(path::contains)) return false;
        return item instanceof BlockItem || item.isEdible()
                || path.contains("ingot") || path.contains("gem") || path.contains("ore")
                || path.contains("raw_") || path.contains("crystal") || path.contains("seed")
                || path.contains("wheat") || path.contains("leather") || path.contains("string")
                || path.contains("coal") || path.contains("redstone") || path.contains("lapis")
                || path.contains("diamond") || path.contains("emerald") || path.contains("quartz");
    }

    private String prettyRegistryName(ResourceLocation id) {
        // Keep registry namespaces and technical IDs out of the player-facing drawer.
        return id.getPath().replace('_', ' ');
    }

    private void filterSearchCatalog() {
        String query = searchQueryDraft == null ? "" : searchQueryDraft.strip().toLowerCase(Locale.ROOT);
        filteredSearchEntries = query.isBlank() ? searchCatalogCache
                : searchCatalogCache.stream()
                        .filter(entry -> entry.id().toLowerCase(Locale.ROOT).contains(query)
                                || entry.label().toLowerCase(Locale.ROOT).contains(query))
                        .toList();
        int maxOffset = Math.max(0, filteredSearchEntries.size() - 3);
        searchScrollOffset = Math.max(0, Math.min(searchScrollOffset, maxOffset));
    }

    private void refreshSearchRows() {
        ensureSearchCatalog();
        filterSearchCatalog();
        int startIndex = searchScrollOffset;
        for (int row = 0; row < searchResultButtons.size(); row++) {
            Button button = searchResultButtons.get(row);
            int index = startIndex + row;
            if (index < filteredSearchEntries.size()) {
                SearchEntry entry = filteredSearchEntries.get(index);
                button.setMessage(Component.literal(font.plainSubstrByWidth(entry.label(), 300)));
                button.visible = true;
                button.active = isOwner();
            } else {
                button.visible = false;
                button.active = false;
            }
        }
        int maxOffset = Math.max(0, filteredSearchEntries.size() - 3);
        if (searchPreviousButton != null) searchPreviousButton.active = isOwner() && searchScrollOffset > 0;
        if (searchNextButton != null) searchNextButton.active = isOwner() && searchScrollOffset < maxOffset;
    }

    private void scrollSearchResults(int amount) {
        int maxOffset = Math.max(0, filteredSearchEntries.size() - 3);
        searchScrollOffset = Math.max(0, Math.min(maxOffset, searchScrollOffset + amount));
        refreshSearchRows();
    }

    private void selectSearchEntry(int row) {
        int index = searchScrollOffset + row;
        if (index < 0 || index >= filteredSearchEntries.size()) return;
        SearchEntry entry = filteredSearchEntries.get(index);
        switch (searchCategory) {
            case ITEMS -> send("search_item", entry.id());
            case BIOMES -> send("find_biome", entry.id());
            case PLACES -> send("find_structure", entry.id());
        }
        searchStatus = Component.literal(entry.label());
    }

    private void buildManagementPage(int left, int top) {
        addManagementViewButton(left + 12, top + 68, ManagementView.MEMBERS,
                "bodyguard_companion.gui.management.view.members");
        addManagementViewButton(left + 170, top + 68, ManagementView.TRANSFER,
                "bodyguard_companion.gui.management.view.transfer");
        if (managementView == ManagementView.MEMBERS) {
            buildAccess(left, top);
        } else {
            buildOwnership(left, top);
        }
    }

    private void addManagementViewButton(int x, int y, ManagementView view, String key) {
        Component label = Component.translatable(key);
        if (managementView == view) label = Component.literal("◆ ").append(label);
        addRenderableWidget(Button.builder(label, button -> {
            managementView = view;
            buildWidgets();
        }).bounds(x, y, 150, 18).build());
    }

    private void buildOwnership(int left, int top) {
        ownerInput = new EditBox(font, left + 12, top + 124, 205, 20,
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
                }).bounds(left + 230, top + 124, 90, 20).build();
        transfer.active = isPrimaryOwner();
        addRenderableWidget(transfer);

        Button cancel = Button.builder(Component.translatable("bodyguard_companion.gui.cancel"),
                button -> {
                    transferArmed = false;
                    transferTargetDraft = "";
                    ownerDraft = "";
                    buildWidgets();
                }).bounds(left + 12, top + 152, 150, 18).build();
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
        int pageCount = Math.max(1, (members.size() + 2) / 3);
        memberPage = Math.max(0, Math.min(memberPage, pageCount - 1));
        int start = memberPage * 3;
        for (int i = 0; i < 3 && start + i < members.size(); i++) {
            Map.Entry<UUID, CompanionRole> entry = members.get(start + i);
            UUID playerId = entry.getKey();
            CompanionRole currentRole = entry.getValue();
            int y = top + 140 + i * 17;
            String shortId = playerId.toString().substring(0, 8);
            String memberName = Component.translatable(
                    "bodyguard_companion.access.member.offline", shortId).getString();
            if (minecraft != null && minecraft.getConnection() != null) {
                var playerInfo = minecraft.getConnection().getPlayerInfo(playerId);
                if (playerInfo != null && playerInfo.getProfile() != null) {
                    memberName = playerInfo.getProfile().getName();
                }
            }
            Component memberLabel = Component.literal(font.plainSubstrByWidth(memberName, 76));
            Button identity = Button.builder(memberLabel, button -> {})
                    .tooltip(Tooltip.create(Component.literal(memberName + "\n" + playerId)))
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
            }).bounds(left + 12, top + 194, 26, 14).build();
            previous.active = memberPage > 0;
            addRenderableWidget(previous);
            Button page = Button.builder(Component.literal((memberPage + 1) + "/" + pageCount),
                    button -> {}).bounds(left + 42, top + 194, 42, 14).build();
            page.active = false;
            addRenderableWidget(page);
            Button next = Button.builder(Component.literal(">"), button -> {
                memberPage = Math.min(pageCount - 1, memberPage + 1);
                buildWidgets();
            }).bounds(left + 88, top + 194, 26, 14).build();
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
            Component taskStatus = Component.translatable(companion.getWorkStatus().translationKey());
            Component currentStatus = Component.translatable("bodyguard_companion.gui.work.current_status",
                    activeWork, taskStatus);
            graphics.drawString(font, font.split(currentStatus, 336).get(0),
                    left + 12, top + 96, 0xFFF3F6FA, false);
        } else if (tab == Tab.EQUIPMENT) {
            drawEquipmentLine(graphics, left + 12, top + 94, "mainhand", EquipmentSlot.MAINHAND);
            drawEquipmentLine(graphics, left + 170, top + 94, "offhand", EquipmentSlot.OFFHAND);
            drawEquipmentLine(graphics, left + 12, top + 122, "head", EquipmentSlot.HEAD);
            drawEquipmentLine(graphics, left + 170, top + 122, "chest", EquipmentSlot.CHEST);
            drawEquipmentLine(graphics, left + 12, top + 150, "legs", EquipmentSlot.LEGS);
            drawEquipmentLine(graphics, left + 170, top + 150, "feet", EquipmentSlot.FEET);
        } else if (tab == Tab.MANAGEMENT && managementView == ManagementView.TRANSFER) {
            graphics.drawString(font, font.split(
                    Component.translatable("bodyguard_companion.gui.ownership_hint"), 336).get(0),
                    left + 12, top + 116, 0xFFFFFF, false);
            graphics.drawString(font, font.split(
                    Component.translatable("bodyguard_companion.gui.ownership_warning"), 336).get(0),
                    left + 12, top + 134, 0xD0D8E0, false);
            if (transferArmed) {
                Component confirmation = Component.translatable("bodyguard_companion.gui.confirm_transfer_to",
                        transferTargetDraft);
                graphics.drawString(font, font.split(confirmation, 308).get(0),
                        left + 12, top + 202, 0xFFFFCC66, false);
            }
        } else if (tab == Tab.EXPLORE && exploreView == ExploreView.SEARCH) {
            int first = filteredSearchEntries.isEmpty() ? 0 : searchScrollOffset + 1;
            int last = Math.min(filteredSearchEntries.size(), searchScrollOffset + 3);
            Component footer = searchStatus.getString().isBlank()
                    ? Component.translatable("bodyguard_companion.gui.search.range",
                            first, last, filteredSearchEntries.size())
                    : Component.literal(font.plainSubstrByWidth(searchStatus.getString(), 140));
            graphics.drawCenteredString(font, footer, left + 184, top + 218, 0xFFFFFF);
        } else if (tab == Tab.EXPLORE && exploreView == ExploreView.ROUTE) {
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.explore.hint"),
                    left + 12, top + 116, 0xD0D8E0, false);
            int state = companion.getExplorationState();
            Component status = Component.translatable(switch (state) {
                case 1 -> "bodyguard_companion.gui.explore.status.active";
                case 2 -> "bodyguard_companion.gui.explore.status.paused";
                case 3 -> "bodyguard_companion.gui.explore.status.complete";
                case 4 -> "bodyguard_companion.gui.explore.status.travelling";
                default -> "bodyguard_companion.gui.explore.status.idle";
            });
            graphics.drawString(font, status, left + 12, top + 188, 0xFFFFFF, false);
            int total = Math.max(1, companion.getExplorationTotal());
            int progress = Math.max(0, Math.min(total, companion.getExplorationProgress()));
            graphics.drawString(font, Component.translatable("bodyguard_companion.gui.explore.progress",
                    progress, companion.getExplorationTotal()),
                    left + 12, top + 204, 0xFFB8DCCF, false);
            int barWidth = 308;
            graphics.fill(left + 12, top + 218, left + 12 + barWidth, top + 224, 0xFF273542);
            int filledWidth = Math.round(barWidth * (progress / (float) total));
            if (filledWidth > 0) {
                graphics.fill(left + 12, top + 218, left + 12 + filledWidth, top + 224, 0xFF52B788);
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

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (tab == Tab.EXPLORE && exploreView == ExploreView.SEARCH
                && mouseX >= searchDrawerLeft && mouseX <= searchDrawerLeft + 308
                && mouseY >= searchDrawerTop && mouseY <= searchDrawerBottom) {
            scrollSearchResults(delta > 0.0D ? -1 : 1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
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
        searchQueryInput = null;
        scanChunkInput = null;
        searchResultButtons.clear();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
