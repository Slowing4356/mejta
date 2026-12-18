package com.mejta.mejtadiscord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

import com.mejta.mejtadiscord.text.Inbound;

class ChatRelayFormatTest {
	private static final String FORMAT = "[Discord] {user}: {message}";

	@Test
	void formatsPlainMessageIdenticallyToTemplate() {
		Inbound in = new Inbound("1", "Alice", "hello world");
		Component c = ChatRelay.formatForMinecraft(in, FORMAT, 256, List.of());
		assertNotNull(c);
		assertEquals("[Discord] Alice: hello world", c.getString());
	}

	@Test
	void rendersRepliesWithHoverSnippetAndClickableCyanAttachments() {
		Inbound in = new Inbound("1", "Alice", "look!",
				new Inbound.Reply("Bob", "check this out"),
				List.of(new Inbound.Attachment("photo.png", "https://cdn.discordapp.com/attachments/1/2/photo.png", "image/png", 4096)));
		Component c = ChatRelay.formatForMinecraft(in, FORMAT, 256, List.of());
		assertNotNull(c);
		assertEquals("[Discord] Alice (replying to Bob): look! [Attachment: photo.png]", c.getString());

		// Find reply sibling and check gray hover text
		Component replyPart = c.getSiblings().stream()
				.filter(s -> s.getString().contains("replying to Bob")).findFirst().orElseThrow();
		assertEquals(ChatFormatting.GRAY.getColor(), replyPart.getStyle().getColor().getValue());
		assertTrue(replyPart.getStyle().getHoverEvent() instanceof HoverEvent.ShowText show
				&& show.value().getString().contains("check this out"));

		// Find attachment sibling and check aqua color + OpenUrl click event + hover size
		Component attPart = c.getSiblings().stream()
				.filter(s -> s.getString().equals("[Attachment: photo.png]")).findFirst().orElseThrow();
		assertEquals(ChatFormatting.AQUA.getColor(), attPart.getStyle().getColor().getValue());
		assertTrue(attPart.getStyle().getClickEvent() instanceof ClickEvent.OpenUrl open
				&& open.uri().equals(URI.create("https://cdn.discordapp.com/attachments/1/2/photo.png")));
		assertTrue(attPart.getStyle().getHoverEvent() instanceof HoverEvent.ShowText show
				&& show.value().getString().contains("4.0 KB"));
	}

	@Test
	void handlesAttachmentOnlyMessageAndRejectsNonHttpsClickUrl() {
		Inbound in = new Inbound("1", "Alice", "", null,
				List.of(new Inbound.Attachment("doc.txt", "http://insecure.example/doc.txt", "text/plain", 512)));
		Component c = ChatRelay.formatForMinecraft(in, FORMAT, 256, List.of());
		assertNotNull(c);
		assertEquals("[Discord] Alice: [Attachment: doc.txt]", c.getString());
		Component attPart = c.getSiblings().stream()
				.filter(s -> s.getString().equals("[Attachment: doc.txt]")).findFirst().orElseThrow();
		assertNull(attPart.getStyle().getClickEvent(), "plain http URLs must not become clickable");
	}

	@Test
	void computesTpsAndMsptAccurately() {
		assertEquals(20.0, MejtaDiscord.computeTps(0L));
		assertEquals(20.0, MejtaDiscord.computeTps(25_000_000L)); // 25ms tick -> capped at 20 TPS
		assertEquals(25.0, MejtaDiscord.computeMspt(25_000_000L), 0.001);
		assertEquals(10.0, MejtaDiscord.computeTps(100_000_000L), 0.001); // 100ms tick -> 10 TPS
	}
}
