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

package sc.fiji.llm.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.Test;

import com.google.gson.JsonObject;

import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.openai.OpenAiResponsesChatRequestParameters;

public class ProviderCapabilityTest {

	/**
	 * Verifies that provider parsers retain model facts while ignoring prose.
	 *
	 * @throws Exception if a provider cannot fingerprint the fixture
	 */
	@Test
	public void testProviderDocumentationFactsRetainModelFacts() throws Exception {
		final String claude = "<p>volatile prose</p><table>" +
			"<tr><th>Pricing</th><td>$1 / input</td><td>$5 / output</td></tr>" +
			"<tr><th>Claude API ID</th><td>claude-haiku</td></tr>" +
			"<tr><th>Retirement</th><td>Not sooner than 2027</td></tr></table>";
		final String claudeWithNewModel = claude.replace("<td>claude-haiku</td>",
			"<td>claude-haiku</td><td>claude-new</td>");
		final AnthropicProvider anthropic = new AnthropicProvider();
		assertEquals(anthropic.getModelsDocumentationFacts(claude), anthropic
			.getModelsDocumentationFacts(claude.replace("volatile prose",
				"different prose")));
		assertNotEquals(anthropic.getModelsDocumentationFacts(claude), anthropic
			.getModelsDocumentationFacts(claudeWithNewModel));

		final String openAI = "<div class='card'><a href='/api/docs/models/gpt-luna'>" +
			"GPT Luna</a><div class='row'><div><span " +
			"data-catalogue-label=''>Model ID</span></div><div><button>" +
			"<span>gpt-luna</span></button></div></div><div class='row'><div>" +
			"<span data-catalogue-label=''>Input price</span></div><div>" +
			"<span>$0.1 / Input MTok</span></div></div><div class='row'><div>" +
			"<span data-catalogue-label=''>Output price</span></div><div>" +
			"<span>$0.5 / Output MTok</span></div></div></div>";
		final OpenAIProvider openAIProvider = new OpenAIProvider();
		final JsonObject openAIFacts = openAIProvider
			.getModelsDocumentationFacts(openAI).getAsJsonObject("models")
			.getAsJsonObject("gpt-luna");
		assertEquals("$0.1 / Input MTok", openAIFacts.get("input_price")
			.getAsString());
		assertEquals("$0.5 / Output MTok", openAIFacts.get("output_price")
			.getAsString());
		assertEquals("active", openAIFacts.get("lifecycle").getAsString());
		assertNotEquals(openAIProvider.getModelsDocumentationFacts(openAI),
			openAIProvider.getModelsDocumentationFacts(openAI.replace("$0.1",
				"$0.2")));
		assertNotEquals(openAIProvider.getModelsDocumentationFacts(openAI),
			openAIProvider.getModelsDocumentationFacts(openAI.replace("GPT Luna",
				"GPT Luna Deprecated")));

		final String gemini = "<h3>Stable</h3><table><tr><th>Model</th>" +
			"<th>Endpoint</th></tr><tr><td>Gemini Lite</td>" +
			"<td>gemini-lite</td></tr></table>";
		final GeminiProvider geminiProvider = new GeminiProvider();
		assertNotEquals(geminiProvider.getModelsDocumentationFacts(gemini),
			geminiProvider.getModelsDocumentationFacts(gemini.replace(
				"gemini-lite", "gemini-new")));

		final String geminiSource = "## Gemini 4 {#gemini-4}\n" +
			"Gemini 4 Hydrogen — Fast model.\n" +
			"[/docs/models/gemini-4-hydrogen](/docs/models/gemini-4-hydrogen)\n" +
			"## All Gemini 4 models {#all-gemini-4-models}\n" +
			"<table><thead><tr><th>Model</th><th>Endpoint</th></tr></thead>" +
			"<tbody><tr><th>[Gemini 4 Hydrogen](/docs/models/gemini-4-hydrogen)</th>" +
			"<th>`gemini-4-hydrogen`</th></tr></tbody></table>\n" +
			"## Gemini 3 {#gemini-3}\n" +
			"[Gemini 3.8 Flash](/docs/models/gemini-3.8-flash) — Stable — Flash model.\n" +
			"[Gemini 3.6 Flash](/docs/models/gemini-3.6-flash) — New — New model.\n" +
			"[Gemini 3 Flash](/docs/models/gemini-3-flash-preview) — Preview — Preview model.\n" +
			"## All Gemini 3 models {#all-gemini-3-models}\n" +
			"<table><thead><tr><th>Model</th><th>Endpoint</th></tr></thead>" +
			"<tbody><tr><th>[Gemini 3.8 Flash](/docs/models/gemini-3.8-flash)</th>" +
			"<th>`gemini-3.8-flash`</th></tr>" +
			"<tr><td>[Gemini 3.6 Flash](/docs/models/gemini-3.6-flash)</td>" +
			"<td>`gemini-3.6-flash`</td></tr>" +
			"<tr><td>[Gemini 3 Flash](/docs/models/gemini-3-flash-preview)</td>" +
			"<td>`gemini-3-flash-preview`</td></tr>" +
			"<tr><td>[Gemini 3.5 Transcribe](/docs/models/gemini-3.5-transcribe)</td>" +
			"<td>`gemini-3.5-transcribe`\n`gemini-3.5-transcribe-live`</td></tr>" +
			"</tbody></table>\n" +
			"## Audio models {#audio-models}\n" +
			"<table><thead><tr><th>Model</th><th>Description</th><th>Endpoint</th></tr></thead>" +
			"<tbody><tr><td>[Gemini Transcribe Live 1](/docs/models/gemini-transcribe-live-1)</td>" +
			"<td>Low-latency streaming speech-to-text model.</td>" +
			"<td>`gemini-transcribe-live-1`</td></tr></tbody></table>\n" +
			"## Previous models {#previous-models}\n" +
			"<table><thead><tr><th>Model</th><th>Description</th><th>Endpoint</th></tr></thead>" +
			"<tbody><tr><th>[Gemini 2.0 Flash](/docs/models/gemini-2.0-flash) (Shut down)</th>" +
			"<th>Second-generation model.</th><th>`gemini-2.0-flash`</th></tr>" +
			"<tr><td>[Gemini Legacy](/docs/models/gemini-legacy-1)</td>" +
			"<td>Deprecated-only model.</td><td>`gemini-legacy-1`</td></tr>" +
			"</tbody></table>";
		final JsonObject geminiDocumentationFacts = geminiProvider
			.getModelsDocumentationFacts(geminiSource);
		final JsonObject geminiSourceFacts = geminiDocumentationFacts.getAsJsonObject(
			"models");
		assertEquals(Set.of("gemini-4-hydrogen", "gemini-3.8-flash",
			"gemini-3.6-flash", "gemini-3-flash-preview", "gemini-3.5-transcribe",
			"gemini-3.5-transcribe-live", "gemini-transcribe-live-1",
			"gemini-2.0-flash", "gemini-legacy-1"), geminiSourceFacts.keySet());
		assertEquals("unknown", geminiSourceFacts.get("gemini-4-hydrogen")
			.getAsJsonObject().get("lifecycle").getAsString());
		assertEquals("stable", geminiSourceFacts.get("gemini-3.8-flash")
			.getAsJsonObject().get("lifecycle").getAsString());
		assertEquals("unknown", geminiSourceFacts.get("gemini-3.6-flash")
			.getAsJsonObject().get("lifecycle").getAsString());
		assertEquals("preview", geminiSourceFacts.get("gemini-3-flash-preview")
			.getAsJsonObject().get("lifecycle").getAsString());
		assertEquals("unknown", geminiSourceFacts.get("gemini-transcribe-live-1")
			.getAsJsonObject().get("lifecycle").getAsString());
		assertEquals("shut-down", geminiSourceFacts.get("gemini-2.0-flash")
			.getAsJsonObject().get("lifecycle").getAsString());
		assertEquals("previous", geminiSourceFacts.get("gemini-legacy-1")
			.getAsJsonObject().get("lifecycle").getAsString());
		assertEquals(Map.of("gemini-3.6-flash", URI.create(
			"https://aistudio.google.com/docs/models/gemini-3.6-flash"),
			"gemini-4-hydrogen", URI.create(
				"https://aistudio.google.com/docs/models/gemini-4-hydrogen")),
			geminiProvider.modelDocumentationUrlsForUnknownLifecycles(geminiSource,
				geminiDocumentationFacts));

		geminiProvider.updateModelLifecycle(geminiDocumentationFacts,
			"gemini-4-hydrogen", "*   Stable: `gemini-4-hydrogen`\n");
		assertEquals("stable", geminiSourceFacts.get("gemini-4-hydrogen")
			.getAsJsonObject().get("lifecycle").getAsString());
	}

