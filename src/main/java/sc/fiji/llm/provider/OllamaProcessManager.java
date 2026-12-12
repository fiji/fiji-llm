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

import java.awt.HeadlessException;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.scijava.task.TaskService;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import sc.fiji.llm.ui.TaskProgressFrame;

/**
 * Utility class for managing the Ollama server process and local HTTP API.
 * Uses subprocess calls only for server lifecycle and model listing operations.
 */
public class OllamaProcessManager {

	public static final String LOCAL_SERVER_URL = "http://localhost:11434";
	private static final String OLLAMA_COMMAND = "ollama";
	private static final URI OLLAMA_SERVER_URI = URI.create(
		LOCAL_SERVER_URL);
	private static final URI OLLAMA_GENERATE_URI = URI.create(
		LOCAL_SERVER_URL + "/api/generate");
	private static final URI OLLAMA_RUNNING_MODELS_URI = URI.create(
		LOCAL_SERVER_URL + "/api/ps");
	private static final URI OLLAMA_SHOW_URI = URI.create(LOCAL_SERVER_URL +
		"/api/show");
	private static final URI OLLAMA_PULL_URI = URI.create(LOCAL_SERVER_URL +
		"/api/pull");
	private static final Duration SERVER_TIMEOUT = Duration.ofSeconds(2);
	private static final Duration MODEL_PREPARATION_TIMEOUT = Duration.ofMinutes(10);
	private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
		.connectTimeout(SERVER_TIMEOUT).build();

	public record ModelMemoryUsage(long modelSizeBytes, long vramSizeBytes) {}

	record PullProgress(String status, long total, long completed, String error) {}

	record StringResponse(int statusCode, String body) {}

	record StreamResponse(int statusCode, InputStream body) {}

	interface HttpTransport {

		StringResponse sendString(HttpRequest request) throws IOException,
			InterruptedException;

		StreamResponse sendStream(HttpRequest request) throws IOException,
			InterruptedException;
	}

	@FunctionalInterface
	interface ProcessLauncher {

		Process start(List<String> command, boolean discardOutput)
			throws IOException;
	}

	private static final HttpTransport DEFAULT_HTTP_TRANSPORT =
		new HttpTransport()
		{

			@Override
			public StringResponse sendString(final HttpRequest request)
				throws IOException, InterruptedException
			{
				final HttpResponse<String> response = HTTP_CLIENT.send(request,
					HttpResponse.BodyHandlers.ofString());
				return new StringResponse(response.statusCode(), response.body());
			}

			@Override
			public StreamResponse sendStream(final HttpRequest request)
				throws IOException, InterruptedException
			{
				final HttpResponse<InputStream> response = HTTP_CLIENT.send(request,
					HttpResponse.BodyHandlers.ofInputStream());
				return new StreamResponse(response.statusCode(), response.body());
			}
		};

	private final HttpTransport httpTransport;
	private final ProcessLauncher processLauncher;
	private Process ollamaProcess;
	private List<String> cachedInstalledModels;

	public OllamaProcessManager() {
		this(DEFAULT_HTTP_TRANSPORT, null);
	}

	OllamaProcessManager(final HttpTransport httpTransport,
		final ProcessLauncher processLauncher)
	{
		this.httpTransport = httpTransport == null ? DEFAULT_HTTP_TRANSPORT
			: httpTransport;
		this.processLauncher = processLauncher;
	}

