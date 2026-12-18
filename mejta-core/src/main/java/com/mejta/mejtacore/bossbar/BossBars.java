package com.mejta.mejtacore.bossbar;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;

import com.mejta.mejtacore.api.bossbar.BossBarService;

/** {@link BossBarService} implementation managing server-wide {@link ServerBossEvent}s cleanly. */
public final class BossBars implements BossBarService {
	private static final BossBars INSTANCE = new BossBars();

	private final Map<String, ServerBossEvent> bars = new ConcurrentHashMap<>();

	private BossBars() {
	}

	public static BossBars get() {
		return INSTANCE;
	}

	public static void register() {
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayer player = handler.player;
			for (ServerBossEvent bar : INSTANCE.bars.values()) {
				bar.addPlayer(player);
			}
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			ServerPlayer player = handler.player;
			for (ServerBossEvent bar : INSTANCE.bars.values()) {
				bar.removePlayer(player);
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> INSTANCE.removeAll());
	}

	@Override
	public void show(MinecraftServer server, String id, Component title, float progress,
			BossEvent.BossBarColor color, BossEvent.BossBarOverlay overlay) {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(title, "title");
		float clamped = Math.clamp(progress, 0.0f, 1.0f);
		BossEvent.BossBarColor c = color == null ? BossEvent.BossBarColor.YELLOW : color;
		BossEvent.BossBarOverlay o = overlay == null ? BossEvent.BossBarOverlay.PROGRESS : overlay;

		ServerBossEvent bar = bars.computeIfAbsent(id, k -> {
			UUID barId = UUID.nameUUIDFromBytes(("mejtacore:bossbar:" + k).getBytes(StandardCharsets.UTF_8));
			ServerBossEvent created = new ServerBossEvent(barId, title, c, o);
			created.setVisible(true);
			return created;
		});
		bar.setName(title);
		bar.setProgress(clamped);
		bar.setColor(c);
		bar.setOverlay(o);
		bar.setVisible(true);
		if (server != null) {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				if (!bar.getPlayers().contains(player)) {
					bar.addPlayer(player);
				}
			}
		}
	}

	@Override
	public boolean isActive(String id) {
		return id != null && bars.containsKey(id);
	}

	@Override
	public void remove(String id) {
		if (id == null) {
			return;
		}
		ServerBossEvent bar = bars.remove(id);
		if (bar != null) {
			bar.removeAllPlayers();
			bar.setVisible(false);
		}
	}

	@Override
	public void removeAll() {
		for (ServerBossEvent bar : bars.values()) {
			bar.removeAllPlayers();
			bar.setVisible(false);
		}
		bars.clear();
	}
}
