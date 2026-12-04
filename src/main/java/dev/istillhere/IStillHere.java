package dev.istillhere;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class IStillHere implements ModInitializer {
	public static final String MOD_ID = "i_still_here";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("I Still Here loaded");
	}
}
