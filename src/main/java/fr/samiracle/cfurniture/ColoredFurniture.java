package fr.samiracle.cfurniture;

import com.hypixel.hytale.assetstore.AssetPack;
import com.hypixel.hytale.assetstore.AssetUpdateQuery;
import com.hypixel.hytale.assetstore.RawAsset;
import com.hypixel.hytale.assetstore.codec.ContainedAssetCodec;
import com.hypixel.hytale.common.plugin.PluginManifest;
import com.hypixel.hytale.server.core.asset.AssetModule;
import com.hypixel.hytale.server.core.asset.LoadAssetEvent;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.StateData;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import org.bson.*;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.logging.Level;

public class ColoredFurniture extends JavaPlugin {

    private static final String TINT_DELIMITER = "_Tint_";
    private static final String GLOWY_DELIMITER = "_Glowy";
    private static final String CLASSIC_DELIMITER = "_Classic";

    private static final Set<String> CATEGORY_PREFIXES = Set.of("Furniture.", "Structural.");

    private static final Map<String, String> PAINT_COLORS = Map.of(
            "Blue", "#295dee",
            "Cyan", "#29d4ee",
            "Green", "#29ee29",
            "Pink", "#ee29de",
            "Purple", "#b529ee",
            "Red", "#ee2929",
            "White", "#f3dde2",
            "Yellow", "#eede29");

    private static final Set<String> recolorableBlockIds = new HashSet<>();

    public ColoredFurniture(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        super.setup();

        getEventRegistry().register(LoadAssetEvent.PRIORITY_LOAD_LATE, LoadAssetEvent.class,
                _ -> injectPetalTintItemsForBlocks());

        this.getCodecRegistry(Interaction.CODEC).register("ColoredFurniture.Color_Furniture",
                ColorFurnitureInteraction.class, ColorFurnitureInteraction.CODEC);
    }

    private String resolvePackName() {
        AssetModule assetModule = AssetModule.get();
        PluginManifest manifest = getManifest();
        if (assetModule != null) {
            for (AssetPack pack : assetModule.getAssetPacks()) {
                if (manifest.equals(pack.getManifest())) {
                    return pack.getName();
                }
            }
        }

        return getIdentifier().toString();
    }

