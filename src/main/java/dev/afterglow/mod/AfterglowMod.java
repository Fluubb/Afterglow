package dev.afterglow.mod;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class AfterglowMod implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("afterglow");
    private static PackManager packs;

    @Override
    public void onInitializeClient() {
        packs = new PackManager(FabricLoader.getInstance().getGameDir());
        LOGGER.info("Afterglow loaded");
    }

    public static PackManager packs() {
        return packs;
    }
}
