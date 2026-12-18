package com.mejta.mejtasmp;

import java.nio.file.Path;
import java.util.UUID;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;

import org.slf4j.Logger;

import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import com.mejta.mejtacore.api.AddonRegistrar;
import com.mejta.mejtacore.api.MejtaAddon;
import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.addon.AddonDefinition;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtasmp.afk.AfkProtection;
import com.mejta.mejtasmp.antialt.AntiAlt;
import com.mejta.mejtasmp.scoreboard.ScoreMenus;
import com.mejta.mejtasmp.scoreboard.Scoreboards;
import com.mejta.mejtasmp.scoreboard.TabHeaderFooter;
import com.mejta.mejtasmp.stats.StatBook;
import com.mejta.mejtasmp.util.ScopedDataStore;
import com.mejta.mejtasmp.world.Dimensions;
import com.mejta.mejtasmp.world.RestartCountdown;
import com.mejta.mejtasmp.world.WorldRules;
import com.mejta.mejtasmp.xaero.XaeroControl;
import com.mejta.mejtasmp.xp.XpClumps;

/**
 * MejtaSMP entrypoint: SMP gameplay settings for servers running MejtaCore. Server-side only; vanilla
 * clients need nothing.
 */
public final class MejtaSMP implements MejtaAddon {
	public static final String ID = "mejtasmp";

	private static volatile ConfigHandle config;
	private static volatile Logger log;
	private static volatile ScopedDataStore store;
	private static volatile Scoreboards scoreboards;
	private static volatile AntiAlt antiAlt;
	private static volatile MinecraftServer server;

