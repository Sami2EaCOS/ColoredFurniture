package fr.samiracle.cfurniture;

import com.hypixel.hytale.assetstore.map.BlockTypeAssetMap;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionSyncData;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.meta.state.ItemContainerState;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.checkerframework.checker.nullness.compatqual.NonNullDecl;

public class ColorFurnitureInteraction extends SimpleInstantInteraction {

    public static final BuilderCodec<ColorFurnitureInteraction> CODEC = BuilderCodec
            .builder(ColorFurnitureInteraction.class, ColorFurnitureInteraction::new, SimpleInstantInteraction.CODEC)
            .build();

    private static final String CLASSIC_COLORANT_PREFIX = "Colorant_Classic_";
    private static final String GLOWY_COLORANT_PREFIX = "Colorant_Glowy_";

    @Override
    protected void firstRun(
            @NonNullDecl InteractionType type,
            @NonNullDecl InteractionContext context,
            @NonNullDecl CooldownHandler cooldownHandler
    ) {
        InteractionSyncData syncData = context.getState();

        ItemStack heldItem = context.getHeldItem();
        BlockPosition target = context.getTargetBlock();
        if (target == null) {
            syncData.state = InteractionState.Failed;
            return;
        }

        ColorantData colorant = resolveColorant(heldItem);
        if (colorant == null) {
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

        boolean[] changed = {false};

        context.getCommandBuffer().run(store -> {
            EntityStore entityStore = store.getExternalData();
            World world = entityStore.getWorld();

            long chunkIndex = ChunkUtil.indexChunkFromBlock(x, z);
            WorldChunk chunk = world.getChunkIfInMemory(chunkIndex);
            if (chunk == null) {
                return;
            }
            if (!applyTintChange(chunk, x, y, z, colorant)) {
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

    static boolean applyTintChange(WorldChunk chunk, int x, int y, int z, ColorantData colorant) {
        if (chunk == null) {
            return false;
        }

        BlockTypeAssetMap<String, BlockType> blockTypeMap = BlockType.getAssetMap();
        int currentBlockId = chunk.getBlock(x, y, z);
        BlockType currentType = blockTypeMap.getAsset(currentBlockId);
        if (currentType == null) {
            return false;
        }

        String currentId = currentType.getId();
        if (currentId == null) {
            return false;
        }

        String baseId = ColoredFurniture.normalizeBaseId(currentId);
        if (baseId == null || !ColoredFurniture.getRecolorableBlockIds().contains(baseId)) {
            return false;
        }

        String targetBaseId;
        int targetBaseIndex;
        BlockType targetBaseType;

        if (colorant != null) {
            String tintedBaseId = colorant.glowy()
                    ? ColoredFurniture.buildGlowyTintedId(baseId, colorant.colorName())
                    : ColoredFurniture.buildClassicTintedId(baseId, colorant.colorName());

            int tintedBaseIndex = blockTypeMap.getIndex(tintedBaseId);
            if (tintedBaseIndex == BlockTypeAssetMap.NOT_FOUND) {
                return false;
            }

            BlockType tintedBaseType = blockTypeMap.getAsset(tintedBaseIndex);
            if (tintedBaseType == null) {
                return false;
            }

            targetBaseId = tintedBaseId;
            targetBaseIndex = tintedBaseIndex;
            targetBaseType = tintedBaseType;
        } else {
            if (!currentId.contains("_Tint_")) {
                return false;
            }

            int baseIndex = blockTypeMap.getIndex(baseId);
            if (baseIndex == BlockTypeAssetMap.NOT_FOUND) {
                return false;
            }

            BlockType baseType = blockTypeMap.getAsset(baseIndex);
            if (baseType == null) {
                return false;
            }

            targetBaseId = baseId;
            targetBaseIndex = baseIndex;
            targetBaseType = baseType;
        }

        String stateKey = currentType.getStateForBlock(currentType);
        if (stateKey == null) {
            stateKey = "default";
        }

        String targetId = targetBaseId;
        String stateTargetId = targetBaseType.getBlockKeyForState(stateKey);
        if (stateTargetId != null) {
            targetId = stateTargetId;
        }

        int targetIndex = blockTypeMap.getIndex(targetId);
        if (targetIndex == BlockTypeAssetMap.NOT_FOUND) {
            if (!targetId.equals(targetBaseId)) {
                targetIndex = targetBaseIndex;
            } else {
                return false;
            }
        }

        int rotation = chunk.getRotationIndex(x, y, z);
        int filler = chunk.getFiller(x, y, z);
        var blockState = chunk.getState(x, y, z);

        SimpleItemContainer savedContainer = null;
        if (blockState instanceof ItemContainerState) {
            var container = ((ItemContainerState) blockState).getItemContainer();
            if (container instanceof SimpleItemContainer) {
                savedContainer = ((SimpleItemContainer) container).clone();
                container.clear();
            }
        }

        int setBlockSettings = SetBlockSettings.NO_DROP_ITEMS;

        try {
            BlockType targetType = blockTypeMap.getAsset(targetIndex);
            if (targetType == null) {
                return false;
            }

            chunk.setBlock(x, y, z, targetIndex, targetType, rotation, filler, setBlockSettings);

            int newBlockId = chunk.getBlock(x, y, z);
            if (newBlockId != targetIndex) {
                return false;
            }

            return true;
        } finally {
            if (savedContainer != null) {
                var newState = chunk.getState(x, y, z);
                if (newState instanceof ItemContainerState itemState) {
                    if (itemState.getChunk() != null) {
                        itemState.setItemContainer(savedContainer);
                    }
                }
            }
        }
    }

    private static ColorantData resolveColorant(ItemStack heldItem) {
        if (heldItem == null || heldItem.isEmpty()) {
            return null;
        }

        String itemId = heldItem.getItemId();
        if (itemId.startsWith(CLASSIC_COLORANT_PREFIX)) {
            String color = itemId.substring(CLASSIC_COLORANT_PREFIX.length());
            if (!color.isEmpty()) {
                return new ColorantData(color, false);
            }

            return null;
        }

        if (itemId.startsWith(GLOWY_COLORANT_PREFIX)) {
            String color = itemId.substring(GLOWY_COLORANT_PREFIX.length());
            if (!color.isEmpty()) {
                return new ColorantData(color, true);
            }

            return null;
        }

        return null;
    }

}
