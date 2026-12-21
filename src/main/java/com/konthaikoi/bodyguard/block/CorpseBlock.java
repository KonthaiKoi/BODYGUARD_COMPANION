package com.konthaikoi.bodyguard.block;

import com.konthaikoi.bodyguard.menu.CorpseMenu;
import com.konthaikoi.bodyguard.service.CompanionLifecycleService;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.network.NetworkHooks;

/** Permanent corpse handle. Breaking it never drops the record-owned contents. */
public final class CorpseBlock extends BaseEntityBlock {
    public CorpseBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CorpseBlockEntity(pos, state);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos,
                                 Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer serverPlayer)
                || !(level.getBlockEntity(pos) instanceof CorpseBlockEntity corpse)
                || !corpse.matches(corpse.getCorpseId(), corpse.getCompanionId(), corpse.getDeathGeneration())
                || !CompanionLifecycleService.canOpenCorpseAt(serverPlayer, corpse.getCorpseId(),
                        corpse.getCompanionId(), corpse.getDeathGeneration(), pos)) {
            player.displayClientMessage(Component.translatable(
                    "bodyguard_companion.corpse.no_access"), true);
            return InteractionResult.CONSUME;
        }

        NetworkHooks.openScreen(serverPlayer,
                new net.minecraft.world.SimpleMenuProvider(
                        (id, inventory, user) -> new CorpseMenu(id, inventory, corpse.getCorpseId(),
                                corpse.getCompanionId(), corpse.getDeathGeneration(), pos),
                        Component.translatable("bodyguard_companion.corpse.title")),
                buffer -> {
                    buffer.writeUUID(corpse.getCorpseId());
                    buffer.writeUUID(corpse.getCompanionId());
                    buffer.writeLong(corpse.getDeathGeneration());
                    buffer.writeBlockPos(pos);
                    buffer.writeBoolean(false);
                });
        return InteractionResult.CONSUME;
    }

    @Override
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        return List.of();
    }
}
