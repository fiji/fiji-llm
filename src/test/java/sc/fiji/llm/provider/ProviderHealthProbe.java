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
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.scijava.Context;
import org.scijava.prefs.PrefService;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import sc.fiji.llm.auth.APIKeyService;

public final class ProviderHealthProbe {

	private static final String OUTPUT_PROPERTY = "provider.url.check.output";
	private static final String PREVIOUS_STATE_PROPERTY =
		"provider.url.check.previous-state";
	private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
		.connectTimeout(REQUEST_TIMEOUT).followRedirects(HttpClient.Redirect.NORMAL)
		.build();

	private ProviderHealthProbe() {}

	public static void main(final String[] args) throws Exception {
		final Path output = Path.of(requiredProperty(OUTPUT_PROPERTY));
		final Path previous = Path.of(requiredProperty(PREVIOUS_STATE_PROPERTY));
		final JsonObject previousState = readState(previous);
		final JsonObject currentState = new JsonObject();
		final List<String> failures = new ArrayList<>();
		try (Context context = new Context(ProviderService.class, APIKeyService.class,
			PrefService.class)) {
			final ProviderService providerService = context.getService(
				ProviderService.class);
			for (final LLMProvider provider : providerService.getInstances()) {
				if (!provider.requiresApiKey()) continue;

				final JsonObject providerState = new JsonObject();
				final JsonObject previousProviderState = previousState.has(provider
					.getName()) ? previousState.getAsJsonObject(provider.getName()) : null;
				final LocalDate lastAcceptedDate = lastAcceptedDocumentationDate(
					previousProviderState);
				final boolean establishBaseline = shouldEstablishDocumentationBaseline(provider,
					lastAcceptedDate);
				checkUrl(provider, "models_documentation", provider
					.getModelsDocumentationUrl(), providerState, previousProviderState,
					establishBaseline, failures);
				checkUrl(provider, "api_key", provider.getApiKeyUrl(), providerState,
				previousProviderState, false, failures);
				final boolean baselineEstablished = isTrue(providerState,
					"models_documentation", "baseline_established");
				final LocalDate acceptedDate = acceptedDocumentationDate(provider,
					lastAcceptedDate, baselineEstablished);
				if (acceptedDate != null) providerState.addProperty(
					"models_documentation_last_modified", acceptedDate.toString());
				carryForwardModelReview(provider, providerState, previousProviderState,
					failures);
				providerState.addProperty("health", healthStatus(providerState));
				currentState.add(provider.getName(), providerState);
			}
		}

		currentState.addProperty("checked_at", Instant.now().toString());
		currentState.addProperty("status", overallStatus(currentState));
		final JsonArray failureDetails = new JsonArray();
		failures.forEach(failureDetails::add);
		currentState.add("failures", failureDetails);
		writeState(output, currentState);
		if (!failures.isEmpty()) {
			System.err.println("Provider health findings:");
			failures.forEach(System.err::println);
		}
	}

