package com.konthaikoi.bodyguard.network;

import com.konthaikoi.bodyguard.client.ClientSearchResultHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** Delivers exploration feedback to the requesting owner's client GUI. */
public final class CompanionSearchResultPacket {
    private final Component message;

    public CompanionSearchResultPacket(Component message) {
        this.message = message == null ? Component.empty() : message;
    }

    public static void encode(CompanionSearchResultPacket packet, FriendlyByteBuf buffer) {
        buffer.writeComponent(packet.message);
    }

    public static CompanionSearchResultPacket decode(FriendlyByteBuf buffer) {
        return new CompanionSearchResultPacket(buffer.readComponent());
    }

    public static void handle(CompanionSearchResultPacket packet,
                              Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ClientSearchResultHandler.show(packet.message)));
        context.setPacketHandled(true);
    }
}
