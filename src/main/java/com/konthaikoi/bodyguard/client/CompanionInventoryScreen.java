package com.konthaikoi.bodyguard.client;

import com.konthaikoi.bodyguard.menu.CompanionMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

public final class CompanionInventoryScreen extends AbstractContainerScreen<CompanionMenu> {
    public CompanionInventoryScreen(CompanionMenu menu, net.minecraft.world.entity.player.Inventory inventory,
                                    Component title) {
        super(menu, inventory, title);
        imageWidth = 236;
        imageHeight = 204;
        inventoryLabelY = 100;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        graphics.fill(x, y, x + imageWidth, y + imageHeight, 0xF018202B);
        graphics.fill(x, y, x + imageWidth, y + 16, 0xFF34465B);
        graphics.fill(x + 5, y + 16, x + 57, y + 108, 0xFF202C3A);
        graphics.fill(x + 59, y + 16, x + 231, y + 76, 0xFF202C3A);
        graphics.fill(x + 5, y + 108, x + 231, y + 198, 0xFF202C3A);
        for (int i = 0; i < 6; i++) {
            int sx = x + (i < 2 ? 8 : 30);
            int sy = y + (i < 2 ? 18 + i * 22 : 18 + (i - 2) * 22);
            graphics.fill(sx - 1, sy - 1, sx + 17, sy + 17, 0xFF59697B);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, Component.translatable("bodyguard_companion.gui.inventory.title"), 7, 4, 0xFFFFFF, false);
        graphics.drawString(font, Component.translatable("bodyguard_companion.gui.inventory.storage"), 62, 4, 0xDCE6F0, false);
        graphics.drawString(font, Component.translatable("container.inventory"), 8, 101, 0xFFFFFF, false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }
}