	/**
	 * Checks if the Ollama server is running by querying its local HTTP endpoint.
	 * This does not depend on the ollama executable being present in Fiji's PATH.
	 *
	 * @return true if the server is running and reachable, false otherwise
	 */
	public boolean isServerRunning() {
		try {
			HttpRequest request = HttpRequest.newBuilder(OLLAMA_SERVER_URI)
				.timeout(SERVER_TIMEOUT).GET().build();
			StringResponse response = httpTransport.sendString(request);
			return response.statusCode() == 200;
		}
		catch (IOException e) {
			return false;
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	/**
	 * Checks whether a model is currently loaded in Ollama memory.
	 *
	 * @param modelName the name of the model to check
	 * @return true if Ollama reports the model as loaded
	 */
	public boolean isModelPrepared(final String modelName) {
		if (modelName == null || modelName.isBlank()) {
			return false;
		}

		return getRunningModelsResponse().flatMap(response -> findRunningModel(
			response, modelName)).isPresent();
	}

	/**
	 * Gets the amount of a running model that Ollama reports as loaded in VRAM.
	 *
	 * @param modelName the model name to check
	 * @return the model and VRAM sizes, or empty when the status is unavailable or
	 *         the model does not report usable size information
	 */
	public Optional<ModelMemoryUsage> getModelMemoryUsage(final String modelName) {
		if (modelName == null || modelName.isBlank()) return Optional.empty();

		return getRunningModelsResponse().flatMap(response ->
			parseModelMemoryUsage(response, modelName));
	}

	private Optional<String> getRunningModelsResponse() {
		try {
			final HttpRequest request = HttpRequest.newBuilder(
				OLLAMA_RUNNING_MODELS_URI).timeout(SERVER_TIMEOUT).GET().build();
			final StringResponse response = httpTransport.sendString(request);
			if (response.statusCode() != 200) return Optional.empty();
			return Optional.ofNullable(response.body());
		}
		catch (IOException e) {
			return Optional.empty();
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return Optional.empty();
		}
	}

	static Optional<JsonObject> findRunningModel(final String responseBody,
		final String modelName)
	{
		try {
			final JsonObject response = JsonParser.parseString(responseBody)
				.getAsJsonObject();
			if (!response.has("models") || !response.get("models").isJsonArray()) {
				return Optional.empty();
			}

			for (final var model : response.getAsJsonArray("models")) {
				if (!model.isJsonObject()) continue;
				final JsonObject modelObject = model.getAsJsonObject();
				if (modelObject.has("name") && modelName.equals(modelObject.get("name")
					.getAsString()))
				{
					return Optional.of(modelObject);
				}
				if (modelObject.has("model") && modelName.equals(modelObject.get("model")
					.getAsString()))
				{
					return Optional.of(modelObject);
				}
			}
		}
		catch (RuntimeException e) {
			// Treat an unavailable or malformed status response as not prepared.
		}
		return Optional.empty();
	}

	static Optional<ModelMemoryUsage> parseModelMemoryUsage(
		final String responseBody, final String modelName)
	{
		final Optional<JsonObject> model = findRunningModel(responseBody, modelName);
		if (model.isEmpty()) return Optional.empty();

		try {
			final long modelSizeBytes = model.get().get("size").getAsLong();
			final long vramSizeBytes = model.get().get("size_vram").getAsLong();
			if (modelSizeBytes <= 0 || vramSizeBytes < 0) return Optional.empty();
			return Optional.of(new ModelMemoryUsage(modelSizeBytes, vramSizeBytes));
		}
		catch (RuntimeException e) {
			return Optional.empty();
		}
	}

	/**
	 * Gets the capabilities reported by Ollama for a model.
	 *
	 * @param modelName the model name
	 * @return the reported capabilities, or empty when the server response cannot
	 *         be obtained or does not contain a capabilities array
	 */
	public Optional<Set<String>> getModelCapabilities(final String modelName) {
		if (modelName == null || modelName.isBlank()) return Optional.empty();

		try {
			final JsonObject requestBody = new JsonObject();
			requestBody.addProperty("model", modelName);
			final HttpRequest request = HttpRequest.newBuilder(OLLAMA_SHOW_URI)
				.timeout(SERVER_TIMEOUT).header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(requestBody.toString())).build();
			final StringResponse response = httpTransport.sendString(request);
			if (response.statusCode() != 200) return Optional.empty();
			return parseModelCapabilities(response.body());
		}
		catch (IOException e) {
			return Optional.empty();
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return Optional.empty();
		}
		catch (RuntimeException e) {
			return Optional.empty();
		}
	}

	static Optional<Set<String>> parseModelCapabilities(final String responseBody) {
		try {
			final JsonObject response = JsonParser.parseString(responseBody)
				.getAsJsonObject();
			if (!response.has("capabilities") || !response.get("capabilities")
				.isJsonArray()) return Optional.empty();

			final Set<String> capabilities = new HashSet<>();
			for (final var capability : response.getAsJsonArray("capabilities")) {
				if (capability.isJsonPrimitive()) capabilities.add(capability.getAsString());
			}
			return Optional.of(Collections.unmodifiableSet(capabilities));
		}
		catch (RuntimeException e) {
			return Optional.empty();
		}
	}

	/**
	 * Loads a model into Ollama's memory by making a non-streaming generation
	 * request with an empty prompt.
	 *
	 * @param modelName the name of the model to prepare
	 * @param contextSize the context size to request while loading the model
	 * @throws IOException if the server cannot be reached or rejects the request
	 * @throws InterruptedException if the request is interrupted
	 */
	public void prepareModel(final String modelName, final int contextSize) throws IOException,
		InterruptedException
	{
		if (!isServerRunning() && !startServer()) {
			throw new IOException("Ollama server is not running");
		}

		final JsonObject requestBody = createPreparationRequestBody(modelName,
			contextSize);

		final HttpRequest request = HttpRequest.newBuilder(OLLAMA_GENERATE_URI)
			.timeout(MODEL_PREPARATION_TIMEOUT)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(requestBody.toString()))
			.build();
		final StringResponse response = httpTransport.sendString(request);

		if (response.statusCode() < 200 || response.statusCode() >= 300) {
			String responseBody = response.body() == null ? "" : response.body();
			if (responseBody.length() > 500) {
				responseBody = responseBody.substring(0, 500) + "...";
			}
			throw new IOException("Ollama failed to prepare model '" + modelName +
				"' (HTTP " + response.statusCode() + "): " + responseBody);
		}
	}

