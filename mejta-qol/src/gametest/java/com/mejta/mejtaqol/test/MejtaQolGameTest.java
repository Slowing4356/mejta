package com.mejta.mejtaqol.test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.players.PlayerList;
import net.minecraft.stats.Stats;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.audit.AuditActor;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolSettings;
import com.mejta.mejtaqol.cosmetic.CondenseCommand;
import com.mejta.mejtaqol.cosmetic.CondenseRecipes;
import com.mejta.mejtaqol.cosmetic.DeathMsgCommand;
import com.mejta.mejtaqol.cosmetic.HatCommand;
import com.mejta.mejtaqol.cosmetic.NickCommand;
import com.mejta.mejtaqol.cosmetic.PlaytimeMilestones;
import com.mejta.mejtaqol.cosmetic.RenameCommand;
import com.mejta.mejtaqol.cosmetic.SitManager;
import com.mejta.mejtaqol.cosmetic.TrailManager;
import com.mejta.mejtaqol.enderchest.EnderChestManager;
import com.mejta.mejtaqol.enderchest.EnderChestStorage;
import com.mejta.mejtaqol.enderchest.ExpandedEnderChest;
import com.mejta.mejtaqol.enderchest.ExpandedEnderChestMenu;
import com.mejta.mejtaqol.home.HomeCommands;
import com.mejta.mejtaqol.location.Location;
import com.mejta.mejtaqol.mixin.MsgCommandInvoker;
import com.mejta.mejtaqol.rtp.RandomTeleport;
import com.mejta.mejtaqol.shulker.ShulkerMenu;
import com.mejta.mejtaqol.spawn.SpawnCommands;
import com.mejta.mejtaqol.station.Stations;
import com.mejta.mejtaqol.teleport.Features;
import com.mejta.mejtaqol.tpa.TpaRequests;
import com.mejta.mejtaqol.tpa.TpaService;
import com.mejta.mejtaqol.util.Cmds;
import com.mejta.mejtaqol.warp.WarpCommands;

/**
 * Server game test: a headless dedicated server loads MejtaCore and MejtaQoL (so both mixins must
 * apply) and drives the features with Fabric's fake players. Fake players cannot open menus and are not
 * in the player list, so menus and timed waits are covered by the unit tests and by hand (see the
 * README); everything else runs here against the real game.
 */
public class MejtaQolGameTest {
	private static final UUID A_ID = UUID.fromString("00000000-0000-4000-8000-00000000a0a0");
	private static final UUID B_ID = UUID.fromString("00000000-0000-4000-8000-00000000b0b0");

	@GameTest(skyAccess = true, maxTicks = 40)
	public void features(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		MinecraftServer server = level.getServer();
		ConfigHandle config = MejtaQoL.config();
		int warmup = config.get(QolSettings.WARMUP_SECONDS);
		config.set(QolSettings.WARMUP_SECONDS, 0);
		FakePlayer a = FakePlayer.get(level, new GameProfile(A_ID, "qol_a"));
		FakePlayer b = FakePlayer.get(level, new GameProfile(B_ID, "qol_b"));
		try {
			commandsAreRegistered(helper, server);
			homesAndBack(helper, a);
			warps(helper, a, b);
			teleportRequests(helper, a, b);
			afkTag(helper, a);
			combatLock(helper, level, a, b);
			replies(helper, a, b);
			randomTeleportScan(helper, level);
			portableCraftingReturnsItems(helper, level, a);
			spawn(helper, server, a);
			featureSwitch(helper, config, a);
			hatCommand(helper, level, a);
			sitCommand(helper, level, server, a);
			nickCommand(helper, server, a);
			condenseCommand(helper, a);
			expandedEnderChest(helper, server, a);
			portableShulkerBox(helper, a);
			perRankPermissionsAndWarmup(helper, server, config, a);
			v21CosmeticsAndProvider(helper, server, a);
			v22Features(helper, level, server, config, a);
		} finally {
			config.set(QolSettings.WARMUP_SECONDS, warmup);
			config.set(QolSettings.HOMES_ENABLED, true);
			config.set(QolSettings.LIGHT_ENABLED, true);
			config.set(QolSettings.CAMPFIRE_REST_ENABLED, true);
			MejtaCoreAPI.ranks().clearRank(server, AuditActor.server("gametest"), A_ID, "qol_a");
			MejtaCoreAPI.chat().setNickname(server, A_ID, null);
			MejtaCoreAPI.chat().setChatTag(server, A_ID, null);
			MejtaQoL.sit().discardAll();
			MejtaQoL.crawl().clear();
			MejtaQoL.builderQol().clear();
			a.removeEffect(MobEffects.NIGHT_VISION);
			a.setGlowingTag(false);
			for (UUID id : List.of(A_ID, B_ID)) {
				List.copyOf(MejtaQoL.homes().book(id).all().keySet()).forEach(name -> MejtaQoL.homes().book(id).delete(name));
				MejtaQoL.homes().save(id);
				MejtaQoL.homes().forget(id);
				MejtaQoL.prefs().setAcceptsTeleportRequests(id, true);
				MejtaQoL.prefs().setGlowEnabled(id, false);
				MejtaQoL.prefs().setDeathMessage(id, null);
				MejtaQoL.prefs().setTrail(id, null);
				MejtaQoL.prefs().clearClaimedMilestones(id);
			}
		}
		helper.succeed();
	}

