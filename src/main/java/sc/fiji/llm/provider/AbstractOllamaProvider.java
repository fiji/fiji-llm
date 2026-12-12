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
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

import org.scijava.AbstractContextual;
import org.scijava.log.LogService;
import org.scijava.platform.PlatformService;
import org.scijava.plugin.Parameter;
import org.scijava.task.TaskService;
import org.scijava.ui.DialogPrompt.MessageType;
import org.scijava.ui.DialogPrompt.OptionType;
import org.scijava.ui.DialogPrompt.Result;
import org.scijava.ui.UIService;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.chat.TokenWindowChatMemory;
import dev.langchain4j.model.TokenCountEstimator;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.ollama.OllamaStreamingChatModel;

/**
 * Abstract base class for Ollama-based providers. Handles common functionality
 * like process management, client model creation, and token counting.
 */
public abstract class AbstractOllamaProvider extends AbstractContextual implements
	LLMProvider
{

	/**
	 * System property controlling whether Ollama providers attempt to contact or
	 * launch the local {@code ollama serve} process during {@link #initialize()}.
	 * Defaults to {@code true}; tests set it to {@code false} to avoid spawning
	 * background daemons.
	 */
	public static final String AUTO_START_PROPERTY =
		"sc.fiji.llm.ollama.autoStart";

	private static final Double DEFAULT_TEMPERATURE = 0.1;
	private static final int MEMORY_CONTEXT_PERCENTAGE = 75;
	private static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(5);
	private static final String REMOTE_STRING = "* (remote)";

	// Flip these for debugging the http sent to/from ollama
	private static final boolean LOG_REQUESTS = false;
	private static final boolean LOG_RESPONSES = false;

	private OllamaProcessManager processManager;
	private final Map<String, CompletableFuture<String>> preparationFutures =
		new ConcurrentHashMap<>();
	private final Map<String, VisionSupport> visionSupportByModel =
		new ConcurrentHashMap<>();
	private final ExecutorService preparationExecutor = Executors
		.newSingleThreadExecutor();

	@Parameter
	private LogService logService;

	@Parameter
	private UIService uIService;

	@Parameter
	private TaskService taskService;

	@Parameter
	private PlatformService platformService;

	public AbstractOllamaProvider() {
		this.processManager = new OllamaProcessManager();
	}

	@Override
	public String getDescription() {
		return "Local Ollama model: " + getName();
	}

	@Override
	public ModelDisplay getModelDisplay(final String modelName) {
		return new ModelDisplay("Ollama", modelName);
	}

	@Override
	public ChatRequestParameters defaultChatRequestParameters(
		final String modelName)
	{
		return ChatRequestParameters.builder().temperature(DEFAULT_TEMPERATURE)
			.build();
	}

	@Override
	public boolean requiresApiKey() {
		return false;
	}

	@Override
	public String getApiKeyUrl() {
		return "";
	}

	@Override
	public String getModelsDocumentationUrl() {
		return "https://ollama.com/";
	}

	@Override
	public LocalDate getModelsDocumentationLastModified() {
		return LocalDate.of(2026, 9, 30);
	}

	/**
	 * @return the context size configured for the Ollama model
	 */
	protected abstract int getContextSize();

	@Override
	public TokenWindowChatMemory createTokenChatMemory(String modelName) {
		return TokenWindowChatMemory.withMaxTokens(getContextSize(modelName) *
			MEMORY_CONTEXT_PERCENTAGE / 100,
			new OllamaTokenCountEstimator());
	}

	/**
	 * @param modelName the model for which a context size is needed
	 * @return the context size configured for the model
	 */
	protected int getContextSize(String modelName) {
		return getContextSize();
	}

	/**
	 * @return listeners to attach to every chat model this provider creates
	 */
	protected List<ChatModelListener> listeners() {
		return List.of(new ChatModelLogger(logService, getName()));
	}

	@Override
	public ChatModel createChatModel(final String modelName) {
		return OllamaChatModel.builder().baseUrl(OllamaProcessManager.LOCAL_SERVER_URL).modelName(
			modelName).numCtx(getContextSize(modelName)).timeout(DEFAULT_TIMEOUT)
			.logRequests(LOG_REQUESTS).logResponses(LOG_RESPONSES)
			.returnThinking(true).listeners(listeners()).build();
	}

	@Override
	public StreamingChatModel createStreamingChatModel(final String modelName) {
		return OllamaStreamingChatModel.builder().baseUrl(OllamaProcessManager.LOCAL_SERVER_URL)
			.modelName(modelName).numCtx(getContextSize(modelName)).timeout(DEFAULT_TIMEOUT)
			.logRequests(LOG_REQUESTS).logResponses(LOG_RESPONSES)
			.returnThinking(true).listeners(listeners()).build();
	}

	@Override
	public CompletionStage<Boolean> isPrepared(final String modelName) {
		if (modelName == null || modelName.isBlank()) {
			return CompletableFuture.failedFuture(new IllegalArgumentException(
				"Model name must not be blank"));
		}

		final CompletableFuture<String> preparation = preparationFutures.get(modelName);
		if (preparation != null) {
			return preparation.thenApply(ignored -> true);
		}

		return CompletableFuture.supplyAsync(() -> processManager.isModelPrepared(
			modelName), preparationExecutor);
	}

	@Override
	public CompletionStage<String> prepare(final String modelName) {
		if (modelName == null || modelName.isBlank()) {
			return CompletableFuture.failedFuture(new IllegalArgumentException(
				"Model name must not be blank"));
		}

		return preparationFutures.computeIfAbsent(modelName, name -> {
			final CompletableFuture<String> preparation = CompletableFuture.supplyAsync(() -> {
				try {
					if (!processManager.isModelPrepared(name)) {
						processManager.prepareModel(name, getContextSize(name));
					}
					final VisionSupport visionSupport = processManager
						.getModelCapabilities(name).map(capabilities -> capabilities.contains(
							"vision") ? VisionSupport.SUPPORTED : VisionSupport.UNSUPPORTED)
						.orElse(VisionSupport.UNKNOWN);
					visionSupportByModel.put(name, visionSupport);

						final Optional<OllamaProcessManager.ModelMemoryUsage> memoryUsage =
							processManager.getModelMemoryUsage(name);
						if (memoryUsage.isPresent() && memoryUsage.get().vramSizeBytes() <
							memoryUsage.get().modelSizeBytes())
						{
							final double gpuPercentage = 100.0 * memoryUsage.get()
								.vramSizeBytes() / memoryUsage.get().modelSizeBytes();
							return String.format(Locale.ROOT,
								"Only %.1f%% of this model is loaded in GPU memory. Performance may be VERY slow; try a smaller model if possible.",
								gpuPercentage, name);
						}
						return "";
				}
				catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new CompletionException(e);
				}
				catch (IOException e) {
					throw new CompletionException(e);
				}
			}, preparationExecutor);
			preparation.whenComplete((result, error) -> {
				preparationFutures.remove(name, preparation);
			});
			return preparation;
		});
	}

	@Override
	public VisionSupport getVisionSupport(final String modelName) {
		if (modelName == null || modelName.isBlank()) return VisionSupport.UNKNOWN;
		return visionSupportByModel.getOrDefault(modelName, VisionSupport.UNKNOWN);
	}

	@Override
	public void initialize() {
		if (!Boolean.parseBoolean(System.getProperty(AUTO_START_PROPERTY,
			"true")))
		{
			return;
		}
		if (processManager.isServerRunning()) {
			return;
		}
		processManager.startServer();
	}

	@Override
	public void dispose() {
		preparationExecutor.shutdownNow();
		processManager.shutdown();
	}

	/**
	 * Check if a model string represents a remote model (not yet downloaded).
	 *
	 * @param model the model name to check
	 * @return true if the model has the remote suffix
	 */
	protected boolean isRemoteModel(String model) {
		return model.endsWith(REMOTE_STRING);
	}

	/**
	 * Append the remote suffix to a model name.
	 *
	 * @param model the model name
	 * @return the model name with remote suffix appended
	 */
	protected String appendRemoteString(String model) {
		return model + REMOTE_STRING;
	}

	/**
	 * Remove the remote suffix from a model name.
	 *
	 * @param model the model name with remote suffix
	 * @return the model name without the remote suffix
	 */
	protected String removeRemoteString(String model) {
		return model.substring(0, model.length() - REMOTE_STRING.length());
	}

	/**
	 * Get the list of all available local (installed) models from Ollama.
	 *
	 * @return list of available local model names
	 */
	protected List<String> getAvailableLocalModels() {
		return processManager.getInstalledModels();
	}

	/**
	 * Gets the expected download size for a remote model when it is known.
	 *
	 * @param modelName the Ollama model name without the remote suffix
	 * @return the expected download size in bytes, or empty when unknown
	 */
	protected Optional<Long> getRemoteModelDownloadSize(final String modelName) {
		return Optional.empty();
	}

	/**
	 * Move installed models before remote models while preserving the original
	 * order within each group.
	 *
	 * @param models model names, with remote models marked using the Ollama
	 *        remote suffix
	 * @return the models with installed models listed first
	 */
	protected List<String> prioritizeInstalledModels(final List<String> models) {
		return Stream.concat(models.stream().filter(model -> !isRemoteModel(model)),
			models.stream().filter(this::isRemoteModel)).toList();
	}

	/**
	 * Validate and possibly download a model. If the model string ends with the
	 * remote suffix, prompts the user for confirmation and downloads the model.
	 *
	 * @param modelToValidate the model to validate
	 * @return the validated model values, or an empty optional if the user cancels
	 *         or validation fails
	 */
	@Override
	public Optional<ValidatedModel> validateModel(final String modelToValidate) {
		if (modelToValidate == null || modelToValidate.isBlank()) {
			return Optional.empty();
		}

		if (!processManager.isServerRunning()) {

			boolean openOllama = uIService.showDialog("An Ollama installation is required but not found." +
			"\nPlease try again after installing Ollama locally." +
			"\nWould you like to open the Ollama download site now?", "Missing Service: Ollama", MessageType.ERROR_MESSAGE, OptionType.YES_NO_OPTION)
			.equals(Result.YES_OPTION);

			if (openOllama) {
				try {
					platformService.open(URI.create("https://ollama.com/download").toURL());
				} catch (IOException e) {
					logService.error(e);
				}
			}

			return Optional.empty();
		}

		if (!isRemoteModel(modelToValidate)) {
			// Not a remote model, no validation needed
			return Optional.of(new ValidatedModel(modelToValidate, modelToValidate));
		}

		String modelName = removeRemoteString(modelToValidate);
		String downloadMessage = getRemoteModelDownloadSize(modelName).map(
			size -> "The selected LLM model will download approximately " +
				formatDownloadSize(size) + ".\nProceed?").orElse(
				"The selected LLM model will be downloaded. This could take some time.\nProceed?");
		if (uIService.showDialog(
			downloadMessage,
			MessageType.WARNING_MESSAGE, OptionType.OK_CANCEL_OPTION).equals(
				Result.OK_OPTION))
		{
			try {
				processManager.pullModel(modelName, taskService);
			}
			catch (Exception e) {
				// Failed to pull
				return Optional.empty();
			}
			// Pull successful
			return Optional.of(new ValidatedModel(modelName, modelName));
		}
		else {
			return Optional.empty();
		}
	}

	private static String formatDownloadSize(final long sizeBytes) {
		return String.format(Locale.ROOT, "%.1f GB", sizeBytes / 1_000_000_000.0);
	}

	/**
	 * Simplified copy/paste from OpenAiTokenCountEstimator, without consideration
	 * for model name.
	 */
	protected static class OllamaTokenCountEstimator implements
		TokenCountEstimator
	{

		private static final int IMAGE_TOKEN_ESTIMATE = 85;

		@Override
		public int estimateTokenCountInText(String text) {
			return text.length() / 4;
		}

		@Override
		public int estimateTokenCountInMessage(ChatMessage message) {
			int tokenCount = 1; // 1 token for role
			tokenCount += 3; // extra tokens per each message

			if (message instanceof SystemMessage) {
				tokenCount += estimateTokenCountIn((SystemMessage) message);
			}
			else if (message instanceof UserMessage) {
				tokenCount += estimateTokenCountIn((UserMessage) message);
			}
			else if (message instanceof AiMessage) {
				tokenCount += estimateTokenCountIn((AiMessage) message);
			}
			else if (message instanceof ToolExecutionResultMessage) {
				tokenCount += estimateTokenCountIn(
					(ToolExecutionResultMessage) message);
			}
			else {
				throw new IllegalArgumentException("Unknown message type: " + message);
			}

			return tokenCount;
		}

		private int estimateTokenCountIn(SystemMessage systemMessage) {
			return estimateTokenCountInText(systemMessage.text());
		}

		private int estimateTokenCountIn(UserMessage userMessage) {
			int tokenCount = 0;

			for (Content content : userMessage.contents()) {
				if (content instanceof TextContent) {
					tokenCount += estimateTokenCountInText(((TextContent) content)
						.text());
				}
				else if (content instanceof ImageContent) {
					// Ollama does not expose a generic image-token estimator. Reserve a
					// fixed allowance without treating the base64 transport as text.
					tokenCount += IMAGE_TOKEN_ESTIMATE;
				}
				else {
					throw new IllegalArgumentException("Unknown content type: " +
						content);
				}
			}

			if (userMessage.name() != null) {
				tokenCount += 1; // extra tokens per name
				tokenCount += estimateTokenCountInText(userMessage.name());
			}

			return tokenCount;
		}

		@Override
		public int estimateTokenCountInMessages(Iterable<ChatMessage> messages) {
			// see
			// https://github.com/openai/openai-cookbook/blob/main/examples/How_to_count_tokens_with_tiktoken.ipynb

			int tokenCount = 3; // every reply is primed with
				// <|start|>assistant<|message|>
			for (ChatMessage message : messages) {
				tokenCount += estimateTokenCountInMessage(message);
			}
			return tokenCount;
		}

		private int estimateTokenCountIn(AiMessage aiMessage) {
			int tokenCount = 0;

			if (aiMessage.text() != null) {
				tokenCount += estimateTokenCountInText(aiMessage.text());
			}

			if (aiMessage.hasToolExecutionRequests()) {
				tokenCount += 6;
				if (aiMessage.toolExecutionRequests().size() == 1) {
					tokenCount -= 1;
					ToolExecutionRequest toolExecutionRequest = aiMessage
						.toolExecutionRequests().get(0);
					tokenCount += estimateTokenCountInText(toolExecutionRequest.name()) *
						2;
					tokenCount += estimateTokenCountInText(toolExecutionRequest
						.arguments());
				}
				else {
					tokenCount += 15;
					for (ToolExecutionRequest toolExecutionRequest : aiMessage
						.toolExecutionRequests())
					{
						tokenCount += 7;
						tokenCount += estimateTokenCountInText(toolExecutionRequest.name());

						String arguments = toolExecutionRequest.arguments();
						if (arguments == null || arguments.isEmpty()) {
							continue;
						}
						tokenCount += estimateTokenCountInText(arguments);
					}
				}
			}

			return tokenCount;
		}

		private int estimateTokenCountIn(
			ToolExecutionResultMessage toolExecutionResultMessage)
		{
			int tokenCount = 0;
			for (Content content : toolExecutionResultMessage.contents()) {
				if (content instanceof TextContent) {
					tokenCount += estimateTokenCountInText(((TextContent) content).text());
				}
				else if (content instanceof ImageContent) {
					tokenCount += IMAGE_TOKEN_ESTIMATE;
				}
				else {
					throw new IllegalArgumentException("Unknown content type: " +
						content);
				}
			}
			return tokenCount;
		}
	}
}