	static JsonObject createPreparationRequestBody(final String modelName,
		final int contextSize)
	{
		final JsonObject requestBody = new JsonObject();
		requestBody.addProperty("model", modelName);
		requestBody.addProperty("prompt", "");
		requestBody.addProperty("stream", false);
		final JsonObject options = new JsonObject();
		options.addProperty("num_ctx", contextSize);
		requestBody.add("options", options);
		return requestBody;
	}

	/**
	 * Attempts to start the Ollama server using the ollama serve command.
	 *
	 * @return true if the server was started successfully, false otherwise
	 */
	public boolean startServer() {
		try {
			ollamaProcess = startOllamaProcess(true, "serve");
			return waitForServerReady(ollamaProcess, this::isServerRunning, 10, 1000);
		}
		catch (Exception e) {
			// Ollama may not be installed and that's OK
		}
		return false;
	}

	static boolean waitForServerReady(final Process process,
		final BooleanSupplier serverRunning, final int maxAttempts,
		final long pollIntervalMs) throws InterruptedException
	{
		for (int i = 0; i < maxAttempts; i++) {
			if (serverRunning.getAsBoolean()) {
				return true;
			}
			if (process.waitFor(pollIntervalMs, TimeUnit.MILLISECONDS)) {
				return serverRunning.getAsBoolean();
			}
		}
		return false;
	}

	/**
	 * Gets the list of installed models from the local Ollama server.
	 * Results are cached until a new model is pulled.
	 *
	 * @return list of installed model names, or empty list if server is not running
	 */
	public List<String> getInstalledModels() {
		// Return cached if available and server is still running
		if (cachedInstalledModels != null && isServerRunning()) {
			return cachedInstalledModels;
		}

		// Clear cache and return empty if server isn't running
		if (!isServerRunning()) {
			cachedInstalledModels = null;
			return Collections.emptyList();
		}

		try {
			Process process = startOllamaProcess(false, "list");

			// Parse output: skip header, read model names from first column
			List<String> models = new ArrayList<>();
			try (BufferedReader reader = new BufferedReader(
				new InputStreamReader(process.getInputStream())))
			{
				String line;
				boolean firstLine = true;
				while ((line = reader.readLine()) != null) {
					if (firstLine) {
						firstLine = false; // Skip header
						continue;
					}
					String[] parts = line.split("\\s+");
					if (parts.length > 0 && !parts[0].isEmpty()) {
						models.add(parts[0]);
					}
				}
			}

			int exitCode = process.waitFor();
			if (exitCode == 0) {
				cachedInstalledModels = Collections.unmodifiableList(models);
				return cachedInstalledModels;
			}
		}
		catch (Exception e) {
			// Failed to list models
		}

		return Collections.emptyList();
	}