    private void injectPetalTintItemsForBlocks() {
        List<String> baseItemIds = new ArrayList<>(Item.getAssetMap().getAssetMap().keySet());
        List<RawAsset<String>> rawAssets = new ArrayList<>();

        for (String itemId : baseItemIds) {
            if (itemId.contains(TINT_DELIMITER)) {
                continue;
            }

            Item item = Item.getAssetMap().getAsset(itemId);
            if (item == null || item == Item.UNKNOWN || !item.hasBlockType()) {
                continue;
            }

            if (!hasRecolorableCategory(item.getCategories())) {
                continue;
            }

            Path basePath = Item.getAssetMap().getPath(itemId);
            if (basePath == null) {
                continue;
            }

            try {
                String json = Files.readString(basePath, StandardCharsets.UTF_8);
                BsonDocument document = BsonDocument.parse(json);
                BsonDocument blockType = document.getDocument("BlockType", null);
                if (blockType == null) {
                    continue;
                }

                recolorableBlockIds.add(itemId);

                for (Map.Entry<String, String> color : PAINT_COLORS.entrySet()) {
                    String tintedId = buildClassicTintedId(itemId, color.getKey());

                    Item existing = Item.getAssetMap().getAsset(tintedId);
                    if (existing != null && existing != Item.UNKNOWN) {
                        continue;
                    }

                    BsonDocument tintedDocument = BsonDocument.parse(json);
                    tintedDocument.remove("Recipe");
                    tintedDocument.remove("BenchRequirement");

                    BsonDocument tintedBlockType = tintedDocument.getDocument("BlockType", null);
                    if (tintedBlockType == null) {
                        continue;
                    }

                    tintedBlockType.put("Tint", new BsonArray(List.of(new BsonString(color.getValue()))));

                    if (tintedBlockType.containsKey("Light")) {
                        BsonDocument light = tintedBlockType.getDocument("Light");
                        light.put("Color", new BsonString(color.getValue()));
                    }

                    applyConnectedBlockRuleSetTint(tintedBlockType, color.getKey(), false);

                    // Process State references to point to tinted variants
                    String tintSuffix = CLASSIC_DELIMITER + TINT_DELIMITER + color.getKey();
                    processStateReferences(tintedBlockType, itemId, tintSuffix, color.getValue(), false, basePath,
                            rawAssets);

                    Path tintedPath = basePath.getParent().resolve(tintedId + ".json");
                    rawAssets.add(new RawAsset<>(
                            tintedPath,
                            tintedId,
                            null,
                            0,
                            tintedDocument.toJson().toCharArray(),
                            null,
                            ContainedAssetCodec.Mode.NONE));
                }

                for (Map.Entry<String, String> color : PAINT_COLORS.entrySet()) {
                    String tintedId = buildGlowyTintedId(itemId, color.getKey());

                    Item existing = Item.getAssetMap().getAsset(tintedId);
                    if (existing != null && existing != Item.UNKNOWN) {
                        continue;
                    }

                    BsonDocument tintedDocument = BsonDocument.parse(json);
                    tintedDocument.remove("Recipe");
                    tintedDocument.remove("BenchRequirement");

                    BsonDocument tintedBlockType = tintedDocument.getDocument("BlockType", null);
                    if (tintedBlockType == null) {
                        continue;
                    }

                    tintedBlockType.put("Tint", new BsonArray(List.of(new BsonString(color.getValue()))));

                    BsonDocument light;
                    if (tintedBlockType.containsKey("Light")) {
                        light = tintedBlockType.getDocument("Light");
                        light.put("Color", new BsonString(color.getValue()));

                        int radius = 0;
                        if (light.containsKey("Radius")) {
                            radius = light.get("Radius").asInt32().getValue();
                        }

                        light.put("Radius", new BsonInt32(radius + 4));
                    } else {
                        light = new BsonDocument();
                        light.put("Color", new BsonString(color.getValue()));
                        light.put("Radius", new BsonInt32(4));
                    }
                    tintedBlockType.put("Light", light);

                    applyConnectedBlockRuleSetTint(tintedBlockType, color.getKey(), true);

                    // Process State references to point to tinted variants
                    String tintSuffix = GLOWY_DELIMITER + TINT_DELIMITER + color.getKey();
                    processStateReferences(tintedBlockType, itemId, tintSuffix, color.getValue(), true, basePath,
                            rawAssets);

                    Path tintedPath = basePath.getParent().resolve(tintedId + ".json");
                    rawAssets.add(new RawAsset<>(
                            tintedPath,
                            tintedId,
                            null,
                            0,
                            tintedDocument.toJson().toCharArray(),
                            null,
                            ContainedAssetCodec.Mode.NONE));
                }
            } catch (IOException e) {
                getLogger().at(Level.WARNING).withCause(e).log("Failed to build tinted assets for %s", itemId);
            }
        }

        if (rawAssets.isEmpty()) {
            return;
        }

        Item.getAssetStore().loadBuffersWithKeys(
                resolvePackName(),
                rawAssets,
                AssetUpdateQuery.DEFAULT,
                true);
    }