	@Test
	public void testDocumentationDifferenceIsReported() {
		final GeminiProvider provider = new GeminiProvider() {

			@Override
			public LocalDate getModelsDocumentationLastModified() {
				return LocalDate.of(2026, 10, 25);
			}
		};
		final JsonObject previousFacts = new JsonObject();
		final JsonObject previousModels = new JsonObject();
		final JsonObject previousModel = new JsonObject();
		previousModel.addProperty("lifecycle", "stable");
		previousModels.add("gemini-old", previousModel);
		previousFacts.add("models", previousModels);
		final JsonObject previousObservedFacts = new JsonObject();
		final JsonObject previousObservedModels = new JsonObject();
		final JsonObject previousObservedModel = new JsonObject();
		previousObservedModel.addProperty("lifecycle", "stable");
		previousObservedModels.add("gemini-intermediate", previousObservedModel);
		previousObservedFacts.add("models", previousObservedModels);
		final JsonObject previousDocumentation = new JsonObject();
		previousDocumentation.add("baseline_facts", previousFacts);
		previousDocumentation.add("facts", previousObservedFacts);
		final JsonObject previous = new JsonObject();
		previous.add("models_documentation", previousDocumentation);

		final JsonObject currentFacts = new JsonObject();
		final JsonObject currentModels = new JsonObject();
		final JsonObject currentModel = new JsonObject();
		currentModel.addProperty("lifecycle", "stable");
		currentModels.add("gemini-new", currentModel);
		currentFacts.add("models", currentModels);
		final JsonObject currentDocumentation = new JsonObject();
		currentDocumentation.add("facts", currentFacts);
		final List<String> failures = new ArrayList<>();

		ProviderHealthProbe.compareWithPrevious(provider, "models_documentation",
			currentDocumentation, previous, failures);

		assertTrue(currentDocumentation.has("changes"));
		assertTrue(currentDocumentation.get("changes").isJsonArray());
		assertTrue(currentDocumentation.get("changes").toString().contains("gemini-old"));
		assertTrue(currentDocumentation.get("changes").toString().contains("gemini-new"));
		assertTrue(!currentDocumentation.get("changes").toString().contains(
			"gemini-intermediate"));
		assertTrue(failures.get(0).contains("gemini-new"));
	}