	/**
	 * Pulls (downloads) a model from the Ollama registry using the task service
	 * to report progress and allow cancellation.
	 *
	 * @param modelName the name of the model to pull
	 * @param taskService the task service for progress reporting and cancellation
	 * @throws Exception if the pull operation fails or is cancelled
	 */
	public void pullModel(String modelName, TaskService taskService) throws Exception {
		// Create a task for monitoring the download
		var task = taskService.createTask("Fetching Ollama model: " + modelName);

		// Show progress frame if running graphically
		try {
			TaskProgressFrame progressFrame = new TaskProgressFrame(task);
			progressFrame.showFrame();
		}
		catch (HeadlessException e) {
			// Running headless, skip GUI
		}

		String failureReason = null;
		boolean wasCancelled = false;
		boolean successful = false;

		try {
			final JsonObject requestBody = new JsonObject();
			requestBody.addProperty("model", modelName);
			final HttpRequest request = HttpRequest.newBuilder(OLLAMA_PULL_URI)
				.header("Content-Type", "application/json").POST(HttpRequest
					.BodyPublishers.ofString(requestBody.toString())).build();
			final StreamResponse response = httpTransport.sendStream(request);

			if (response.statusCode() < 200 || response.statusCode() >= 300) {
				try (InputStream body = response.body()) {
					failureReason = "Failed to pull model: " + modelName + " (HTTP " +
						response.statusCode() + "): " + readResponseBody(body);
				}
			}
			else try (BufferedReader reader = new BufferedReader(new InputStreamReader(
				response.body(), StandardCharsets.UTF_8)))
			{
				String line;

				task.setProgressMaximum(100);

				while ((line = reader.readLine()) != null) {
					// Check if task was cancelled
					if (task.isCanceled()) {
						wasCancelled = true;
						break;
					}

					final Optional<PullProgress> progress = parsePullProgress(line);
					if (progress.isEmpty()) continue;
					final PullProgress update = progress.get();
					if (update.error() != null) {
						failureReason = update.error();
						break;
					}
					if (update.total() > 0) {
						final int percentage = (int) Math.min(100, 100.0 * update
							.completed() / update.total());
						task.setProgressValue(percentage);
					}
					task.setStatusMessage(update.status());
					successful = "success".equalsIgnoreCase(update.status());
				}
			}
			if (!wasCancelled && failureReason == null && !successful) {
				failureReason = "Ollama did not report a successful pull for model: " +
					modelName;
			}
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			failureReason = "Pull interrupted for model: " + modelName;
		}
		catch (IOException e) {
			failureReason = "Error pulling model: " + modelName + " - " + e.getMessage();
		}
		finally {
			// Single throw point: handle all error states
			task.finish();

			if (wasCancelled) {
				throw new RuntimeException("Download cancelled by user for model: " +
					modelName);
			}
			if (failureReason != null) {
				throw new RuntimeException(failureReason);
			}

			// Success
			cachedInstalledModels = null;
			task.setProgressValue(100);
			task.setStatusMessage("Model downloaded successfully: " + modelName);
		}
	}

	static Optional<PullProgress> parsePullProgress(final String line) {
		try {
			final JsonObject response = JsonParser.parseString(line).getAsJsonObject();
			final String status = response.has("status") ? response.get("status")
				.getAsString() : "";
			final String error = response.has("error") ? response.get("error")
				.getAsString() : null;
			final long total = response.has("total") ? response.get("total")
				.getAsLong() : 0;
			final long completed = response.has("completed") ? response.get("completed")
				.getAsLong() : 0;
			if (status.isEmpty() && error == null) return Optional.empty();
			return Optional.of(new PullProgress(status, total, completed, error));
		}
		catch (RuntimeException e) {
			return Optional.empty();
		}
	}