	private static void commandsAreRegistered(GameTestHelper helper, MinecraftServer server) {
		for (String name : List.of("tpa", "tpahere", "tpaccept", "tpdeny", "tpacancel", "tptoggle", "sethome", "home", "delhome", "homes",
				"back", "spawn", "setspawn", "warp", "warps", "biomes", "setwarp", "delwarp", "rtp", "enderchest", "ec", "workbench", "craft", "anvil",
				"stonecutter", "grindstone", "smithing", "loom", "cartography", "trash", "hat", "sit", "crawl", "glow", "rename", "deathmsg", "trail",
				"playtime", "light", "nick", "condense", "afk", "r", "reply", "qol")) {
			helper.assertTrue(server.getCommands().getDispatcher().getRoot().getChild(name) != null, Component.literal("/" + name + " is registered"));
		}
	}

	private static void homesAndBack(GameTestHelper helper, ServerPlayer a) {
		Vec3 home = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 1, 1)));
		Vec3 away = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(6, 1, 6)));
		a.teleportTo(home.x, home.y, home.z);
		helper.assertValueEqual(HomeCommands.setHome(a, "Base"), 1, Component.literal("/sethome Base"));
		helper.assertTrue(MejtaQoL.homes().book(A_ID).get("base").isPresent(), Component.literal("home stored lowercase"));
		helper.assertValueEqual(HomeCommands.setHome(a, "bad name"), 0, Component.literal("/sethome with a space is refused"));

		a.teleportTo(away.x, away.y, away.z);
		helper.assertValueEqual(HomeCommands.home(a, Optional.empty()), 1, Component.literal("/home goes to the only home"));
		assertAt(helper, a, home, "after /home");
		helper.assertValueEqual(HomeCommands.home(a, Optional.of("base")), 0, Component.literal("/home again is refused by the cooldown"));

		Location back = MejtaQoL.teleports().backLocation(A_ID).orElseThrow();
		helper.assertTrue(Math.abs(back.x() - away.x) < 0.01 && Math.abs(back.z() - away.z) < 0.01, Component.literal("/back points before /home"));
		helper.assertValueEqual(SpawnCommands.back(a), 1, Component.literal("/back"));
		assertAt(helper, a, away, "after /back");

		helper.assertValueEqual(HomeCommands.deleteOwn(a, "BASE"), 1, Component.literal("/delhome"));
		helper.assertValueEqual(HomeCommands.home(a, Optional.of("base")), 0, Component.literal("/home of a deleted home"));
	}

	private static void warps(GameTestHelper helper, ServerPlayer a, ServerPlayer b) {
		Vec3 spot = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 1, 3)));
		a.teleportTo(spot.x, spot.y, spot.z);
		helper.assertValueEqual(WarpCommands.set(a, "qoltest"), 1, Component.literal("/setwarp"));
		helper.assertValueEqual(WarpCommands.warp(b, "QOLTEST"), 1, Component.literal("/warp"));
		assertAt(helper, b, spot, "after /warp");
		helper.assertValueEqual(WarpCommands.delete(a, "qoltest"), 1, Component.literal("/delwarp"));
		helper.assertTrue(WarpCommands.book().get("qoltest").isEmpty(), Component.literal("warp deleted"));
	}

	private static void teleportRequests(GameTestHelper helper, ServerPlayer a, ServerPlayer b) {
		Map<UUID, ServerPlayer> online = Map.of(A_ID, a, B_ID, b);
		TpaService tpa = new TpaService(MejtaQoL.config(), MejtaQoL.teleports(), MejtaQoL.prefs(), online::get);
		Vec3 aPos = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(0, 1, 6)));
		Vec3 bPos = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(6, 1, 0)));
		a.teleportTo(aPos.x, aPos.y, aPos.z);
		b.teleportTo(bPos.x, bPos.y, bPos.z);

		helper.assertTrue(!tpa.send(a, a, TpaRequests.Direction.TO_TARGET), Component.literal("no request to oneself"));
		helper.assertTrue(tpa.send(a, b, TpaRequests.Direction.TO_TARGET), Component.literal("/tpa sent"));
		helper.assertTrue(tpa.accept(b, Optional.of("QOL_A")), Component.literal("/tpaccept by name"));
		assertAt(helper, a, bPos, "after /tpa was accepted");
		helper.assertValueEqual(tpa.requests().size(), 0, Component.literal("request used up"));

		helper.assertTrue(!tpa.toggle(a), Component.literal("/tptoggle turns requests off"));
		helper.assertTrue(!tpa.send(b, a, TpaRequests.Direction.TO_TARGET), Component.literal("a player who refuses gets no request"));
		helper.assertTrue(tpa.toggle(a), Component.literal("/tptoggle turns requests on again"));
		helper.assertTrue(tpa.send(b, a, TpaRequests.Direction.TO_SENDER), Component.literal("/tpahere sent"));
		helper.assertTrue(tpa.deny(a, Optional.empty()), Component.literal("/tpdeny"));
		helper.assertTrue(!tpa.accept(a, Optional.empty()), Component.literal("nothing left to accept"));
		helper.assertTrue(!tpa.send(a, b, TpaRequests.Direction.TO_TARGET), Component.literal("request cooldown"));
	}

	private static void afkTag(GameTestHelper helper, ServerPlayer a) {
		helper.assertTrue(MejtaQoL.afk().toggle(a), Component.literal("/afk on"));
		Component name = a.getTabListDisplayName();
		helper.assertTrue(name != null && name.getString().endsWith("[AFK]"), Component.literal("player list shows [AFK]: " + name));
		helper.assertTrue(!MejtaQoL.afk().toggle(a), Component.literal("/afk off"));
		Component after = a.getTabListDisplayName();
		helper.assertTrue(after == null || !after.getString().contains("[AFK]"), Component.literal("tag removed: " + after));
	}

	/** A PvP hit puts both players in combat (MejtaCore): teleports and /afk are refused until it ends. */
	private static void combatLock(GameTestHelper helper, ServerLevel level, ServerPlayer a, ServerPlayer b) {
		ServerLivingEntityEvents.AFTER_DAMAGE.invoker().afterDamage(b, level.damageSources().playerAttack(a), 2, 2, false);
		helper.assertTrue(MejtaCoreAPI.status().inCombat(A_ID) && MejtaCoreAPI.status().inCombat(B_ID),
				Component.literal("a PvP hit puts both players in combat"));
		helper.assertTrue(MejtaQoL.teleports().refusal(a, Features.HOME).map(m -> m.getString().contains("combat")).orElse(false),
				Component.literal("teleports are refused in combat"));
		helper.assertTrue(!MejtaQoL.afk().toggle(b) && !MejtaCoreAPI.status().isAfk(B_ID), Component.literal("/afk is refused in combat"));
		operatorsFollowTheRules(helper, a);
		ServerLivingEntityEvents.AFTER_DEATH.invoker().afterDeath(a, level.damageSources().generic());
		ServerLivingEntityEvents.AFTER_DEATH.invoker().afterDeath(b, level.damageSources().generic());
		helper.assertTrue(!MejtaCoreAPI.status().inCombat(A_ID) && !MejtaCoreAPI.status().inCombat(B_ID)
				&& MejtaQoL.teleports().refusal(a, Features.HOME).map(m -> !m.getString().contains("combat")).orElse(true),
				Component.literal("death ends combat"));
	}

	/** Operators have mejtaqol.teleport.bypass, but it only applies while op_bypass.enabled is on. Call while a is in combat. */
	private static void operatorsFollowTheRules(GameTestHelper helper, ServerPlayer a) {
		ConfigHandle config = MejtaQoL.config();
		PlayerList players = a.level().getServer().getPlayerList();
		boolean bypass = config.get(QolSettings.OP_BYPASS);
		players.op(a.nameAndId(), Optional.of(LevelBasedPermissionSet.OWNER), Optional.empty());
		try {
			config.set(QolSettings.OP_BYPASS, false);
			helper.assertTrue(MejtaQoL.teleports().refusal(a, Features.HOME).isPresent(), Component.literal("an operator is refused in combat by default"));
			config.set(QolSettings.OP_BYPASS, true);
			helper.assertTrue(MejtaQoL.teleports().refusal(a, Features.HOME).isEmpty(), Component.literal("an operator bypasses with op_bypass.enabled on"));
		} finally {
			config.set(QolSettings.OP_BYPASS, bypass);
			players.deop(a.nameAndId());
		}
	}

	private static void replies(GameTestHelper helper, ServerPlayer a, ServerPlayer b) {
		MsgCommandInvoker.mejtaqol$sendMessage(a.createCommandSourceStack(), List.of(b), PlayerChatMessage.system("hello"));
		helper.assertTrue(MejtaQoL.replies().partner(B_ID).map(p -> p.partner().equals(A_ID) && p.incoming()).orElse(false),
				Component.literal("/msg is remembered for /r"));
	}

	private static void randomTeleportScan(GameTestHelper helper, ServerLevel level) {
		BlockPos stone = helper.absolutePos(new BlockPos(2, 1, 5));
		helper.setBlock(new BlockPos(2, 1, 5), Blocks.STONE);
		helper.setBlock(new BlockPos(2, 2, 5), Blocks.AIR);
		helper.setBlock(new BlockPos(2, 3, 5), Blocks.AIR);
		helper.assertValueEqual(RandomTeleport.safeY(level, stone.getX(), stone.getZ()).orElse(Integer.MIN_VALUE), stone.getY() + 1,
				Component.literal("safe spot on top of stone"));
		BlockPos lava = helper.absolutePos(new BlockPos(5, 1, 2));
		helper.setBlock(new BlockPos(5, 1, 2), Blocks.LAVA);
		helper.assertTrue(RandomTeleport.safeY(level, lava.getX(), lava.getZ()).isEmpty(), Component.literal("no spot on a lava surface"));
	}

	private static void portableCraftingReturnsItems(GameTestHelper helper, ServerLevel level, ServerPlayer a) {
		a.getInventory().clearContent();
		Stations.PortableCrafting menu = new Stations.PortableCrafting(1, a.getInventory(), ContainerLevelAccess.create(level, a.blockPosition()));
		helper.assertTrue(menu.stillValid(a), Component.literal("portable crafting stays open"));
		menu.getSlot(1).set(new ItemStack(Items.OAK_PLANKS, 3));
		menu.removed(a);
		helper.assertValueEqual(a.getInventory().countItem(Items.OAK_PLANKS), 3, Component.literal("items in the grid come back on close"));
		a.getInventory().clearContent();
	}

	private static void spawn(GameTestHelper helper, MinecraftServer server, ServerPlayer a) {
		DataStore store = MejtaQoL.store();
		Optional<Location> custom = SpawnCommands.customSpawn(store);
		helper.assertTrue(!SpawnCommands.spawnLocation(server, a).dimension().isEmpty(), Component.literal("world spawn found"));
		Location set = new Location("minecraft:overworld", 12.5, 80, -3.5, 90, 0);
		store.write("spawn", set.toJson());
		helper.assertValueEqual(SpawnCommands.spawnLocation(server, a), set, Component.literal("/setspawn point wins"));
		if (custom.isPresent()) {
			store.write("spawn", custom.get().toJson());
		} else {
			store.delete("spawn");
		}
	}

	private static void featureSwitch(GameTestHelper helper, ConfigHandle config, ServerPlayer a) {
		helper.assertTrue(Cmds.available(Features.HOME).test(a.createCommandSourceStack()), Component.literal("/home available"));
		config.set(QolSettings.HOMES_ENABLED, false);
		helper.assertTrue(!Cmds.available(Features.HOME).test(a.createCommandSourceStack()), Component.literal("/home gone when switched off"));
		config.set(QolSettings.HOMES_ENABLED, true);
	}

	private static void hatCommand(GameTestHelper helper, ServerLevel level, ServerPlayer a) {
		a.getInventory().clearContent();
		a.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
		helper.assertValueEqual(HatCommand.execute(a), 0, Component.literal("/hat refused with empty hand"));

		a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GLASS));
		helper.assertValueEqual(HatCommand.execute(a), 1, Component.literal("/hat equips main hand item"));
		helper.assertTrue(a.getItemBySlot(EquipmentSlot.HEAD).is(Items.GLASS), Component.literal("glass is on head"));
		helper.assertTrue(a.getMainHandItem().isEmpty(), Component.literal("hand is now empty"));

		a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_HELMET));
		helper.assertValueEqual(HatCommand.execute(a), 1, Component.literal("/hat swaps existing helmet"));
		helper.assertTrue(a.getItemBySlot(EquipmentSlot.HEAD).is(Items.DIAMOND_HELMET), Component.literal("diamond helmet on head"));
		helper.assertTrue(a.getMainHandItem().is(Items.GLASS), Component.literal("glass returned to main hand"));

		// Curse of Binding helmet cannot be removed with /hat
		ItemStack cursed = new ItemStack(Items.IRON_HELMET);
		Holder<Enchantment> binding = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.BINDING_CURSE);
		cursed.enchant(binding, 1);
		a.setItemSlot(EquipmentSlot.HEAD, cursed);
		a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CARVED_PUMPKIN));
		helper.assertValueEqual(HatCommand.execute(a), 0, Component.literal("/hat refuses Curse of Binding helmet"));
		helper.assertTrue(a.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET), Component.literal("cursed helmet stayed on"));

		a.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
		a.getInventory().clearContent();
	}

	private static void sitCommand(GameTestHelper helper, ServerLevel level, MinecraftServer server, ServerPlayer a) {
		a.stopRiding();
		a.setOnGround(false);
		helper.assertValueEqual(MejtaQoL.sit().sit(a), 0, Component.literal("/sit refused in mid-air"));

		// Fabric's FakePlayer overrides startRiding() -> false; verify SitManager cleans up seat on refusal
		a.setOnGround(true);
		helper.assertValueEqual(MejtaQoL.sit().sit(a), 0, Component.literal("FakePlayer startRiding returns false cleanly"));
		helper.assertValueEqual(MejtaQoL.sit().activeCount(), 0, Component.literal("no leaked seat after failed mount"));

		// Verify the actual marker ArmorStand seat mounts a real living entity and is cleaned up on dismount tick
		Vec3 pos = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 2, 2)));
		ArmorStand seat = SitManager.createSeat(level, pos.x, pos.y - 0.1, pos.z, 0f);
		helper.assertTrue(level.addFreshEntity(seat), Component.literal("seat spawns in level"));
		helper.assertTrue(SitManager.isSeat(seat) && seat.isInvisible() && seat.isNoGravity() && seat.isInvulnerable()
				&& seat.isSilent() && seat.isMarker(), Component.literal("seat flags configured"));

		Villager rider = helper.spawn(EntityType.VILLAGER, new BlockPos(2, 2, 2));
		helper.assertTrue(rider.startRiding(seat, true, true), Component.literal("living entity mounts marker ArmorStand seat"));
		MejtaQoL.sit().trackSeat(rider.getUUID(), seat);
		helper.assertValueEqual(MejtaQoL.sit().activeCount(), 1, Component.literal("active seat tracked"));

		rider.stopRiding();
		MejtaQoL.sit().tick(server);
		helper.assertTrue(seat.isRemoved(), Component.literal("seat discarded after dismount tick"));
		helper.assertValueEqual(MejtaQoL.sit().activeCount(), 0, Component.literal("no active seats remain"));
		rider.discard();
	}

	private static void nickCommand(GameTestHelper helper, MinecraftServer server, ServerPlayer a) {
		helper.assertValueEqual(NickCommand.set(a, "Bad\nNick"), 0, Component.literal("newline rejected"));
		helper.assertValueEqual(NickCommand.set(a, "TestHero"), 1, Component.literal("/nick sets plain nickname"));
		helper.assertTrue(MejtaCoreAPI.chat().nickname(A_ID).equals(Optional.of("TestHero")), Component.literal("nickname stored in MejtaCore"));
		helper.assertValueEqual(NickCommand.set(a, "off"), 1, Component.literal("/nick off clears nickname"));
		helper.assertTrue(MejtaCoreAPI.chat().nickname(A_ID).isEmpty(), Component.literal("nickname cleared"));
	}

	private static void condenseCommand(GameTestHelper helper, ServerPlayer a) {
		// Verify every recipe ID maps to a real non-air Minecraft item
		for (CondenseRecipes.Recipe r : CondenseRecipes.ALL) {
			Item in = BuiltInRegistries.ITEM.getValue(Identifier.parse(r.inputId()));
			Item out = BuiltInRegistries.ITEM.getValue(Identifier.parse(r.outputId()));
			helper.assertTrue(in != Items.AIR, Component.literal("valid input item: " + r.inputId()));
			helper.assertTrue(out != Items.AIR, Component.literal("valid output item: " + r.outputId()));
		}

		a.getInventory().clearContent();
		a.getInventory().setItem(0, new ItemStack(Items.IRON_INGOT, 20));
		a.getInventory().setItem(1, new ItemStack(Items.AMETHYST_SHARD, 5));
		ItemStack renamedGold = new ItemStack(Items.GOLD_INGOT, 9);
		renamedGold.set(DataComponents.CUSTOM_NAME, Component.literal("Lucky Gold"));
		a.getInventory().setItem(2, renamedGold);

		int blocks = CondenseCommand.execute(a);
		helper.assertValueEqual(blocks, 3, Component.literal("/condense created 2 iron blocks + 1 amethyst block"));
		helper.assertValueEqual(a.getInventory().countItem(Items.IRON_BLOCK), 2, Component.literal("2 iron blocks"));
		helper.assertValueEqual(a.getInventory().countItem(Items.IRON_INGOT), 2, Component.literal("2 leftover iron ingots"));
		helper.assertValueEqual(a.getInventory().countItem(Items.AMETHYST_BLOCK), 1, Component.literal("1 amethyst block"));
		helper.assertValueEqual(a.getInventory().countItem(Items.AMETHYST_SHARD), 1, Component.literal("1 leftover amethyst shard"));
		helper.assertValueEqual(a.getInventory().countItem(Items.GOLD_INGOT), 9, Component.literal("renamed gold ingots untouched"));
		helper.assertValueEqual(a.getInventory().countItem(Items.GOLD_BLOCK), 0, Component.literal("no gold blocks from renamed ingots"));
		a.getInventory().clearContent();
	}

	private static void expandedEnderChest(GameTestHelper helper, MinecraftServer server, ServerPlayer a) {
		a.getInventory().clearContent();
		a.getEnderChestInventory().clearContent();
		EnderChestStorage storage = MejtaQoL.enderChests().storage();

		// Put an item in extra row 6 (extra index 26 -> global slot 53) and verify compressed NBT persistence
		NonNullList<ItemStack> extra = storage.load(server.registryAccess(), A_ID);
		extra.set(26, new ItemStack(Items.NETHERITE_INGOT, 4));
		storage.saveAndUnload(server.registryAccess(), A_ID);

		NonNullList<ItemStack> reloaded = storage.load(server.registryAccess(), A_ID);
		helper.assertTrue(reloaded.get(26).is(Items.NETHERITE_INGOT) && reloaded.get(26).getCount() == 4,
				Component.literal("extra ender chest slot 53 survived NBT round-trip"));

		// Rank downgrade scenario: player has free rank (3 permitted rows) but item in row 6
		int permitted = EnderChestManager.permittedRows(a);
		helper.assertValueEqual(permitted, 3, Component.literal("free rank has 3 permitted rows"));
		int effective = ExpandedEnderChest.effectiveRows(permitted, ExpandedEnderChest.highestOccupiedExtraRow(reloaded));
		helper.assertValueEqual(effective, 6, Component.literal("downgraded chest expands to row 6"));

		ExpandedEnderChest.CombinedContainer combined = new ExpandedEnderChest.CombinedContainer(
				a.getEnderChestInventory(), reloaded, effective, () -> storage.save(server.registryAccess(), A_ID));
		ExpandedEnderChestMenu menu = new ExpandedEnderChestMenu(1, a.getInventory(), combined, effective, permitted,
				() -> storage.save(server.registryAccess(), A_ID));

		helper.assertTrue(!menu.isReadOnlySlot(26), Component.literal("slot 26 is writable"));
		helper.assertTrue(menu.isReadOnlySlot(27), Component.literal("slot 27 is withdraw-only"));
		helper.assertTrue(!menu.getSlot(53).mayPlace(new ItemStack(Items.DIAMOND)), Component.literal("cannot place into read-only slot"));

		// Withdraw from read-only slot 53 via shift-click succeeds
		menu.quickMoveStack(a, 53);
		helper.assertValueEqual(a.getInventory().countItem(Items.NETHERITE_INGOT), 4, Component.literal("withdrew item from read-only slot"));
		helper.assertTrue(reloaded.get(26).isEmpty(), Component.literal("extra slot 53 now empty"));

		menu.removed(a);
		a.getInventory().clearContent();
		a.getEnderChestInventory().clearContent();
		storage.saveAndUnload(server.registryAccess(), A_ID);
	}

	private static void portableShulkerBox(GameTestHelper helper, ServerPlayer a) {
		a.getInventory().clearContent();
		ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
		ItemStack otherShulker = new ItemStack(Items.BLUE_SHULKER_BOX);
		a.getInventory().setItem(0, shulker);
		a.getInventory().setItem(1, otherShulker);

		ShulkerMenu menu = new ShulkerMenu(1, a.getInventory(), 0, shulker);
		helper.assertTrue(menu.stillValid(a), Component.literal("shulker menu valid while holding locked stack"));
		helper.assertValueEqual(menu.lockedMenuSlot(), 54, Component.literal("hotbar 0 maps to menu slot 54"));
		helper.assertTrue(!menu.getSlot(54).mayPickup(a), Component.literal("locked slot refuses pickup"));
		helper.assertTrue(!menu.getSlot(54).mayPlace(new ItemStack(Items.STONE)), Component.literal("locked slot refuses placement"));
		helper.assertTrue(!menu.getSlot(0).mayPlace(otherShulker), Component.literal("shulker refuses nested shulker"));

		// Attempting to swap or throw the locked shulker slot is ignored
		menu.clicked(54, 0, ContainerInput.THROW, a);
		menu.clicked(0, 0, ContainerInput.SWAP, a);
		helper.assertTrue(a.getInventory().getItem(0) == shulker, Component.literal("locked shulker stayed in hotbar slot 0"));

		// Placing items into shulker immediately persists to DataComponents.CONTAINER
		menu.getSlot(0).set(new ItemStack(Items.EMERALD, 5));
		menu.removed(a);

		ItemContainerContents saved = shulker.get(DataComponents.CONTAINER);
		helper.assertTrue(saved != null, Component.literal("shulker DataComponents.CONTAINER written"));
		NonNullList<ItemStack> readBack = NonNullList.withSize(27, ItemStack.EMPTY);
		saved.copyInto(readBack);
		helper.assertTrue(readBack.get(0).is(Items.EMERALD) && readBack.get(0).getCount() == 5,
				Component.literal("5 emeralds saved into shulker box item"));
		a.getInventory().clearContent();
	}

	private static void perRankPermissionsAndWarmup(GameTestHelper helper, MinecraftServer server, ConfigHandle config, ServerPlayer a) {
		AuditActor actor = AuditActor.server("gametest");
		config.set(QolSettings.WARMUP_SECONDS, 3);
		try {
			MejtaCoreAPI.ranks().clearRank(server, actor, A_ID, "qol_a");
			helper.assertValueEqual(MejtaQoL.teleports().warmupSeconds(a), 3, Component.literal("free warmup = 3s"));
			helper.assertValueEqual(HomeCommands.maxHomes(a), 3, Component.literal("free homes = 3"));
			helper.assertValueEqual(QolSettings.cooldownSeconds(config, QolSettings.RTP_COOLDOWN, a), 300, Component.literal("free rtp cooldown = 300s"));

			MejtaCoreAPI.ranks().setRank(server, actor, A_ID, "qol_a", "plus", "gametest");
			helper.assertValueEqual(MejtaQoL.teleports().warmupSeconds(a), 1, Component.literal("plus warmup = 1s"));
			helper.assertValueEqual(HomeCommands.maxHomes(a), 6, Component.literal("plus homes = 6"));
			helper.assertValueEqual(EnderChestManager.permittedRows(a), 5, Component.literal("plus ender chest rows = 5"));

			MejtaCoreAPI.ranks().setRank(server, actor, A_ID, "qol_a", "nitro", "gametest");
			helper.assertValueEqual(MejtaQoL.teleports().warmupSeconds(a), 0, Component.literal("nitro warmup = 0s"));
			helper.assertValueEqual(HomeCommands.maxHomes(a), 8, Component.literal("nitro homes = 8"));
			helper.assertValueEqual(QolSettings.cooldownSeconds(config, QolSettings.RTP_COOLDOWN, a), 120, Component.literal("nitro rtp cooldown = 120s"));
			helper.assertValueEqual(EnderChestManager.permittedRows(a), 6, Component.literal("nitro ender chest rows = 6"));
		} finally {
			MejtaCoreAPI.ranks().clearRank(server, actor, A_ID, "qol_a");
			config.set(QolSettings.WARMUP_SECONDS, 0);
		}
	}

	private static void v21CosmeticsAndProvider(GameTestHelper helper, MinecraftServer server, ServerPlayer a) {
		// EnderChestProvider registration & 6-row saving
		helper.assertTrue(MejtaCoreAPI.enderChests().isAvailable(), Component.literal("EnderChestProvider registered with MejtaCore"));
		AuditActor actor = AuditActor.server("gametest");
		MejtaCoreAPI.ranks().setRank(server, actor, A_ID, "qol_a", "nitro", "gametest");
		try {
			helper.assertValueEqual(MejtaCoreAPI.enderChests().rows(server, A_ID), 6, Component.literal("provider reports 6 rows for nitro"));
			Container live = MejtaCoreAPI.enderChests().liveContainer(a).orElseThrow();
			helper.assertValueEqual(live.getContainerSize(), 54, Component.literal("live container has 54 slots"));
			live.setItem(53, new ItemStack(Items.DIAMOND_BLOCK, 3));
			MejtaCoreAPI.enderChests().flush(server, A_ID);

			List<ItemStack> offline = MejtaCoreAPI.enderChests().loadOfflineExtra(server, A_ID);
			helper.assertValueEqual(offline.size(), 27, Component.literal("offline extra has 27 slots"));
			helper.assertTrue(offline.get(26).is(Items.DIAMOND_BLOCK) && offline.get(26).getCount() == 3,
					Component.literal("slot 53 persisted via provider"));

			// Save via offline API and verify live container stays in sync
			offline.set(26, new ItemStack(Items.EMERALD_BLOCK, 2));
			MejtaCoreAPI.enderChests().saveOfflineExtra(server, A_ID, offline);
			helper.assertTrue(live.getItem(53).is(Items.EMERALD_BLOCK) && live.getItem(53).getCount() == 2,
					Component.literal("live container synced with saveOfflineExtra"));
			live.setItem(53, ItemStack.EMPTY);
			MejtaCoreAPI.enderChests().flush(server, A_ID);

			// /crawl
			a.setOnGround(true);
			helper.assertValueEqual(MejtaQoL.crawl().toggle(a), 1, Component.literal("/crawl on"));
			helper.assertTrue(MejtaQoL.crawl().isCrawling(a) && a.getPose() == Pose.SWIMMING, Component.literal("crawling sets SWIMMING pose"));
			helper.assertValueEqual(MejtaQoL.crawl().toggle(a), 1, Component.literal("/crawl off"));
			helper.assertTrue(!MejtaQoL.crawl().isCrawling(a), Component.literal("crawl toggled off"));

			// /glow
			helper.assertValueEqual(MejtaQoL.glow().toggle(a), 1, Component.literal("/glow on"));
			helper.assertTrue(a.hasGlowingTag() && MejtaQoL.prefs().glowEnabled(A_ID), Component.literal("glow enabled and persisted"));
			helper.assertValueEqual(MejtaQoL.glow().toggle(a), 1, Component.literal("/glow off"));
			helper.assertTrue(!a.hasGlowingTag() && !MejtaQoL.prefs().glowEnabled(A_ID), Component.literal("glow disabled"));

			// /rename
			a.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
			helper.assertValueEqual(RenameCommand.rename(a, "Blade"), 0, Component.literal("/rename refuses empty hand"));
			a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
			helper.assertValueEqual(RenameCommand.rename(a, "&6Sunblade"), 1, Component.literal("/rename sets custom name"));
			Component customName = a.getMainHandItem().get(DataComponents.CUSTOM_NAME);
			helper.assertTrue(customName != null && customName.getString().equals("Sunblade"), Component.literal("formatted custom name applied"));
			helper.assertValueEqual(RenameCommand.clear(a), 1, Component.literal("/rename clear"));
			helper.assertTrue(a.getMainHandItem().get(DataComponents.CUSTOM_NAME) == null, Component.literal("custom name cleared"));
			a.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

			// /deathmsg
			helper.assertValueEqual(DeathMsgCommand.set(a, "&c{player} vanished into the void"), 1, Component.literal("/deathmsg set"));
			Component deathMsg = DeathMsgCommand.formatDeathMessage(a);
			helper.assertTrue(deathMsg != null && deathMsg.getString().contains("qol_a") && deathMsg.getString().contains("void"),
					Component.literal("custom death message rendered"));
			helper.assertValueEqual(DeathMsgCommand.clear(a), 1, Component.literal("/deathmsg clear"));
			helper.assertTrue(DeathMsgCommand.formatDeathMessage(a) == null, Component.literal("death message cleared"));

			// /trail
			helper.assertValueEqual(MejtaQoL.trails().select(a, TrailManager.TrailType.CHERRY), 1, Component.literal("/trail cherry"));
			helper.assertTrue(MejtaQoL.prefs().trail(A_ID).equals(Optional.of("cherry")), Component.literal("trail persisted"));
			helper.assertValueEqual(MejtaQoL.trails().clear(a), 1, Component.literal("/trail off"));
			helper.assertTrue(MejtaQoL.prefs().trail(A_ID).isEmpty(), Component.literal("trail cleared"));
		} finally {
			MejtaCoreAPI.ranks().clearRank(server, actor, A_ID, "qol_a");
		}
	}

	private static void v22Features(GameTestHelper helper, ServerLevel level, MinecraftServer server, ConfigHandle config, ServerPlayer a) {
		// 1. Stair and slab sitting checks
		BlockState bottomStair = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.HALF, Half.BOTTOM).setValue(StairBlock.FACING, Direction.NORTH);
		BlockState topStair = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.HALF, Half.TOP);
		BlockState bottomSlab = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
		BlockState topSlab = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
		BlockState doubleSlab = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE);

		helper.assertTrue(SitManager.isSittableBlock(bottomStair), Component.literal("bottom stair is sittable"));
		helper.assertTrue(!SitManager.isSittableBlock(topStair), Component.literal("top stair is not sittable"));
		helper.assertTrue(SitManager.isSittableBlock(bottomSlab), Component.literal("bottom slab is sittable"));
		helper.assertTrue(!SitManager.isSittableBlock(topSlab), Component.literal("top slab is not sittable"));
		helper.assertTrue(!SitManager.isSittableBlock(doubleSlab), Component.literal("double slab is not sittable"));
		helper.assertTrue(!SitManager.isSittableBlock(Blocks.STONE.defaultBlockState()), Component.literal("stone is not sittable"));
		helper.assertValueEqual(SitManager.blockSeatYaw(bottomStair, 0f), 0f, Component.literal("north stair faces south (0 yaw)"));

		BlockPos stairRel = new BlockPos(4, 1, 4);
		helper.setBlock(stairRel, bottomStair);
		helper.setBlock(stairRel.above(), Blocks.AIR);
		helper.assertTrue(SitManager.hasSpaceAbove(level, helper.absolutePos(stairRel)), Component.literal("clear space above stair"));
		helper.setBlock(stairRel.above(), Blocks.STONE);
		helper.assertTrue(!SitManager.hasSpaceAbove(level, helper.absolutePos(stairRel)), Component.literal("blocked space above stair"));
		helper.setBlock(stairRel.above(), Blocks.AIR);

		// 2. /light (builder night vision)
		PlayerList players = server.getPlayerList();
		players.op(a.nameAndId(), Optional.of(LevelBasedPermissionSet.MODERATOR), Optional.empty());
		try {
			a.removeEffect(MobEffects.NIGHT_VISION);
			helper.assertValueEqual(MejtaQoL.builderQol().toggleLight(a), 1, Component.literal("/light enabled"));
			MobEffectInstance effect = a.getEffect(MobEffects.NIGHT_VISION);
			helper.assertTrue(effect != null && effect.isInfiniteDuration() && !effect.isVisible(),
					Component.literal("/light grants infinite hidden-particle night vision"));

			config.set(QolSettings.LIGHT_ENABLED, false);
			MejtaQoL.builderQol().syncLight(a);
			helper.assertTrue(a.getEffect(MobEffects.NIGHT_VISION) == null && !MejtaQoL.builderQol().isLightEnabled(A_ID),
					Component.literal("/light removed cleanly when config disabled"));
			config.set(QolSettings.LIGHT_ENABLED, true);

			helper.assertValueEqual(MejtaQoL.builderQol().toggleLight(a), 1, Component.literal("/light re-enabled"));
			helper.assertValueEqual(MejtaQoL.builderQol().toggleLight(a), 1, Component.literal("/light toggled off"));
			helper.assertTrue(a.getEffect(MobEffects.NIGHT_VISION) == null, Component.literal("night vision removed on toggle"));
		} finally {
			players.deop(a.nameAndId());
		}

		// 3. Campfire rest
		BlockPos fireRel = new BlockPos(3, 1, 5);
		helper.setBlock(fireRel, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true));
		Vec3 nearFire = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 1, 5)));
		a.teleportTo(nearFire.x, nearFire.y, nearFire.z);
		a.setOnGround(true);
		a.getFoodData().setFoodLevel(14);
		a.getFoodData().setSaturation(0.0f);
		helper.assertTrue(MejtaQoL.builderQol().processCampfireRest(a), Component.literal("campfire rest triggers near lit campfire"));
		helper.assertValueEqual(a.getFoodData().getFoodLevel(), 15, Component.literal("campfire rest restores gentle food"));
		helper.assertTrue(a.getFoodData().getSaturationLevel() > 0.0f, Component.literal("campfire rest restores gentle saturation"));

		helper.setBlock(fireRel, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false));
		helper.assertTrue(!MejtaQoL.builderQol().processCampfireRest(a), Component.literal("unlit campfire does not trigger rest"));
		a.getFoodData().setFoodLevel(20);
		a.getFoodData().setSaturation(5.0f);

		// 4. Playtime milestones (cosmetic chat tag, never modifies rank)
		PlaytimeMilestones.Milestone first = PlaytimeMilestones.defaultMilestones().getFirst();
		a.getStats().setValue(a, Stats.CUSTOM.get(Stats.PLAY_TIME), 0);
		helper.assertTrue(!MejtaQoL.playtime().claim(a, first), Component.literal("milestone refused before 5h"));

		a.getStats().setValue(a, Stats.CUSTOM.get(Stats.PLAY_TIME), (int) first.requiredTicks());
		String rankBefore = MejtaCoreAPI.ranks().rankId(A_ID);
		helper.assertTrue(MejtaQoL.playtime().claim(a, first), Component.literal("5h milestone claimed"));
		helper.assertTrue(!MejtaQoL.playtime().claim(a, first), Component.literal("duplicate claim refused"));
		helper.assertTrue(MejtaCoreAPI.chat().chatTag(A_ID).equals(Optional.of(first.chatTag())), Component.literal("cosmetic chatTag set"));
		helper.assertValueEqual(MejtaCoreAPI.ranks().rankId(A_ID), rankBefore, Component.literal("paid/stored rank untouched"));
		a.getStats().setValue(a, Stats.CUSTOM.get(Stats.PLAY_TIME), 0);

		// 5. Warp categories
		helper.assertValueEqual(WarpCommands.set(a, "mesa", "biomes"), 1, Component.literal("/setwarp with category"));
		helper.assertValueEqual(WarpCommands.book().byCategory("biomes").size(), 1, Component.literal("biomes category contains warp"));
		helper.assertValueEqual(WarpCommands.set(a, "bad", "nonexistent"), 0, Component.literal("/setwarp rejects unknown category"));
		helper.assertValueEqual(WarpCommands.delete(a, "mesa"), 1, Component.literal("cleanup categorized warp"));
	}

	private static void assertAt(GameTestHelper helper, ServerPlayer p, Vec3 expected, String when) {
		helper.assertTrue(p.position().distanceTo(expected) < 0.01, Component.literal(p.getGameProfile().name() + " " + when + ": at "
				+ p.position() + ", expected " + expected));
	}
}
