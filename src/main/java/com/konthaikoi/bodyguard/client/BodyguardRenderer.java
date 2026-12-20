package com.konthaikoi.bodyguard.client;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.registry.ModEntityTypes;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Renders the Companion with its selected online player's Minecraft skin. */
@Mod.EventBusSubscriber(
        modid = BodyguardCompanion.MOD_ID,
        bus = Mod.EventBusSubscriber.Bus.MOD,
        value = Dist.CLIENT
)
public final class BodyguardRenderer extends MobRenderer<BodyguardEntity, HumanoidModel<BodyguardEntity>> {
    private static final Map<UUID, ResourceLocation> SKIN_CACHE = new HashMap<>();

    public BodyguardRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), 0.5F);
        this.addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()));
        this.addLayer(new ItemInHandLayer<>(this, context.getItemInHandRenderer()));
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntityTypes.BODYGUARD.get(), BodyguardRenderer::new);
    }

    @Override
    public ResourceLocation getTextureLocation(BodyguardEntity entity) {
        UUID companionId = entity.getCompanionId();
        ResourceLocation localSkin = LocalSkinManager.getTexture(
                companionId == null ? entity.getUUID() : companionId);
        if (localSkin != null) return localSkin;

        UUID sourceId = entity.getSkinSourceId();
        if (sourceId == null) return DefaultPlayerSkin.getDefaultSkin(entity.getUUID());

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getConnection() != null) {
            PlayerInfo source = minecraft.getConnection().getPlayerInfo(sourceId);
            if (source != null && source.isSkinLoaded()) {
                ResourceLocation skin = source.getSkinLocation();
                SKIN_CACHE.put(sourceId, skin);
                return skin;
            }
        }

        // Keep the already-loaded texture available if the skin source leaves
        // the server after the Companion has copied its appearance.
        return SKIN_CACHE.getOrDefault(sourceId, DefaultPlayerSkin.getDefaultSkin(sourceId));
    }
}
