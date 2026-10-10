package dev.afterglow.mod;

import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class AfterglowMod implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("afterglow");

    @Override
    public void onInitializeClient() {
        LOGGER.info("Afterglow loaded");
    }
}
