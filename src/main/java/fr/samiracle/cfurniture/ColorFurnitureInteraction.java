package fr.samiracle.cfurniture;

import com.hypixel.hytale.assetstore.map.BlockTypeAssetMap;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionSyncData;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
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

        BlockPosition target = context.getTargetBlock();
        if (target == null) {
            syncData.state = InteractionState.Failed;
            return;
        }

        ColorantData colorant = resolveColorant(context.getHeldItem());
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

            BlockTypeAssetMap<String, BlockType> blockTypeMap = BlockType.getAssetMap();
            int currentBlockId = chunk.getBlock(x, y, z);

            BlockType currentType = blockTypeMap.getAsset(currentBlockId);
            if (currentType == null) {
                return;
            }

            String baseId = ColoredFurniture.normalizeBaseId(currentType.getId());

            if (baseId == null || !ColoredFurniture.getRecolorableBlockIds().contains(baseId)) {
                return;
            }

            String tintedBaseId = colorant.glowy()
                    ? ColoredFurniture.buildGlowyTintedId(baseId, colorant.colorName())
                    : ColoredFurniture.buildClassicTintedId(baseId, colorant.colorName());;

            int tintedBaseIndex = blockTypeMap.getIndex(tintedBaseId);
            if (tintedBaseIndex == BlockTypeAssetMap.NOT_FOUND) {
                return;
            }

            BlockType tintedBaseType = blockTypeMap.getAsset(tintedBaseIndex);
            if (tintedBaseType == null) {
                return;
            }

            String stateKey = currentType.getStateForBlock(currentType);
            if (stateKey == null) {
                stateKey = "default";
            }

            String tintedId = tintedBaseId;
            String stateTintedId = tintedBaseType.getBlockKeyForState(stateKey);
            if (stateTintedId != null) {
                tintedId = stateTintedId;
            }

            int tintedIndex = blockTypeMap.getIndex(tintedId);
            if (tintedIndex == BlockTypeAssetMap.NOT_FOUND) {
                if (!tintedId.equals(tintedBaseId)) {
                    tintedIndex = tintedBaseIndex;
                } else {
                    return;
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
                BlockType tintedType = blockTypeMap.getAsset(tintedIndex);
                if (tintedType == null) {
                    return;
                }

                chunk.setBlock(x, y, z, tintedIndex, tintedType, rotation, filler, setBlockSettings);

                int newBlockId = chunk.getBlock(x, y, z);
                if (newBlockId != tintedIndex) {
                    return;
                }

                syncData.state = InteractionState.Finished;
                changed[0] = true;
            } finally {
                if (savedContainer != null) {
                    var newState = chunk.getState(x, y, z);
                    if (newState instanceof ItemContainerState) {
                        ItemContainerState itemState = (ItemContainerState) newState;
                        if (itemState.getChunk() != null) {
                            itemState.setItemContainer(savedContainer);
                        }
                    }
                }
            }
        });

        if (!changed[0]) {
            syncData.state = InteractionState.Failed;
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
