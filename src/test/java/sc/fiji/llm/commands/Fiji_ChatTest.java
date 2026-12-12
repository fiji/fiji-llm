/*-
 * #%L
 * Fiji software for LLM integration.
 * %%
 * Copyright (C) 2025 - 2026 Fiji developers.
 * %%
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 * 
 * 1. Redistributions of source code must retain the above copyright notice,
 *    this list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 * 
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDERS OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 * #L%
 */

package sc.fiji.llm.commands;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.scijava.AbstractContextual;
import org.scijava.Context;
import org.scijava.command.CommandInfo;
import org.scijava.command.CommandService;
import org.scijava.plugin.AbstractSingletonService;
import org.scijava.prefs.PrefService;

import dev.langchain4j.memory.chat.TokenWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import sc.fiji.llm.provider.AnthropicProvider;
import sc.fiji.llm.provider.Gemma4Provider;
import sc.fiji.llm.provider.LLMProvider;
import sc.fiji.llm.provider.ProviderService;

public class Fiji_ChatTest {

	private static Context context;

	@BeforeClass
	public static void setUpContext() {
		context = new Context(CommandService.class, PrefService.class);
	}

	@AfterClass
	public static void tearDownContext() {
		if (context != null) context.dispose();
	}

	@Test
	public void testServiceInfoMatchesProviderType() {
		final String hosted = Fiji_Chat.formatServiceInfo(new AnthropicProvider());
		assertTrue(hosted.contains("Cloud AI service."));
		assertTrue(hosted.contains("Powerful remotely hosted models."));
		assertTrue(hosted.contains(
			"Data handling and retention are subject to provider policies."));
		assertFalse(hosted.contains("Local AI service."));

		final String local = Fiji_Chat.formatServiceInfo(new Gemma4Provider());
		assertTrue(local.contains("Local AI service."));
		assertTrue(local.contains("Models run on your hardware."));
		assertTrue(local.contains("All data and messages stay on your computer."));
		assertFalse(local.contains("Cloud AI service."));
	}

	@Test
	public void testFormatCost() {
		assertTrue(Fiji_Chat.formatCost(new LLMProvider.ModelCost(0.2, 1.2))
			.contains("Relative API Cost"));
		final String low = Fiji_Chat.formatCost(new LLMProvider.ModelCost(0.2,
			1.2));
		assertTrue(low.contains(">Low</b>"));
		assertFalse(low.contains(">Medium</b>"));
		assertFalse(low.contains(">High</b>"));
		assertTrue(low.contains("cellspacing='0'"));
		assertTrue(low.contains("valign='middle'"));
		assertTrue(low.contains("#2e7d32"));
		assertFalse(low.contains("#c58a00"));
		assertFalse(low.contains("#c62828"));

		final String medium = Fiji_Chat.formatCost(new LLMProvider.ModelCost(2.0,
			10.0));
		assertFalse(medium.contains(">Low</b>"));
		assertTrue(medium.contains(">Medium</b>"));
		assertFalse(medium.contains(">High</b>"));
		assertTrue(medium.contains("#c58a00"));
		assertFalse(medium.contains("#2e7d32"));
		assertFalse(medium.contains("#c62828"));

		final String high = Fiji_Chat.formatCost(new LLMProvider.ModelCost(4.0,
			20.0));
		assertFalse(high.contains(">Low</b>"));
		assertFalse(high.contains(">Medium</b>"));
		assertTrue(high.contains(">High</b>"));
		assertTrue(high.contains("#c62828"));
		assertFalse(high.contains("#2e7d32"));
		assertFalse(high.contains("#c58a00"));
	}

	@Test
	public void testFormatDemand() {
		final String low = Fiji_Chat.formatDemand(new LLMProvider.ModelDemand(8.0,
			0.0));
		assertTrue(low.contains("Relative Local Demand"));
		assertTrue(low.contains(">Low</b>"));

		final String medium = Fiji_Chat.formatDemand(new LLMProvider.ModelDemand(
			14.0, 0.0));
		assertTrue(medium.contains(">Medium</b>"));

		final String high = Fiji_Chat.formatDemand(new LLMProvider.ModelDemand(19.0,
			0.0));
		assertTrue(high.contains(">High</b>"));
	}

