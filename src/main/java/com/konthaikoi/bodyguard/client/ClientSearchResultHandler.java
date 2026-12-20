package com.konthaikoi.bodyguard.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Client-only presentation for server-authoritative Explore results. */
public final class ClientSearchResultHandler {
    private ClientSearchResultHandler() {}

    public static void show(Component message) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof CompanionScreen screen) {
            screen.setSearchResult(message);
        } else if (minecraft.player != null) {
            minecraft.player.sendSystemMessage(message);
        }
    }
}