	@Override
	public void registerAddons(AddonRegistrar registrar) {
		registrar.register(AddonDefinition.builder(ID)
				.name("MejtaSMP")
				.version(FabricLoader.getInstance().getModContainer(ID)
						.map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("unknown"))
				.description("SMP features: AFK protection, scoreboards, item and XP clumping, Xaero map control, infinite trades, sleep, dimensions, account limit")
				.icon("minecraft:totem_of_undying")
				.config(SmpSettings.SPEC)
				.permissions(SmpPermissions.ALL)
				.onInitialize(ctx -> {
					config = ctx.config().orElseThrow();
					log = ctx.logger();
					store = new ScopedDataStore(MejtaCoreAPI.dataStore(ID));
					scoreboards = new Scoreboards(config, new StatBook(store), store);
					antiAlt = new AntiAlt(config, store);
					XpClumps.init(config, log);
					XaeroControl.init(config);
					TabHeaderFooter.init(config);
					ScoreMenus.register();
					MejtaCoreAPI.registerServerCommands(ID, (root, buildContext) -> root
							.then(Commands.literal("status")
									.requires(MejtaCoreAPI.requires(SmpPermissions.ADMIN))
									.executes(c -> {
										String otherXpMod = XpClumps.otherClumpMod();
										String xaeroState = config.get(SmpSettings.XAERO_ENABLED)
												? "on (default fair-play: " + (config.get(SmpSettings.XAERO_DEFAULT_FAIRPLAY) ? "on" : "off") + ")"
												: "off";
										String xpNote = otherXpMod != null
												? "; XP clump mod detected: " + otherXpMod + " (respected: " + config.get(SmpSettings.XP_RESPECT_OTHER_CLUMP_MODS) + ")"
												: "";
										c.getSource().sendSystemMessage(Component.literal("MejtaSMP: " + scoreboards.book().size() + " player(s) with stats, "
												+ antiAlt.counted() + " counted by the account limit; Xaero control: " + xaeroState
												+ xpNote + "; data scope "
												+ (store.scope().isEmpty() ? "server" : store.scope())).withStyle(ChatFormatting.GOLD));
										return 1;
									}))
							.then(Commands.literal("xaero")
									.requires(MejtaCoreAPI.requires(SmpPermissions.ADMIN))
									.executes(c -> {
										boolean enabled = config.get(SmpSettings.XAERO_ENABLED);
										boolean defaultFp = config.get(SmpSettings.XAERO_DEFAULT_FAIRPLAY);
										c.getSource().sendSystemMessage(Component.literal("Xaero control: " + (enabled ? "enabled" : "disabled")
												+ ", default fair-play: " + (defaultFp ? "on" : "off")).withStyle(ChatFormatting.GOLD));
										ServerPlayer self = c.getSource().getPlayer();
										if (self != null) {
											XaeroControl.XaeroPerms perms = XaeroControl.readPerms(self);
											c.getSource().sendSystemMessage(Component.literal("Your effective rules: "
													+ XaeroControl.describe(perms, defaultFp)).withStyle(ChatFormatting.GRAY));
										}
										return 1;
									})
									.then(Commands.literal("sync")
											.executes(c -> {
												MinecraftServer srv = c.getSource().getServer();
												XaeroControl.applyAll(srv, config);
												int count = srv.getPlayerList().getPlayers().size();
												c.getSource().sendSystemMessage(Component.literal("Synced Xaero control rules to " + count + " online player(s).")
														.withStyle(ChatFormatting.GREEN));
												return 1;
											}))
									.then(Commands.argument("player", EntityArgument.player())
											.executes(c -> {
												ServerPlayer target = EntityArgument.getPlayer(c, "player");
												boolean defaultFp = config.get(SmpSettings.XAERO_DEFAULT_FAIRPLAY);
												XaeroControl.XaeroPerms perms = XaeroControl.readPerms(target);
												c.getSource().sendSystemMessage(Component.literal("Xaero rules for " + target.getGameProfile().name()
														+ ": " + XaeroControl.describe(perms, defaultFp)).withStyle(ChatFormatting.GOLD));
												c.getSource().sendSystemMessage(Component.literal("Permissions: fairplay=" + perms.fairplay()
														+ ", minimap=" + perms.minimap() + ", worldmap=" + perms.worldmap()
														+ ", radar.mobs=" + perms.radarMobs() + ", radar.all=" + perms.radarAll()
														+ ", cavemode=" + perms.caveMode()).withStyle(ChatFormatting.GRAY));
												return 1;
											})))
							.then(Commands.literal("restart")
									.requires(MejtaCoreAPI.requires(SmpPermissions.ADMIN))
									.then(Commands.literal("cancel")
											.executes(c -> {
												if (RestartCountdown.cancel(c.getSource().getServer(), c.getSource().getTextName())) {
													c.getSource().sendSystemMessage(Component.literal("Server restart countdown cancelled.")
															.withStyle(ChatFormatting.GREEN));
													return 1;
												}
												c.getSource().sendSystemMessage(Component.literal("No server restart countdown is active.")
														.withStyle(ChatFormatting.YELLOW));
												return 0;
											}))
									.then(Commands.argument("seconds", IntegerArgumentType.integer(1, 86_400))
											.executes(c -> {
												int seconds = IntegerArgumentType.getInteger(c, "seconds");
												RestartCountdown.start(c.getSource().getServer(), seconds, "", c.getSource().getTextName());
												c.getSource().sendSystemMessage(Component.literal("Server restart scheduled in "
														+ RestartCountdown.formatDuration(seconds) + ".")
														.withStyle(ChatFormatting.GOLD));
												return 1;
											})
											.then(Commands.argument("reason", StringArgumentType.greedyString())
													.executes(c -> {
														int seconds = IntegerArgumentType.getInteger(c, "seconds");
														String reason = StringArgumentType.getString(c, "reason");
														RestartCountdown.start(c.getSource().getServer(), seconds, reason, c.getSource().getTextName());
														c.getSource().sendSystemMessage(Component.literal("Server restart scheduled in "
																+ RestartCountdown.formatDuration(seconds) + " (" + reason.trim() + ").")
																.withStyle(ChatFormatting.GOLD));
														return 1;
													})))));
					config.addChangeListener(MejtaSMP::settingsChanged);
					registerEvents();
					log.info("MejtaSMP initialized");
				})
				.build());
	}