	/**
	 * Verifies that a changed provider marker establishes a baseline.
	 */
	@Test
	public void testDocumentationBaselineMarker() {
		final GeminiProvider provider = new GeminiProvider();
		final LocalDate currentDate = provider.getModelsDocumentationLastModified();
		final LocalDate previousDate = currentDate.minusDays(1);
		assertTrue(!ProviderHealthProbe.shouldEstablishDocumentationBaseline(provider,
			currentDate));
		assertTrue(ProviderHealthProbe.shouldEstablishDocumentationBaseline(provider,
			previousDate));
		assertTrue(ProviderHealthProbe.shouldEstablishDocumentationBaseline(provider,
			null));
		assertEquals(currentDate, ProviderHealthProbe.acceptedDocumentationDate(provider,
			previousDate, true));
		assertEquals(previousDate, ProviderHealthProbe.acceptedDocumentationDate(provider,
			previousDate, false));
	}

	@Test
	public void testApiKeyUrlChangesDoNotRequireReview() {
		final GeminiProvider provider = new GeminiProvider();
		final JsonObject previous = new JsonObject();
		final JsonObject previousApiKey = new JsonObject();
		previousApiKey.addProperty("url", "https://aistudio.google.com/app/apikey");
		previousApiKey.addProperty("status", 200);
		previous.add("api_key", previousApiKey);
		final JsonObject currentApiKey = new JsonObject();
		currentApiKey.addProperty("url", "https://aistudio.google.com/api-keys");
		currentApiKey.addProperty("status", 200);
		final List<String> failures = new ArrayList<>();

		ProviderHealthProbe.compareWithPrevious(provider, "api_key", currentApiKey,
			previous, failures);

		assertTrue(failures.isEmpty());
		assertTrue(!currentApiKey.has("changed_since_previous"));
	}

