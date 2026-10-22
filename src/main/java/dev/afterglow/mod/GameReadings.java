package dev.afterglow.mod;

import dev.afterglow.core.GameValues;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;

/** What packs are told about the player and the place they are in, read from the game once a frame. */
public final class GameReadings {
    /** Set when the game works out the sky: 0 is a full moon. */
    public static int moonPhase;

    /** The game's own biomes in the order it declares them: BIOME_PLAINS and the rest are these numbers. */
    private static final Map<String, Integer> NUMBERS = new LinkedHashMap<>();
    private static final Map<ResourceKey<?>, Integer> BY_KEY = new IdentityHashMap<>();

    static {
        for (Field field : Biomes.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == ResourceKey.class) {
                try {
                    BY_KEY.put((ResourceKey<?>) field.get(null), NUMBERS.size());
                    NUMBERS.put(field.getName().toUpperCase(Locale.ROOT), NUMBERS.size());
                } catch (IllegalAccessException | RuntimeException e) {
                    // Not readable: a pack that names this biome is told it is not defined.
                }
            }
        }
    }

    private GameReadings() {}

    static Map<String, Integer> biomeNumbers() {
        return NUMBERS;
    }

    /** The pack's id (less 10000) for a held block as placed, a lava bucket as lava; 0 for anything else. */
    private static int heldBlockId(net.minecraft.world.item.ItemStack stack) {
        net.minecraft.world.level.block.state.BlockState state = null;
        if (stack.is(net.minecraft.world.item.Items.LAVA_BUCKET)) {
            state = net.minecraft.world.level.block.Blocks.LAVA.defaultBlockState();
        } else if (stack.getItem() instanceof net.minecraft.world.item.BlockItem item) {
            state = item.getBlock().defaultBlockState();
        }
        int id = state == null ? 0 : BlockIds.idFor(state);
        return id >= 10000 ? id - 10000 : 0;
    }

    /** The light a held block gives when placed: a torch 14, glowstone 15, a lava bucket 15 as lava does. */
    private static int heldLight(net.minecraft.world.item.ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        if (stack.is(net.minecraft.world.item.Items.LAVA_BUCKET)) {
            return 15;
        }
        if (stack.getItem() instanceof net.minecraft.world.item.BlockItem item) {
            return item.getBlock().defaultBlockState().getLightEmission();
        }
        return 0;
    }

    /** A biome another mod added has no number: packs see -1, which matches none of the macros. */
    static GameValues read(CameraRenderState camera) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        LocalPlayer player = minecraft.player;
        float partialTick = camera.cameraEntityPartialTicks;
        float blindness = 0f;
        float nightVision = 0f;
        float darkness = 0f;
        if (player != null) {
            MobEffectInstance blind = player.getEffect(MobEffects.BLINDNESS);
            if (blind != null) {
                // As OptiFine and Iris report it: fading out over the effect's last second.
                blindness = blind.isInfiniteDuration() ? 1f : Math.clamp(blind.getDuration() / 20f, 0f, 1f);
            }
            if (player.hasEffect(MobEffects.NIGHT_VISION)) {
                nightVision = GameRenderer.nightVisionScale(player, partialTick);
            }
            darkness = player.getEffectBlendFactor(MobEffects.DARKNESS, partialTick);
        }
        int biome = -1;
        float temperature = 0f;
        int precipitation = 0;
        if (level != null && camera.blockPos != null) {
            Holder<Biome> holder = level.getBiome(camera.blockPos);
            biome = holder.unwrapKey().map(BY_KEY::get).orElse(-1);
            temperature = holder.value().getBaseTemperature();
            precipitation = switch (holder.value().getPrecipitationAt(camera.blockPos, level.getSeaLevel())) {
                case RAIN -> 1;
                case SNOW -> 2;
                default -> 0;
            };
        }
        // The block atlas's size, for atlasSize: it changes only when resource packs are reloaded.
        int atlasWidth = 0;
        int atlasHeight = 0;
        var atlas = minecraft.getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).getTexture();
        if (atlas != null && !atlas.isClosed()) {
            atlasWidth = atlas.getWidth(0);
            atlasHeight = atlas.getHeight(0);
        }
        int held = 0;
        int held2 = 0;
        int heldId = 0;
        int heldId2 = 0;
        if (player != null) {
            held = heldLight(player.getMainHandItem());
            held2 = heldLight(player.getOffhandItem());
            heldId = heldBlockId(player.getMainHandItem());
            heldId2 = heldBlockId(player.getOffhandItem());
        }
        float thunder = level == null ? 0f : level.getThunderLevel(1.0f);
        return new GameValues(blindness, nightVision, darkness, moonPhase, biome, temperature, precipitation,
            atlasWidth, atlasHeight, held, held2, heldId, heldId2, thunder);
    }
}