	private static void registerEvents() {
		ServerLifecycleEvents.SERVER_STARTING.register(MejtaSMP::scope);
		ServerLifecycleEvents.SERVER_STARTED.register(s -> {
			server = s;
			scoreboards.book().load();
			WorldRules.apply(s, config);
			scoreboards.applyTabList(s);
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(s -> {
			server = null;
			RestartCountdown.reset();
			AfkProtection.reset();
			scoreboards.clear();
			scoreboards.book().clear();
			antiAlt.reset();
			store.unscope();
		});
		ServerPlayConnectionEvents.JOIN.register((handler, sender, s) -> {
			ServerPlayer player = handler.player;
			if (antiAlt.onJoin(player)) {
				scoreboards.onJoin(player);
				UUID id = player.getUUID();
				MejtaCoreAPI.scheduler().runLater(2, () -> {
					MinecraftServer srv = server;
					if (srv != null) {
						ServerPlayer live = srv.getPlayerList().getPlayer(id);
						if (live != null) {
							XaeroControl.apply(live, config);
						}
					}
				});
			}
		});
		ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> XaeroControl.apply(player, config));
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> XaeroControl.apply(newPlayer, config));
		MejtaCoreAPI.ranks().addRankListener((uuid, before, after) -> {
			MinecraftServer srv = server;
			if (srv != null) {
				srv.execute(() -> {
					ServerPlayer live = srv.getPlayerList().getPlayer(uuid);
					if (live != null) {
						XaeroControl.apply(live, config);
						if (MejtaCoreAPI.status().isAfk(uuid)) {
							AfkProtection.refreshTabList(live);
						}
						TabHeaderFooter.updatePlayer(live, srv, config);
					}
				});
			}
		});
		MejtaCoreAPI.status().addAfkListener((player, afk, cause) -> AfkProtection.onAfkChange(player, afk, config));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, s) -> {
			ServerPlayer player = handler.player;
			AfkProtection.onLeave(player);
			antiAlt.onLeave(player.getUUID());
			Dimensions.forget(player.getUUID());
			scoreboards.onLeave(player);
		});
		ServerTickEvents.END_SERVER_TICK.register(s -> scoreboards.tick(s));
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> AfkProtection.allowDamage(config, entity, source));
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayer victim) {
				if (source.getEntity() instanceof ServerPlayer killer && killer != victim) {
					scoreboards.book().playerKilled(killer, victim);
				} else {
					scoreboards.book().died(victim);
				}
			}
		});
	}

	/** A setting changed (menu, command or file reload). Runs on the server thread. */
	private static void settingsChanged() {
		MinecraftServer s = server;
		if (s != null) {
			s.execute(() -> {
				WorldRules.apply(s, config);
				AfkProtection.onSettingsChanged(s, config);
				scoreboards.applyTabList(s);
				scoreboards.update(s);
				XaeroControl.applyAll(s, config);
			});
		}
	}

	/** Integrated servers (singleplayer, LAN) keep data per world; a dedicated server uses the keys as they are. */
	private static void scope(MinecraftServer s) {
		if (s.isDedicatedServer()) {
			store.unscope();
		} else {
			Path players = s.getWorldPath(LevelResource.PLAYER_DATA_DIR).toAbsolutePath().normalize();
			Path world = players.getParent() != null ? players.getParent() : players;
			Path folder = world.getFileName();
			store.scopeToWorld(ScopedDataStore.worldId(folder != null ? folder.toString() : "world", world.toString()));
		}
	}

	public static ConfigHandle config() {
		return config;
	}

	/** {@code null} before initialization or if MejtaSMP failed: the mixins then change nothing. */
	public static ConfigHandle configOrNull() {
		return config;
	}

	public static Logger log() {
		return log;
	}

	public static Scoreboards scoreboards() {
		return scoreboards;
	}

	public static AntiAlt antiAlt() {
		return antiAlt;
	}

	public static ScopedDataStore store() {
		return store;
	}
}
