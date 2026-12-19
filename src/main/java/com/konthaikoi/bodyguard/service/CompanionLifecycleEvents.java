package com.konthaikoi.bodyguard.service;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.data.CompanionProfile;
import com.konthaikoi.bodyguard.data.CompanionSavedData;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Reconciles loaded entity behavior with the persistent server-side companion profile. */
@Mod.EventBusSubscriber(modid = BodyguardCompanion.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CompanionLifecycleEvents {
    private CompanionLifecycleEvents() {}

    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof BodyguardEntity companion)
                || !(event.getLevel() instanceof ServerLevel level)
                || companion.getCompanionId() == null) {
            return;
        }

        CompanionProfile profile = CompanionSavedData.get(level)
                .getProfile(companion.getCompanionId());
        if (profile != null) {
            companion.setFollowTargetId(profile.getFollowTargetId());
            companion.setMode(profile.getMode());
        }
    }
}
