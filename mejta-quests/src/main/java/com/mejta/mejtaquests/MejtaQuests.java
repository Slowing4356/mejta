package com.mejta.mejtaquests;

import java.time.Instant;

import org.slf4j.Logger;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import com.mejta.mejtacore.api.AddonRegistrar;
import com.mejta.mejtacore.api.MejtaAddon;
import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.addon.AddonDefinition;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtaquests.data.QuestPeriod;

/**
 * MejtaQuests entrypoint. Registers daily & weekly SMP quests with MejtaCore; zero hard dependency on
 * MejtaCrates, Regions Unexplored, Farmer's Delight, or any economy mod.
 */
public final class MejtaQuests implements MejtaAddon {
	public static final String ID = "mejtaquests";

	private static volatile ConfigHandle config;
	private static volatile Logger log;
	private static volatile QuestService service;

	@Override
	public void registerAddons(AddonRegistrar registrar) {
		registrar.register(AddonDefinition.builder(ID)
				.name("MejtaQuests")
				.version(FabricLoader.getInstance().getModContainer(ID)
						.map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("unknown"))
				.description("Daily and weekly SMP quests rewarding MejtaCrates keys directly with zero economy required")
				.icon("minecraft:writable_book")
				.config(QuestSettings.SPEC)
				.permissions(QuestPermissions.ALL)
				.onInitialize(ctx -> {
					config = ctx.config().orElseThrow();
					log = ctx.logger();
					QuestStore store = new QuestStore(MejtaCoreAPI.dataStore(ID));
					service = new QuestService(store, config, log);
					config.addChangeListener(() -> {
						service.reloadPool();
						service.communityGoal().onConfigReload(QuestHooks.runningServer());
					});

					QuestCommands.register();
					MejtaCoreAPI.registerServerCommands(ID, (root, buildContext) -> root
							.then(Commands.literal("status")
									.requires(MejtaCoreAPI.requires(QuestPermissions.ADMIN))
									.executes(c -> {
										Instant now = service.now();
										CommunityGoalService.GoalState goal = service.communityGoal().currentGoal();
										String communitySummary = service.communityGoal().isEnabled()
												? "; Community Goal: " + goal.title() + " (" + goal.progress() + "/" + goal.targetAmount()
												+ (goal.completed() ? ", COMPLETED" : "") + ")"
												: "; Community Goal: disabled";
										c.getSource().sendSystemMessage(Component.literal("MejtaQuests: "
												+ (service.isEnabled() ? "enabled" : "disabled")
												+ ", " + service.pool().size() + " quest(s) in pool ("
												+ service.activeDaily().size() + " daily [" + service.currentDailyPeriod()
												+ ", resets in " + QuestPeriod.formatDuration(QuestPeriod.timeUntilDailyReset(now)) + "], "
												+ service.activeWeekly().size() + " weekly [" + service.currentWeeklyPeriod()
												+ ", resets in " + QuestPeriod.formatDuration(QuestPeriod.timeUntilWeeklyReset(now)) + "]), "
												+ store.storedPlayerFiles() + " player file(s); MejtaCrates "
												+ (service.isCratesActive() ? "active" : "not installed (using item fallbacks)")
												+ communitySummary)
												.withStyle(ChatFormatting.GOLD));
										return 1;
									})));
					QuestHooks.register();
					log.info("MejtaQuests initialized with {} quest(s) in pool ({} daily, {} weekly active)",
							service.pool().size(), service.activeDaily().size(), service.activeWeekly().size());
				})
				.build());
	}

	public static ConfigHandle config() {
		return config;
	}

	public static Logger log() {
		return log;
	}

	public static QuestService service() {
		return service;
	}

	public static QuestService serviceOrNull() {
		return service;
	}
}