	@Test
	public void testProviderSelectionInitializesOnlySelectedProviderBeforeListingModels()
		throws Exception
	{
		final PrefService prefService = context.getService(PrefService.class);
		final String originalProvider = prefService.get(Fiji_Chat.class,
			Fiji_Chat.LAST_CHAT_PROVIDER);
		final String originalModel = prefService.get(Fiji_Chat.class,
			Fiji_Chat.LAST_CHAT_MODEL);
		final String originalAutoRun = prefService.get(Fiji_Chat.class,
			Fiji_Chat.AUTO_RUN);
		try {
			prefService.remove(Fiji_Chat.class, Fiji_Chat.LAST_CHAT_PROVIDER);
			prefService.remove(Fiji_Chat.class, Fiji_Chat.LAST_CHAT_MODEL);
			prefService.remove(Fiji_Chat.class, Fiji_Chat.AUTO_RUN);

			final RecordingProvider cloud = new RecordingProvider("CloudStub", true);
			final RecordingProvider local = new RecordingProvider("LocalStub", false);
			final StubProviderService stubProviders = new StubProviderService(List.of(
				cloud, local));

			final CommandInfo info = context.getService(CommandService.class)
				.getCommand(Fiji_Chat.class);
			final Fiji_Chat command = (Fiji_Chat) info.createModule();
			setField(command.getClass().getSuperclass(), command, "commandService",
				context.getService(CommandService.class));
			setField(Fiji_Chat.class, command, "providerService", stubProviders);
			setField(Fiji_Chat.class, command, "prefService", prefService);

			command.initialize();

			assertEquals(List.of("initialize", "getAvailableModels"), cloud.events);
			assertTrue("Unselected local provider should not be initialized",
				local.events.isEmpty());

			command.setInput("provider", "LocalStub");
			command.providerChanged();

			assertEquals(List.of("initialize", "getAvailableModels"), local.events);
			assertEquals(List.of("local-model"), command.getInfo().getMutableInput(
				"model", String.class).getChoices());
		}
		finally {
			restorePref(prefService, Fiji_Chat.LAST_CHAT_PROVIDER, originalProvider);
			restorePref(prefService, Fiji_Chat.LAST_CHAT_MODEL, originalModel);
			restorePref(prefService, Fiji_Chat.AUTO_RUN, originalAutoRun);
		}
	}

	private static void setField(final Class<?> owner, final Object target,
		final String name, final Object value) throws Exception
	{
		final Field field = owner.getDeclaredField(name);
		field.setAccessible(true);
		field.set(target, value);
	}

	private static void restorePref(final PrefService prefService,
		final String key, final String original)
	{
		if (original == null) {
			prefService.remove(Fiji_Chat.class, key);
		}
		else {
			prefService.put(Fiji_Chat.class, key, original);
		}
	}

	private static final class StubProviderService extends
		AbstractSingletonService<LLMProvider> implements ProviderService
	{

		private final List<LLMProvider> providers;

		private StubProviderService(final List<LLMProvider> providers) {
			this.providers = providers;
		}

		@Override
		public List<LLMProvider> getInstances() {
			return providers;
		}

		@Override
		public LLMProvider getProvider(final String providerName) {
			return providers.stream().filter(p -> p.getName().equals(providerName))
				.findFirst().orElse(null);
		}

		@Override
		public Class<LLMProvider> getPluginType() {
			return LLMProvider.class;
		}
	}

	private static final class RecordingProvider extends AbstractContextual
		implements LLMProvider
	{

		private final String name;
		private final boolean requiresApiKey;
		private final List<String> events = new ArrayList<>();
		private boolean initialized;

		private RecordingProvider(final String name, final boolean requiresApiKey) {
			this.name = name;
			this.requiresApiKey = requiresApiKey;
		}

		@Override
		public void initialize() {
			initialized = true;
			events.add("initialize");
		}

		@Override
		public boolean requiresApiKey() {
			return requiresApiKey;
		}

		@Override
		public String getName() {
			return name;
		}

		@Override
		public String getDescription() {
			return name;
		}

		@Override
		public List<String> getAvailableModels() {
			events.add("getAvailableModels");
			if (!requiresApiKey) {
				return initialized ? List.of("local-model") : List.of(
					"local-model* (remote)");
			}
			return List.of("cloud-model");
		}

		@Override
		public String getModelsDocumentationUrl() {
			return "https://example.invalid/models";
		}

		@Override
		public LocalDate getModelsDocumentationLastModified() {
			return LocalDate.of(2026, 1, 1);
		}

		@Override
		public String getApiKeyUrl() {
			return requiresApiKey ? "https://example.invalid/keys" : "";
		}

		@Override
		public TokenWindowChatMemory createTokenChatMemory(final String modelName) {
			return null;
		}

		@Override
		public ChatModel createChatModel(final String modelName) {
			return null;
		}

		@Override
		public StreamingChatModel createStreamingChatModel(final String modelName) {
			return null;
		}
	}
}
