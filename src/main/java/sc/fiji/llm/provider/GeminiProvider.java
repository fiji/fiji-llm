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

import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.scijava.plugin.Plugin;

import com.google.gson.JsonObject;

import dev.langchain4j.memory.chat.TokenWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel;
import dev.langchain4j.model.googleai.GoogleAiGeminiStreamingChatModel;
import dev.langchain4j.model.googleai.GoogleAiGeminiTokenCountEstimator;

/**
 * LLM provider plugin for Google AI (Gemini).
 */
@Plugin(type = LLMProvider.class, name = "Gemini", priority = ProviderPriority.GEMINI)
public class GeminiProvider extends AbstractHostedProvider {

	private static final Pattern HTML_TABLE = Pattern.compile(
		"<table\\b[^>]*>.*?</table>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
	private static final Pattern HEADING = Pattern.compile(
		"(?im)^\\s*#{1,6}\\s+([^\\r\\n]+)|<h[1-6]\\b[^>]*>(.*?)</h[1-6]>",
		Pattern.DOTALL);
	private static final Pattern SUMMARY_BADGE = Pattern.compile(
		"\\[[^\\]]+\\]\\([^)]*/docs/models/([^)/?#]+)\\)\\s*[\\u2014\\u2013-]\\s*" +
			"([^\\u2014\\u2013\\r\\n]+?)\\s*[\\u2014\\u2013-]");
	private static final Pattern MODEL_DOC_LINK = Pattern.compile(
		"\\(/docs/models/([^)/?#\\s]+)\\)");
	private static final Pattern BACKTICK_CODE = Pattern.compile("`([^`]+)`");
	private static final Pattern EXPLICIT_LIFECYCLE = Pattern.compile(
		"(?im)^\\s*\\*\\s*(stable|preview|experimental)\\s*:\\s*`([^`]+)`\\s*$");
	private static final Pattern SHUT_DOWN = Pattern.compile("shut down",
		Pattern.CASE_INSENSITIVE);

	private static final int MAX_INPUT_TOKENS = 1_048_576;
	private static final int MEMORY_CONTEXT_PERCENTAGE = 75;

	public GeminiProvider() {
		super(new HostedModel("gemini-3.5-flash-lite", "gemini-3.5-flash-lite", 0.30,
			2.50), new HostedModel("gemini-3.1-flash-lite", "gemini-3.1-flash-lite",
			0.25, 1.50), new HostedModel("gemini-3.6-flash", "gemini-3.6-flash", 0.75,
			3.75), new HostedModel("gemini-3.8-flash", "gemini-3.8-flash", 0.75,
			3.75), new HostedModel("gemini-4-hydrogen", "gemini-4-hydrogen", 1.50,
			7.50), new HostedModel("gemini-4-neon", "gemini-4-neon", 3.00, 15.00),
			new HostedModel("gemini-4-carbon", "gemini-4-carbon", 4.00, 20.00));
	}

	@Override
	public String getName() {
		return "Gemini";
	}

	@Override
	public String getDescription() {
		return "Gemini models by Google";
	}

	@Override
	public String getModelsDocumentationUrl() {
		return "https://aistudio.google.com/docs/models";
	}

	@Override
	public JsonObject getModelsDocumentationFacts(final String source)
		throws IOException
	{
		final Map<String, String> summaryLifecycles = extractSummaryLifecycles(source);
		final Map<String, String> modelLifecycles = parseTables(source,
			summaryLifecycles);
		if (modelLifecycles.isEmpty()) throw new IOException(
			"Gemini model facts not found");
		final JsonObject models = new JsonObject();
		for (final Map.Entry<String, String> entry : modelLifecycles.entrySet()) {
			final JsonObject model = new JsonObject();
			model.addProperty("lifecycle", entry.getValue());
			models.add(entry.getKey(), model);
		}
		final JsonObject facts = new JsonObject();
		facts.add("models", models);
		return facts;
	}

	Map<String, URI> modelDocumentationUrlsForUnknownLifecycles(
		final String source, final JsonObject facts)
	{
		final Map<String, URI> modelDocumentationUrls = new TreeMap<>();
		final JsonObject models = facts.getAsJsonObject("models");
		if (models == null) return modelDocumentationUrls;

		final Matcher links = MODEL_DOC_LINK.matcher(source);
		while (links.find()) {
			final String modelId = links.group(1);
			if (!getAvailableModels().contains(modelId)) continue;
			final JsonObject model = models.getAsJsonObject(modelId);
			if (model == null || !model.has("lifecycle") || !"unknown".equals(model
				.get("lifecycle").getAsString())) continue;
			modelDocumentationUrls.put(modelId, URI.create(getModelsDocumentationUrl())
				.resolve("/docs/models/" + modelId));
		}
		return modelDocumentationUrls;
	}

	void updateModelLifecycle(final JsonObject facts, final String modelId,
		final String modelDocumentation)
	{
		final JsonObject models = facts.getAsJsonObject("models");
		if (models == null || !models.has(modelId)) return;

		final Matcher lifecycle = EXPLICIT_LIFECYCLE.matcher(modelDocumentation);
		while (lifecycle.find()) {
			if (!modelId.equals(lifecycle.group(2))) continue;
			models.getAsJsonObject(modelId).addProperty("lifecycle", lifecycle.group(1)
				.toLowerCase(Locale.ROOT));
			return;
		}
	}

	private static Map<String, String> extractSummaryLifecycles(
		final String source)
	{
		final Map<String, String> summaryLifecycles = new TreeMap<>();
		final Matcher badges = SUMMARY_BADGE.matcher(source);
		while (badges.find()) {
			final String lifecycle = lifecycleFromHeading(badges.group(2), "unknown");
			if (!"unknown".equals(lifecycle)) summaryLifecycles.put(badges.group(1),
				lifecycle);
		}
		return summaryLifecycles;
	}

	private static Map<String, String> parseTables(final String source,
		final Map<String, String> summaryLifecycles)
	{
		final Map<String, String> modelLifecycles = new TreeMap<>();
		final Matcher tables = HTML_TABLE.matcher(source);
		while (tables.find()) {
			final Element table = Jsoup.parseBodyFragment(tables.group())
				.selectFirst("table");
			if (table == null) continue;
			final Elements rows = table.select("tr");
			if (rows.isEmpty()) continue;
			final int endpointColumn = findEndpointColumn(rows.first());
			if (endpointColumn < 0) continue;

			final String sectionLifecycle = lifecycleBefore(source, tables.start());
			for (int i = 1; i < rows.size(); i++) {
				final Element row = rows.get(i);
				final Elements cells = row.select("th, td");
				if (cells.size() <= endpointColumn) continue;
				final String rowText = row.text();
				for (final String modelId : extractModelIds(cells.get(endpointColumn)
					.text()))
				{
					final String lifecycle;
					if (SHUT_DOWN.matcher(rowText).find()) lifecycle = "shut-down";
					else if ("previous".equals(sectionLifecycle)) lifecycle = "previous";
					else lifecycle = summaryLifecycles.getOrDefault(modelId,
						sectionLifecycle);
					modelLifecycles.put(modelId, lifecycle);
				}
			}
		}
		return modelLifecycles;
	}

	private static int findEndpointColumn(final Element headerRow) {
		final Elements cells = headerRow.select("th, td");
		for (int i = 0; i < cells.size(); i++) {
			if ("endpoint".equalsIgnoreCase(cells.get(i).text().trim())) return i;
		}
		return -1;
	}

	private static List<String> extractModelIds(final String cellText) {
		final List<String> modelIds = new ArrayList<>();
		final Matcher codes = BACKTICK_CODE.matcher(cellText);
		while (codes.find()) {
			final String modelId = codes.group(1).trim();
			if (!modelId.isBlank() && modelId.contains("-")) modelIds.add(modelId);
		}
		if (!modelIds.isEmpty()) return modelIds;
		final String trimmed = cellText.trim();
		if (!trimmed.isBlank() && trimmed.contains("-")) modelIds.add(trimmed);
		return modelIds;
	}

	private static String lifecycleBefore(final String source, final int position) {
		final Matcher headings = HEADING.matcher(source.substring(0, position));
		String lifecycle = "unknown";
		while (headings.find()) {
			final String text = headings.group(1) != null ? headings.group(1) :
				Jsoup.parseBodyFragment(headings.group(2)).text();
			lifecycle = lifecycleFromHeading(text, lifecycle);
		}
		return lifecycle;
	}

	private static String lifecycleFromHeading(final String heading,
		final String current)
	{
		final String normalized = heading.toLowerCase(Locale.ROOT);
		if (normalized.contains("stable")) return "stable";
		if (normalized.contains("preview")) return "preview";
		if (normalized.contains("experimental")) return "experimental";
		if (normalized.contains("previous") || normalized.contains("deprecated"))
			return "previous";
		return current;
	}

	@Override
	public LocalDate getModelsDocumentationLastModified() {
		return LocalDate.of(2026, 12, 21);
	}

	@Override
	public String getApiKeyUrl() {
		return "https://aistudio.google.com/api-keys";
	}

	@Override
	public TokenWindowChatMemory createTokenChatMemory(String modelName) {
		return TokenWindowChatMemory.withMaxTokens(getMemoryTokenLimit(),
			GoogleAiGeminiTokenCountEstimator.builder().apiKey(apiKey()).modelName(
				modelName).build());
	}

	static int getMemoryTokenLimit() {
		return MAX_INPUT_TOKENS * MEMORY_CONTEXT_PERCENTAGE / 100;
	}

	@Override
	public ChatModel createChatModel(final String modelName) {
		return GoogleAiGeminiChatModel.builder().apiKey(apiKey()).modelName(
			modelName).timeout(DEFAULT_TIMEOUT).maxRetries(DEFAULT_MAX_RETRIES)
			.returnThinking(true).sendThinking(true)
			.listeners(listeners()).build();
	}

	@Override
	public StreamingChatModel createStreamingChatModel(final String modelName) {
		return GoogleAiGeminiStreamingChatModel.builder().apiKey(apiKey())
			.modelName(modelName).timeout(DEFAULT_TIMEOUT).returnThinking(true)
			.sendThinking(true).listeners(listeners()).build();
	}
}
