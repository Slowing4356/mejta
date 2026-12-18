package com.mejta.mejtacosmetics;

import org.slf4j.Logger;

import net.fabricmc.loader.api.FabricLoader;

import com.mejta.mejtacore.api.AddonRegistrar;
import com.mejta.mejtacore.api.MejtaAddon;
import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.addon.AddonDefinition;
import com.mejta.mejtacore.api.config.ConfigHandle;

/**
 * MejtaCosmetics entrypoint: unlockable chat tags and vanish-aware purely visual particle cosmetics.
 */
public final class MejtaCosmetics implements MejtaAddon {
	public static final String ID = "mejtacosmetics";

	private static volatile ConfigHandle config;
	private static volatile Logger log;
	private static volatile CosmeticsService service;
	private static volatile CosmeticsEffects effects;

	@Override
	public void registerAddons(AddonRegistrar registrar) {
		registrar.register(AddonDefinition.builder(ID)
				.name("MejtaCosmetics")
				.version(FabricLoader.getInstance().getModContainer(ID)
						.map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("unknown"))
				.description("Unlockable chat tags and vanish-aware visual particle cosmetics")
				.icon("minecraft:firework_rocket")
				.config(CosmeticsSettings.SPEC)
				.permissions(CosmeticsPermissions.ALL)
				.onInitialize(ctx -> {
					config = ctx.config().orElseThrow();
					log = ctx.logger();
					CosmeticsStore store = new CosmeticsStore(MejtaCoreAPI.dataStore(ID));
					service = new CosmeticsService(store, config, log);
					effects = new CosmeticsEffects(service);
					config.addChangeListener(() -> service.reloadTags());
					CosmeticsCommands.register(service);
					CosmeticsHooks.register(service, effects);
					log.info("MejtaCosmetics initialized with {} chat tag(s)", service.tags().size());
				})
				.build());
	}

	public static ConfigHandle config() {
		return config;
	}

	public static Logger log() {
		return log;
	}

	public static CosmeticsService service() {
		return service;
	}

	public static CosmeticsEffects effects() {
		return effects;
	}
}
