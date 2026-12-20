package com.konthaikoi.bodyguard.network;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/** Small server-authoritative channel for Companion GUI actions. */
public final class CompanionNetwork {
    private static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(BodyguardCompanion.MOD_ID, "main"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private static boolean registered;

    private CompanionNetwork() {}

    public static void register() {
        if (registered) return;
        registered = true;
        CHANNEL.registerMessage(0, CompanionActionPacket.class,
                CompanionActionPacket::encode,
                CompanionActionPacket::decode,
                CompanionActionPacket::handle);
    }
}