    private boolean hasRecolorableCategory(String[] categories) {
        if (categories == null) {
            return false;
        }
        for (String category : categories) {
            if (category == null) {
                continue;
            }
            for (String prefix : CATEGORY_PREFIXES) {
                if (category.startsWith(prefix)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static String buildClassicTintedId(String baseId, String colorName) {
        return baseId + CLASSIC_DELIMITER + TINT_DELIMITER + colorName;
    }

    public static String buildGlowyTintedId(String baseId, String colorName) {
        return baseId + GLOWY_DELIMITER + TINT_DELIMITER + colorName;
    }

    public static String normalizeBaseId(String blockId) {
        if (blockId == null) {
            return null;
        }

        blockId = blockId.replace("*", "");
        int stateIndex = blockId.indexOf("_State_");
        if (stateIndex >= 0) {
            blockId = blockId.substring(0, stateIndex);
        }

        int glowyTintIndex = blockId.indexOf(GLOWY_DELIMITER + TINT_DELIMITER);
        if (glowyTintIndex >= 0) {
            return blockId.substring(0, glowyTintIndex);
        }

        int classicTintIndex = blockId.indexOf(CLASSIC_DELIMITER + TINT_DELIMITER);
        if (classicTintIndex < 0) {
            return blockId;
        }

        return blockId.substring(0, classicTintIndex);
    }

    public static String resolveRecolorableBaseId(BlockType blockType) {
        if (blockType == null) {
            return null;
        }

        String resolved = resolveRecolorableBaseId(normalizeBaseId(blockType.getId()));
        if (resolved != null) {
            return resolved;
        }

        StateData stateData = blockType.getState();
        if (stateData == null) {
            return null;
        }

        return resolveRecolorableBaseId(normalizeBaseId(stateData.getId()));
    }

    private static String resolveRecolorableBaseId(String candidate) {
        if (candidate == null) {
            return null;
        }

        if (recolorableBlockIds.contains(candidate)) {
            return candidate;
        }

        String trimmed = candidate;
        while (true) {
            int underscore = trimmed.lastIndexOf('_');
            int dot = trimmed.lastIndexOf('.');
            int cut = Math.max(underscore, dot);
            if (cut <= 0) {
                return null;
            }

            trimmed = trimmed.substring(0, cut);
            if (recolorableBlockIds.contains(trimmed)) {
                return trimmed;
            }
        }
    }

    public static Set<String> getRecolorableBlockIds() {
        return Collections.unmodifiableSet(recolorableBlockIds);
    }

    private void applyConnectedBlockRuleSetTint(BsonDocument blockType, String colorName, boolean isGlowy) {
        BsonDocument ruleSet = blockType.getDocument("ConnectedBlockRuleSet", null);
        if (ruleSet == null) {
            return;
        }
        applyTintToBlockReferences(ruleSet, colorName, isGlowy);
    }

    private void applyTintToBlockReferences(BsonValue value, String colorName, boolean isGlowy) {
        if (value == null) {
            return;
        }
        if (value.isDocument()) {
            BsonDocument document = value.asDocument();
            for (String key : new ArrayList<>(document.keySet())) {
                BsonValue child = document.get(key);
                if (child == null) {
                    continue;
                }
                if (child.isString()) {
                    String updated = tintBlockReference(child.asString().getValue(), colorName, isGlowy);
                    if (!updated.equals(child.asString().getValue())) {
                        document.put(key, new BsonString(updated));
                    }
                } else {
                    applyTintToBlockReferences(child, colorName, isGlowy);
                }
            }
            return;
        }
        if (value.isArray()) {
            BsonArray array = value.asArray();
            for (int i = 0; i < array.size(); i++) {
                BsonValue child = array.get(i);
                if (child == null) {
                    continue;
                }
                if (child.isString()) {
                    String updated = tintBlockReference(child.asString().getValue(), colorName, isGlowy);
                    if (!updated.equals(child.asString().getValue())) {
                        array.set(i, new BsonString(updated));
                    }
                } else {
                    applyTintToBlockReferences(child, colorName, isGlowy);
                }
            }
        }
    }

    private static String tintBlockReference(String blockRef, String colorName, boolean isGlowy) {
        if (blockRef == null || blockRef.contains(TINT_DELIMITER)) {
            return blockRef;
        }
        String baseId = resolveRecolorableBaseId(blockRef);
        if (baseId == null) {
            return blockRef;
        }
        if (!blockRef.startsWith(baseId)) {
            return blockRef;
        }
        String tintedBase = isGlowy
                ? buildGlowyTintedId(baseId, colorName)
                : buildClassicTintedId(baseId, colorName);
        return tintedBase + blockRef.substring(baseId.length());
    }

    /**
     * Process State references in a tinted BlockType document.
     * Updates all block references in State.Blocks to point to tinted versions.
     * Also generates the state variant blocks with the same tint.
     *
     * @param tintedBlockType The BlockType document being modified
     * @param baseId          The base block ID (e.g., "Furniture_Chest")
     * @param tintSuffix      The tint suffix to apply (e.g., "_Classic_Tint_Blue")
     * @param colorHex        The color hex value for the tint
     * @param isGlowy         Whether this is a glowy variant (adds light)
     * @param basePath        The base path for the original block
     * @param rawAssets       The list to add generated state variant assets to
     */
    private void processStateReferences(
            BsonDocument tintedBlockType,
            String baseId,
            String tintSuffix,
            String colorHex,
            boolean isGlowy,
            Path basePath,
            List<RawAsset<String>> rawAssets) {

        if (!tintedBlockType.containsKey("State")) {
            return;
        }

        BsonDocument state = tintedBlockType.getDocument("State", null);
        if (state == null) {
            return;
        }

        // Update all block references in State.Blocks
        if (state.containsKey("Blocks")) {
            BsonDocument blocks = state.getDocument("Blocks", null);
            if (blocks != null) {
                for (String stateKey : new ArrayList<>(blocks.keySet())) {
                    BsonValue blockRef = blocks.get(stateKey);
                    if (blockRef.isString()) {
                        String oldBlockRef = blockRef.asString().getValue();
                        String newBlockRef = oldBlockRef + tintSuffix;
                        blocks.put(stateKey, new BsonString(newBlockRef));

                        // Generate the state variant block
                        generateStateVariantBlock(oldBlockRef, newBlockRef, colorHex, isGlowy, basePath, rawAssets);
                    }
                }
            }
        }
    }

    /**
     * Generate a state variant block (e.g., Chest_State_Closed ->
     * Chest_Classic_Tint_Blue_State_Closed)
     */
    private void generateStateVariantBlock(
            String originalStateBlockId,
            String tintedStateBlockId,
            String colorHex,
            boolean isGlowy,
            Path basePath,
            List<RawAsset<String>> rawAssets) {

        // Check if already exists
        Item existing = Item.getAssetMap().getAsset(tintedStateBlockId);
        if (existing != null && existing != Item.UNKNOWN) {
            return;
        }

        // Find and read the original state block
        Path stateBlockPath = Item.getAssetMap().getPath(originalStateBlockId);
        if (stateBlockPath == null) {
            // Try to find it relative to the basePath with common patterns
            stateBlockPath = basePath.getParent().resolve(originalStateBlockId + ".json");
            if (!java.nio.file.Files.exists(stateBlockPath)) {
                return;
            }
        }

        try {
            String json = Files.readString(stateBlockPath, StandardCharsets.UTF_8);
            BsonDocument stateDocument = BsonDocument.parse(json);
            stateDocument.remove("Recipe");
            stateDocument.remove("BenchRequirement");

            BsonDocument stateBlockType = stateDocument.getDocument("BlockType", null);
            if (stateBlockType == null) {
                return;
            }

            // Apply tint
            stateBlockType.put("Tint", new BsonArray(List.of(new BsonString(colorHex))));

            // Handle light for glowy variants
            if (isGlowy) {
                BsonDocument light;
                if (stateBlockType.containsKey("Light")) {
                    light = stateBlockType.getDocument("Light");
                    light.put("Color", new BsonString(colorHex));
                    int radius = light.containsKey("Radius") ? light.get("Radius").asInt32().getValue() : 0;
                    light.put("Radius", new BsonInt32(radius + 4));
                } else {
                    light = new BsonDocument();
                    light.put("Color", new BsonString(colorHex));
                    light.put("Radius", new BsonInt32(4));
                }
                stateBlockType.put("Light", light);
            } else if (stateBlockType.containsKey("Light")) {
                BsonDocument light = stateBlockType.getDocument("Light");
                light.put("Color", new BsonString(colorHex));
            }

            // Recursively process nested states
            processStateReferences(stateBlockType, originalStateBlockId,
                    tintedStateBlockId.substring(originalStateBlockId.length()),
                    colorHex, isGlowy, stateBlockPath, rawAssets);

            Path tintedPath = stateBlockPath.getParent().resolve(tintedStateBlockId + ".json");
            rawAssets.add(new RawAsset<>(
                    tintedPath,
                    tintedStateBlockId,
                    null,
                    0,
                    stateDocument.toJson().toCharArray(),
                    null,
                    ContainedAssetCodec.Mode.NONE));
        } catch (IOException e) {
            // Silently ignore - state block might not exist as a separate file
        }
    }

}