	@Test
	public void testOpenAiVisionSupport() {
		final OpenAIProvider provider = new OpenAIProvider();
		assertEquals(List.of("Luna 5.6", "Luna 6", "Terra 6", "Sol 6"), provider
			.getAvailableModels());
		for (final String model : provider.getAvailableModels()) {
			assertEquals(model, LLMProvider.VisionSupport.SUPPORTED, provider
				.getVisionSupport(model));
		}
		assertEquals(LLMProvider.VisionSupport.UNKNOWN, provider
			.getVisionSupport("future-model"));
	}

	@Test
	public void testOpenAiReasoningEffortByModel() {
		final OpenAIProvider provider = new OpenAIProvider();
		final OpenAiResponsesChatRequestParameters lunaParameters =
			(OpenAiResponsesChatRequestParameters) provider
				.defaultChatRequestParameters(
				"Luna 6");
		final OpenAiResponsesChatRequestParameters solParameters =
			(OpenAiResponsesChatRequestParameters) provider
				.defaultChatRequestParameters("Sol 6");

		assertEquals("none", lunaParameters.reasoningEffort());
		assertEquals("medium", solParameters.reasoningEffort());
	}

	@Test
	public void testOpenAiProviderModelIdUsesSolReasoningEffort() {
		final OpenAiResponsesChatRequestParameters parameters =
			(OpenAiResponsesChatRequestParameters) new OpenAIProvider()
				.defaultChatRequestParameters("gpt-6.2-sol");
		assertEquals("medium", parameters.reasoningEffort());
	}

	@Test
	public void testHostedProviderCosts() {
		final OpenAIProvider openAI = new OpenAIProvider();
		assertEquals(new LLMProvider.ModelCost(0.20, 1.20), openAI.getCost(
			"Luna 5.6").get());
		assertEquals(new LLMProvider.ModelCost(1.00, 5.00), openAI.getCost(
			"Terra 6").get());
		assertEquals(new LLMProvider.ModelCost(2.00, 10.00), openAI.getCost(
			"Sol 6").get());
		assertEquals(Optional.empty(), openAI.getCost("future-model"));

		final AnthropicProvider anthropic = new AnthropicProvider();
		assertEquals(new LLMProvider.ModelCost(0.50, 2.50), anthropic.getCost(
			"Haiku").get());
		assertEquals(LLMProvider.VisionSupport.SUPPORTED, anthropic
			.getVisionSupport("claude-haiku-5-5"));
		assertEquals(new LLMProvider.ModelCost(4.00, 20.00), anthropic.getCost(
			"Opus").get());
		assertEquals(Optional.empty(), anthropic.getCost("Fable"));
		assertEquals(Optional.empty(), anthropic.getCost("future-model"));
		assertEquals(Optional.empty(), anthropic.getCost(null));

		final GeminiProvider gemini = new GeminiProvider();
		assertEquals(new LLMProvider.ModelCost(0.30, 2.50), gemini.getCost(
			"gemini-3.5-flash-lite").get());
		assertEquals(new LLMProvider.ModelCost(0.25, 1.50), gemini.getCost(
			"gemini-3.1-flash-lite").get());
		assertEquals(new LLMProvider.ModelCost(0.75, 3.75), gemini.getCost(
			"gemini-3.6-flash").get());
		assertEquals(new LLMProvider.ModelCost(0.75, 3.75), gemini.getCost(
			"gemini-3.8-flash").get());
		assertEquals(new LLMProvider.ModelCost(1.50, 7.50), gemini.getCost(
			"gemini-4-hydrogen").get());
		assertEquals(new LLMProvider.ModelCost(3.00, 15.00), gemini.getCost(
			"gemini-4-neon").get());
		assertEquals(new LLMProvider.ModelCost(4.00, 20.00), gemini.getCost(
			"gemini-4-carbon").get());
		assertEquals(Optional.empty(), gemini.getCost("future-model"));
		assertEquals(Optional.empty(), gemini.getCost(null));
	}

	@Test
	public void testHostedProviderMemoryLimits() {
		assertEquals(691_500, OpenAIProvider.getMemoryTokenLimit());
		assertEquals(786_432, GeminiProvider.getMemoryTokenLimit());
	}