	private static String readResponseBody(final InputStream inputStream)
		throws IOException
	{
		final byte[] bytes = inputStream.readNBytes(4096);
		final String body = new String(bytes, StandardCharsets.UTF_8).trim();
		return body.isEmpty() ? "no response body" : body;
	}

	private Process startOllamaProcess(final boolean discardOutput,
		final String... arguments) throws IOException
	{
		final List<String> command = new ArrayList<>();
		command.add(processLauncher == null ? resolveOllamaExecutable()
			: OLLAMA_COMMAND);
		Collections.addAll(command, arguments);
		if (processLauncher != null) {
			return processLauncher.start(command, discardOutput);
		}
		final ProcessBuilder pb = new ProcessBuilder(command);
		if (discardOutput) {
			final Map<String, String> env = pb.environment();
			env.putIfAbsent("HOME", System.getProperty("user.home"));
			final File devNull = isWindows() ? new File("NUL") : new File("/dev/null");
			pb.redirectOutput(devNull);
			pb.redirectErrorStream(true);
		}
		return pb.start();
	}

	private String resolveOllamaExecutable() {
		String executableName = isWindows() ? OLLAMA_COMMAND + ".exe" : OLLAMA_COMMAND;
		String path = System.getenv("PATH");
		if (path != null) {
			for (String directory : path.split(java.util.regex.Pattern.quote(
				File.pathSeparator)))
			{
				Path candidate = Path.of(directory, executableName);
				if (Files.isExecutable(candidate)) {
					return candidate.toString();
				}
			}
		}

		for (Path candidate : standardOllamaPaths(executableName)) {
			if (Files.isExecutable(candidate)) {
				return candidate.toString();
			}
		}

		// Let ProcessBuilder report the usual command-not-found error if no
		// known installation location exists.
		return OLLAMA_COMMAND;
	}

	private List<Path> standardOllamaPaths(String executableName) {
		List<Path> paths = new ArrayList<>();
		if (isWindows()) {
			String localAppData = System.getenv("LOCALAPPDATA");
			if (localAppData != null) {
				paths.add(Path.of(localAppData, "Programs", "Ollama", executableName));
			}
			String programFiles = System.getenv("PROGRAMFILES");
			if (programFiles != null) {
				paths.add(Path.of(programFiles, "Ollama", executableName));
			}
		}
		else {
			paths.add(Path.of("/usr/local/bin", executableName));
			paths.add(Path.of("/opt/homebrew/bin", executableName));
			paths.add(Path.of("/usr/bin", executableName));
			paths.add(Path.of("/Applications/Ollama.app/Contents/Resources",
				executableName));
			paths.add(Path.of(System.getProperty("user.home"), ".local", "bin",
				executableName));
		}
		return paths;
	}

	private boolean isWindows() {
		return System.getProperty("os.name").toLowerCase().contains("win");
	}

	/**
	 * Shuts down the Ollama process. Only stops the process if it was started by
	 * this manager. If the user has Ollama running independently, this manager
	 * will not kill it.
	 */
	public void shutdown() {
		if (ollamaProcess != null && ollamaProcess.isAlive()) {
			try {
				final ProcessBuilder stopCommand;
				if (System.getProperty("os.name").toLowerCase().contains("win")) {
					// Windows: use taskkill by PID
					stopCommand = new ProcessBuilder("taskkill", "/PID", String.valueOf(
						ollamaProcess.pid()), "/T", "/F");
				}
				else {
					// macOS/Linux: send SIGINT instead of SIGTERM
					stopCommand = new ProcessBuilder("kill", "-2", String.valueOf(
						ollamaProcess.pid()));
				}
				stopCommand.redirectOutput(ProcessBuilder.Redirect.DISCARD);
				stopCommand.redirectError(ProcessBuilder.Redirect.DISCARD);
				final Process stopProcess = stopCommand.start();
				stopProcess.waitFor();

				// Wait up to 5s for exit
				for (int i = 0; i < 10; i++) {
					if (!ollamaProcess.isAlive()) {
						return;
					}
					Thread.sleep(500);
				}
			}
			catch (Exception e) {
				// Ignore exceptions during shutdown
			}
		}
	}
}
