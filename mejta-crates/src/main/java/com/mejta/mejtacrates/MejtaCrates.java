package com.mejta.mejtacrates;

import java.util.List;

import org.slf4j.Logger;

import com.google.gson.JsonObject;

import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import com.mejta.mejtacore.api.AddonRegistrar;
import com.mejta.mejtacore.api.MejtaAddon;
import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.addon.AddonDefinition;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacrates.data.Crate;
import com.mejta.mejtacrates.data.CrateStore;
import com.mejta.mejtacrates.data.DefaultCrates;
import com.mejta.mejtacrates.world.CrateHolograms;

/**
 * MejtaCrates entrypoint. Registers the addon with MejtaCore (settings, permissions, commands), then wires
 * crates into the game's events. Server-side only; vanilla clients need nothing.
 */
public final class MejtaCrates implements MejtaAddon {
	public static final String ID = "mejtacrates";

	private static volatile ConfigHandle config;
	private static volatile Logger log;
	private static volatile CrateService service;
	private static volatile ClaimService claimService;
	private static volatile KeyAllScheduler keyAllScheduler;
	private static volatile CrateHolograms holograms;

	@Override
	public void registerAddons(AddonRegistrar registrar) {
		registrar.register(AddonDefinition.builder(ID)
				.name("MejtaCrates")
				.version(FabricLoader.getInstance().getModContainer(ID)
						.map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("unknown"))
				.description("Crates opened with keys, with weighted rewards and an opening animation")
				.icon("minecraft:tripwire_hook")
				.config(CrateSettings.SPEC)
				.permissions(CratePermissions.ALL)
				.onInitialize(ctx -> {
					config = ctx.config().orElseThrow();
					log = ctx.logger();
					CrateStore store = new CrateStore(MejtaCoreAPI.dataStore(ID), problem -> log.warn("MejtaCrates data: {}", problem));
					store.load();
					service = new CrateService(store, config, log);
					claimService = new ClaimService(store.raw(), service, config, log);
					keyAllScheduler = new KeyAllScheduler(service, config, log);
					holograms = new CrateHolograms(store, config, log);
					CrateCommands.register();
					MejtaCoreAPI.registerServerCommands(ID, (root, buildContext) -> root
							.then(Commands.literal("status")
									.requires(MejtaCoreAPI.requires(CratePermissions.ADMIN))
									.executes(c -> {
										c.getSource().sendSystemMessage(Component.literal("MejtaCrates: " + store.crates().size() + " crate(s), "
												+ store.blocks().size() + " crate block(s), " + store.players().size() + " player file(s); economy "
												+ (MejtaCoreAPI.economy().isAvailable() ? "by " + MejtaCoreAPI.economy().providerId().orElse("?") : "not installed (money rewards are not drawn)"))
												.withStyle(ChatFormatting.GOLD));
										return 1;
									})));
					CrateHooks.register();
					ServerLifecycleEvents.SERVER_STARTED.register(server -> {
						seedDefaultsOnStartup(server);
						keyAllScheduler.start(server);
						holograms.start(server);
					});
					ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
						keyAllScheduler.stop();
						holograms.stop();
						service.stopAll();
					});
					ServerPlayerEvents.JOIN.register(player -> service.onJoin(player));
					log.info("MejtaCrates initialized with {} crate(s)", store.crates().size());
				})
				.build());
	}

	private static void seedDefaultsOnStartup(MinecraftServer server) {
		CrateStore store = service.store();
		JsonObject meta = store.raw().read("meta").orElseGet(JsonObject::new);
		if (meta.has("defaults_v2_created")) {
			return;
		}
		int seeded = seedDefaultCrates(server, false);
		meta.addProperty("defaults_v2_created", true);
		store.raw().write("meta", meta);
		if (seeded > 0) {
			log.info("Seeded {} default crate(s): {}", seeded, String.join(", ", DefaultCrates.ids()));
		}
	}

	/**
	 * Seeds the 5 built-in tiered crates ({@code common}..{@code mythic}). When {@code force} is {@code false},
	 * existing crates (including admin-edited ones) are left untouched; when {@code true}, all 5 are overwritten.
	 *
	 * @return number of crates written
	 */
	public static int seedDefaultCrates(MinecraftServer server, boolean force) {
		CrateStore store = service.store();
		List<Crate> defaults = DefaultCrates.buildAll(server.registryAccess(), MejtaCoreAPI.economy().fractionDigits());
		int seeded = 0;
		for (Crate crate : defaults) {
			if (!force && store.crate(crate.id()).isPresent()) {
				continue;
			}
			store.save(crate);
			if (holograms != null) {
				holograms.refreshCrate(crate.id());
			}
			seeded++;
		}
		return seeded;
	}

	public static ConfigHandle config() {
		return config;
	}

	public static Logger log() {
		return log;
	}

	public static CrateService service() {
		return service;
	}

	public static ClaimService claimService() {
		return claimService;
	}

	public static KeyAllScheduler keyAllScheduler() {
		return keyAllScheduler;
	}

	public static CrateHolograms holograms() {
		return holograms;
	}

	/** {@code null} before initialization or if MejtaCrates failed: hooks then change nothing. */
	public static CrateService serviceOrNull() {
		return service;
	}
}