	@Test
	public void testHostedVisionSupport() {
		final GeminiProvider gemini = new GeminiProvider();
		assertEquals(List.of("gemini-3.5-flash-lite", "gemini-3.1-flash-lite",
			"gemini-3.6-flash", "gemini-3.8-flash", "gemini-4-hydrogen",
			"gemini-4-neon", "gemini-4-carbon"), gemini.getAvailableModels());
		for (final String model : gemini.getAvailableModels()) {
			assertEquals(model, LLMProvider.VisionSupport.SUPPORTED, gemini
				.getVisionSupport(model));
		}
		assertEquals(LLMProvider.VisionSupport.UNKNOWN, gemini
			.getVisionSupport("future-model"));

		final AnthropicProvider anthropic = new AnthropicProvider();
		assertEquals(List.of("Haiku", "Sonnet", "Opus"), anthropic
			.getAvailableModels());
		for (final String model : anthropic.getAvailableModels()) {
			assertEquals(model, LLMProvider.VisionSupport.SUPPORTED, anthropic
				.getVisionSupport(model));
		}
		assertEquals(LLMProvider.VisionSupport.UNKNOWN, anthropic
			.getVisionSupport("future-model"));
	}

	@Test
	public void testOllamaCapabilitiesParser() {
		final Optional<Set<String>> capabilities = OllamaProcessManager
			.parseModelCapabilities("{\"capabilities\":[\"completion\",\"vision\"]}");
		assertTrue(capabilities.isPresent());
		assertTrue(capabilities.get().contains("vision"));
		assertEquals(Optional.empty(), OllamaProcessManager.parseModelCapabilities(
			"{\"model\":\"text-only\"}"));
	}

	@Test
	public void testOllamaPullProgressParser() {
		final OllamaProcessManager.PullProgress manifest = OllamaProcessManager
			.parsePullProgress("{\"status\":\"pulling manifest\"}").orElseThrow();
		assertEquals("pulling manifest", manifest.status());
		assertEquals(0, manifest.total());

		final OllamaProcessManager.PullProgress download = OllamaProcessManager
			.parsePullProgress("{\"status\":\"pulling digest\",\"total\":1000," +
				"\"completed\":250}").orElseThrow();
		assertEquals(1000, download.total());
		assertEquals(250, download.completed());

		final OllamaProcessManager.PullProgress error = OllamaProcessManager
			.parsePullProgress("{\"error\":\"model not found\"}").orElseThrow();
		assertEquals("model not found", error.error());
		assertEquals(Optional.empty(), OllamaProcessManager.parsePullProgress(
			"not-json"));
	}

	@Test
	public void testOllamaModelMemoryParser() {
		final String response = "{\"models\":[{" +
			"\"name\":\"llama3:latest\",\"size\":1000,\"size_vram\":750" +
			"}]}";
		final Optional<OllamaProcessManager.ModelMemoryUsage> usage =
			OllamaProcessManager.parseModelMemoryUsage(response, "llama3:latest");

		assertTrue(usage.isPresent());
		assertEquals(1000, usage.get().modelSizeBytes());
		assertEquals(750, usage.get().vramSizeBytes());
		assertEquals(Optional.empty(), OllamaProcessManager.parseModelMemoryUsage(
			response, "missing-model"));
	}

	@Test
	public void testOllamaTokenEstimatorSupportsImageContent() {
		final UserMessage textOnlyMessage = UserMessage.builder().addContent(
			new TextContent("Describe this image")).build();
		final UserMessage message = UserMessage.builder().addContent(new TextContent(
			"Describe this image")).addContent(ImageContent.from("AQID",
				"image/png")).build();

		final int tokenCount = new AbstractOllamaProvider.OllamaTokenCountEstimator()
			.estimateTokenCountInMessage(message);
		final int textOnlyTokenCount = new AbstractOllamaProvider.OllamaTokenCountEstimator()
			.estimateTokenCountInMessage(textOnlyMessage);

		assertTrue(tokenCount > textOnlyTokenCount);

		final ToolExecutionResultMessage toolResult = ToolExecutionResultMessage
			.builder().id("result-1").toolName("fiji_image_view").contents(List.of(
				new TextContent("image rendered"), ImageContent.from("AQID",
					"image/png"))).build();
		final int toolResultTokenCount = new AbstractOllamaProvider
			.OllamaTokenCountEstimator().estimateTokenCountInMessage(toolResult);
		assertTrue(toolResultTokenCount > 0);
	}
}
