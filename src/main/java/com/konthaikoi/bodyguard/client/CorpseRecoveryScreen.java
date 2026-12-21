package com.konthaikoi.bodyguard.client;

import com.konthaikoi.bodyguard.menu.CorpseMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/** Compact recovery screen; it deliberately exposes no revival or hiring control. */
public final class CorpseRecoveryScreen extends AbstractContainerScreen<CorpseMenu> {
    public CorpseRecoveryScreen(CorpseMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = 176;
        this.imageHeight = 190;
        this.inventoryLabelY = 91;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int left = (width - imageWidth) / 2;
        int top = (height - imageHeight) / 2;
        graphics.fill(left, top, left + imageWidth, top + imageHeight, 0xF018202B);
        graphics.fill(left, top, left + imageWidth, top + 22, 0xFF354B60);
        graphics.fill(left + 5, top + 25, left + 171, top + 100, 0xAA101820);
        graphics.fill(left + 5, top + 102, left + 171, top + 186, 0xAA101820);
        graphics.fill(left, top + 100, left + imageWidth, top + 102, 0xFF405366);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, 8, 7, 0xFFFFFF, false);
        graphics.drawString(font, Component.translatable("container.inventory"),
                inventoryLabelX, inventoryLabelY, 0xD0D8E0, false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }
}