	private static String requiredProperty(final String name) {
		final String value = System.getProperty(name);
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("Missing system property: " + name);
		}
		return value;
	}

	private static LocalDate lastAcceptedDocumentationDate(
		final JsonObject previousProviderState)
	{
		if (previousProviderState == null || !previousProviderState.has(
			"models_documentation_last_modified")) return null;
		return LocalDate.parse(previousProviderState.get(
			"models_documentation_last_modified").getAsString());
	}

	static LocalDate acceptedDocumentationDate(final LLMProvider provider,
		final LocalDate lastAcceptedDate, final boolean baselineEstablished)
	{
		return baselineEstablished ? provider.getModelsDocumentationLastModified() :
			lastAcceptedDate;
	}

	private static void carryForwardModelReview(final LLMProvider provider,
		final JsonObject currentProviderState,
		final JsonObject previousProviderState, final List<String> failures)
	{
		if (isTrue(currentProviderState, "models_documentation",
			"baseline_established")) return;
		if (previousProviderState == null) return;

		final JsonObject previousModels = previousProviderState.has(
			"models_documentation") ? previousProviderState.getAsJsonObject(
				"models_documentation") : null;
		if (previousModels == null || !previousModels.has("models_review_required") ||
			!previousModels.get("models_review_required").getAsBoolean()) return;

		final JsonObject currentModels = currentProviderState.getAsJsonObject(
			"models_documentation");
		if (currentModels.has("models_review_required")) return;
		currentModels.addProperty("models_review_required", true);
		if (previousModels.has("changes")) currentModels.add("changes", previousModels.get(
			"changes"));
		final String changes = previousModels.has("changes") ? previousModels.get(
			"changes").toString() : "No structured change details were recorded.";
		failures.add(provider.getName() + " models documentation still requires review:\n" +
			changes + "\nReview the extracted facts and update " +
			"getModelsDocumentationLastModified()");
	}

	private static void checkUrl(final LLMProvider provider, final String name,
		final String url, final JsonObject currentProviderState,
		final JsonObject previousProviderState, final boolean establishBaseline,
		final List<String> failures)
	{
		final JsonObject current = new JsonObject();
		current.addProperty("url", url == null ? "" : url);
		if (url == null || url.isBlank()) {
			current.addProperty("status", "not_applicable");
			currentProviderState.add(name, current);
			return;
		}

		try {
			final HttpResponse<Void> response = request(URI.create(url));
			final int status = response.statusCode();
			current.addProperty("status", status);
			current.addProperty("final_url", response.uri().toString());
			response.headers().firstValue("Last-Modified").ifPresent(value -> current
				.addProperty("last_modified", value));
			if ("models_documentation".equals(name) && !isBrokenStatus(status)) {
				checkModelsDocumentationContent(provider, response.uri(), current,
					establishBaseline, failures);
			}
			if (isBrokenStatus(status)) failures.add(provider.getName() + " " + name +
				" returned HTTP " + status + " for " + url);
		}
		catch (final Exception e) {
			current.addProperty("error", e.toString());
			failures.add(provider.getName() + " " + name + " failed for " + url +
				": " + e.getMessage());
		}

		compareWithPrevious(provider, name, current, previousProviderState,
			failures);
		currentProviderState.add(name, current);
	}

	private static void checkModelsDocumentationContent(final LLMProvider provider,
		final URI uri,
		final JsonObject current, final boolean establishBaseline,
		final List<String> failures)
	{
		try {
			final HttpRequest request = HttpRequest.newBuilder(uri).timeout(
				REQUEST_TIMEOUT).GET().build();
			final HttpResponse<String> response = HTTP_CLIENT.send(request,
				HttpResponse.BodyHandlers.ofString());
			if (isBrokenStatus(response.statusCode())) {
				throw new IOException("GET returned HTTP " + response.statusCode());
			}

			final JsonObject facts = provider.getModelsDocumentationFacts(response.body());
			if (provider instanceof GeminiProvider gemini) enrichGeminiModelLifecycles(
				gemini, response.body(), facts);
			current.add("facts", facts);
			if (establishBaseline) {
				current.add("baseline_facts", facts);
				current.addProperty("baseline_established", true);
			}
		}
		catch (final IOException | InterruptedException e) {
			if (e instanceof InterruptedException) Thread.currentThread().interrupt();
			current.addProperty("content_error", e.toString());
			failures.add(provider.getName() +
				" models documentation content check failed: " + e.getMessage());
		}
	}

	private static void enrichGeminiModelLifecycles(
		final GeminiProvider provider, final String modelCatalog, final JsonObject facts)
		throws IOException, InterruptedException
	{
		for (final Map.Entry<String, URI> entry : provider
			.modelDocumentationUrlsForUnknownLifecycles(modelCatalog, facts).entrySet())
		{
			final HttpRequest request = HttpRequest.newBuilder(entry.getValue()).timeout(
				REQUEST_TIMEOUT).GET().build();
			final HttpResponse<String> response = HTTP_CLIENT.send(request,
				HttpResponse.BodyHandlers.ofString());
			if (isBrokenStatus(response.statusCode())) throw new IOException(
				"GET returned HTTP " + response.statusCode() + " for " + entry.getValue());
			provider.updateModelLifecycle(facts, entry.getKey(), response.body());
		}
	}

	private static HttpResponse<Void> request(final URI uri) throws IOException,
		InterruptedException
	{
		final HttpResponse<Void> headResponse = send(uri, "HEAD");
		if (headResponse.statusCode() != 405 && headResponse.statusCode() != 501)
			return headResponse;
		return send(uri, "GET");
	}

	private static HttpResponse<Void> send(final URI uri, final String method)
		throws IOException, InterruptedException
	{
		final HttpRequest request = HttpRequest.newBuilder(uri).timeout(
			REQUEST_TIMEOUT).method(method, HttpRequest.BodyPublishers.noBody()).build();
		return HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.discarding());
	}

	private static boolean isBrokenStatus(final int status) {
		return status == 400 || status == 404 || status == 408 || status == 410 ||
			status >= 500;
	}

	static void compareWithPrevious(final LLMProvider provider,
		final String name, final JsonObject current,
		final JsonObject previousProviderState, final List<String> failures)
	{
		if (!"models_documentation".equals(name) || previousProviderState == null ||
			!previousProviderState.has(name) || current.has("baseline_established")) return;
		final JsonObject previous = previousProviderState.getAsJsonObject(name);
		if (!current.has("facts")) return;
		if (!previous.has("baseline_facts")) {
			current.addProperty("changed_since_previous", true);
			current.addProperty("models_review_required", true);
			current.addProperty("structured_baseline_required", true);
			failures.add(provider.getName() + " models documentation has no structured " +
				"accepted baseline to compare. Current " +
				"extracted facts:\n" + current.get("facts") +
				"\nReview them and update getModelsDocumentationLastModified()");
			return;
		}

		current.add("baseline_facts", previous.get("baseline_facts"));
		final List<String> differences = new ArrayList<>();
		appendDifferences("", previous.get("baseline_facts"), current.get("facts"),
			differences);
		if (differences.isEmpty()) return;
		final JsonArray changes = new JsonArray();
		for (final String difference : differences) changes.add(difference);
		current.add("changes", changes);
		current.addProperty("changed_since_previous", true);
		current.addProperty("models_review_required", true);
		final StringBuilder failure = new StringBuilder(provider.getName())
			.append(" models documentation changed:");
		for (final String difference : differences) failure.append("\n- ").append(
			difference);
		failure.append("\nReview the extracted facts and update ")
			.append("getModelsDocumentationLastModified()");
		failures.add(failure.toString());
	}

	private static void appendDifferences(final String path,
		final JsonElement previous, final JsonElement current,
		final List<String> differences)
	{
		if (previous == null) {
			differences.add(path + " added: " + current);
			return;
		}
		if (current == null) {
			differences.add(path + " removed: " + previous);
			return;
		}
		if (previous.isJsonObject() && current.isJsonObject()) {
			final java.util.Set<String> members = new java.util.TreeSet<>();
			members.addAll(previous.getAsJsonObject().keySet());
			members.addAll(current.getAsJsonObject().keySet());
			for (final String member : members) {
				final String memberPath = path.isEmpty() ? member : path + "." + member;
				appendDifferences(memberPath, previous.getAsJsonObject().get(member),
					current.getAsJsonObject().get(member), differences);
			}
			return;
		}
		if (previous.isJsonArray() && current.isJsonArray()) {
			final JsonArray previousArray = previous.getAsJsonArray();
			final JsonArray currentArray = current.getAsJsonArray();
			final int commonSize = Math.min(previousArray.size(), currentArray.size());
			for (int i = 0; i < commonSize; i++) appendDifferences(path + "[" + i + "]",
				previousArray.get(i), currentArray.get(i), differences);
			for (int i = commonSize; i < previousArray.size(); i++) differences.add(
				path + "[" + i + "] removed: " + previousArray.get(i));
			for (int i = commonSize; i < currentArray.size(); i++) differences.add(
				path + "[" + i + "] added: " + currentArray.get(i));
			return;
		}
		if (!previous.equals(current)) differences.add(path + " changed from " + previous +
			" to " + current);
	}

	static boolean shouldEstablishDocumentationBaseline(final LLMProvider provider,
		final LocalDate lastAcceptedDate)
	{
		return lastAcceptedDate == null || !lastAcceptedDate.equals(provider
			.getModelsDocumentationLastModified());
	}

	private static String healthStatus(final JsonObject providerState) {
		for (final String name : List.of("models_documentation", "api_key")) {
			final JsonObject check = providerState.getAsJsonObject(name);
			if (check.has("error") || check.has("content_error")) return "unhealthy";
			if (check.has("status") && check.get("status").isJsonPrimitive() &&
				check.get("status").getAsJsonPrimitive().isNumber() && isBrokenStatus(
					check.get("status").getAsInt())) return "unhealthy";
		}
		if (isTrue(providerState, "models_documentation", "models_review_required") ||
			isTrue(providerState, "models_documentation", "changed_since_previous"))
			return "review_required";
		return "healthy";
	}

	private static boolean isTrue(final JsonObject providerState, final String checkName,
		final String field)
	{
		final JsonObject check = providerState.getAsJsonObject(checkName);
		return check.has(field) && check.get(field).getAsBoolean();
	}

	private static String overallStatus(final JsonObject currentState) {
		boolean hasProvider = false;
		boolean requiresReview = false;
		for (final Map.Entry<String, JsonElement> entry : currentState.entrySet()) {
			if (!entry.getValue().isJsonObject() || !entry.getValue().getAsJsonObject()
			.has("health")) continue;
			hasProvider = true;
			final String status = entry.getValue().getAsJsonObject().get("health")
				.getAsString();
			if ("unhealthy".equals(status)) return "unhealthy";
			if ("review_required".equals(status)) requiresReview = true;
		}
		if (!hasProvider) return "unknown";
		return requiresReview ? "review_required" : "healthy";
	}

	private static JsonObject readState(final Path path) throws IOException {
		if (!Files.isRegularFile(path)) return new JsonObject();
		return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
	}

	private static void writeState(final Path path, final JsonObject state)
		throws IOException
	{
		final Path parent = path.getParent();
		if (parent != null) Files.createDirectories(parent);
		Files.writeString(path, GSON.toJson(state));
	}
}
