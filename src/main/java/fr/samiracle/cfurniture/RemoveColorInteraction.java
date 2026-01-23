package fr.samiracle.cfurniture;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.*;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.checkerframework.checker.nullness.compatqual.NonNullDecl;

public class RemoveColorInteraction extends SimpleInstantInteraction {

    public static final BuilderCodec<RemoveColorInteraction> CODEC = BuilderCodec
            .builder(RemoveColorInteraction.class, RemoveColorInteraction::new, SimpleInstantInteraction.CODEC)
            .build();

    @Override
    protected void firstRun(
            @NonNullDecl InteractionType type,
            @NonNullDecl InteractionContext context,
            @NonNullDecl CooldownHandler cooldownHandler) {
        InteractionSyncData syncData = context.getState();

        BlockPosition target = context.getTargetBlock();
        if (target == null) {
            syncData.state = InteractionState.Failed;
            return;
        }

        int x = target.x;
        int y = target.y;
        int z = target.z;

        if (context.getCommandBuffer() == null) {
            syncData.state = InteractionState.Failed;
            return;
        }

        boolean[] changed = { false };

        context.getCommandBuffer().run(store -> {
            EntityStore entityStore = store.getExternalData();
            World world = entityStore.getWorld();

            long chunkIndex = ChunkUtil.indexChunkFromBlock(x, z);
            WorldChunk chunk = world.getChunkIfInMemory(chunkIndex);
            if (chunk == null) {
                return;
            }

            if (!ColorFurnitureInteraction.applyTintChange(chunk, x, y, z, null)) {
                return;
            }

            syncData.state = InteractionState.Finished;
            changed[0] = true;

            Player player = store.getComponent(context.getEntity(), Player.getComponentType());
            if (player == null || player.getGameMode() != GameMode.Creative) {
                ItemContainer container = context.getHeldItemContainer();
                short slot = context.getHeldItemSlot();
                if (container != null && slot >= 0) {
                    ItemStack stack = container.getItemStack(slot);
                    if (stack != null && !stack.isEmpty()) {
                        container.removeItemStackFromSlot(slot, 1);
                        context.setHeldItem(container.getItemStack(slot));
                    }
                }
            }
        });

        if (!changed[0]) {
            syncData.state = InteractionState.Failed;
        }
    }
}
