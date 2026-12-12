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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.http.HttpRequest;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.scijava.Context;
import org.scijava.task.DefaultTaskService;
import org.scijava.task.Task;
import org.scijava.task.TaskService;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import sc.fiji.llm.provider.OllamaProcessManager.HttpTransport;
import sc.fiji.llm.provider.OllamaProcessManager.ModelMemoryUsage;
import sc.fiji.llm.provider.OllamaProcessManager.StreamResponse;
import sc.fiji.llm.provider.OllamaProcessManager.StringResponse;

/**
 * Offline unit tests for {@link OllamaProcessManager} HTTP protocol handling
 * and subprocess coordination using injected in-memory seams.
 */
public class OllamaProcessManagerTest {

	private static Context context;
	private static TaskService taskService;

	@BeforeClass
	public static void setUpContext() {
		context = new Context(TaskService.class);
		taskService = context.getService(TaskService.class);
	}

	@AfterClass
	public static void tearDownContext() {
		if (context != null) context.dispose();
	}

	@Test
	public void testServerRunningAndStatusQueries() {
		final StubTransport transport = new StubTransport();
		transport.onString = request -> switch (request.uri().getPath()) {
			case "", "/" -> new StringResponse(200, "Ollama is running");
			case "/api/ps" -> new StringResponse(200,
				"{\"models\":[{\"name\":\"gemma4:12b\",\"size\":8000,\"size_vram\":6000}]}");
			case "/api/show" -> new StringResponse(200,
				"{\"capabilities\":[\"completion\",\"vision\",\"tools\"]}");
			default -> new StringResponse(404, "not found");
		};

		final OllamaProcessManager manager = new OllamaProcessManager(transport,
			null);
		assertTrue(manager.isServerRunning());
		assertTrue(manager.isModelPrepared("gemma4:12b"));
		assertFalse(manager.isModelPrepared("other:latest"));

		final ModelMemoryUsage usage = manager.getModelMemoryUsage("gemma4:12b")
			.orElseThrow();
		assertEquals(8000L, usage.modelSizeBytes());
		assertEquals(6000L, usage.vramSizeBytes());

		final Set<String> caps = manager.getModelCapabilities("gemma4:12b")
			.orElseThrow();
		assertEquals(Set.of("completion", "vision", "tools"), caps);
	}

	@Test
	public void testServerErrorsReturnEmptySafely() {
		final StubTransport transport = new StubTransport();
		transport.onString = request -> {
			throw new IOException("connection refused");
		};

		final OllamaProcessManager manager = new OllamaProcessManager(transport,
			null);
		assertFalse(manager.isServerRunning());
		assertFalse(manager.isModelPrepared("gemma4:12b"));
		assertEquals(Optional.empty(), manager.getModelMemoryUsage("gemma4:12b"));
		assertEquals(Optional.empty(), manager.getModelCapabilities("gemma4:12b"));
	}

	@Test
	public void testPrepareModelStartsServerAndSendsContextSize() throws Exception {
		final AtomicBoolean serverUp = new AtomicBoolean(false);
		final AtomicReference<String> generateBody = new AtomicReference<>();
		final List<List<String>> commands = new ArrayList<>();

		final StubTransport transport = new StubTransport();
		transport.onString = request -> {
			final String path = request.uri().getPath();
			if (path.isEmpty() || "/".equals(path)) {
				return serverUp.get() ? new StringResponse(200, "ok")
					: new StringResponse(503, "down");
			}
			if ("/api/generate".equals(path)) {
				generateBody.set(readBody(request));
				return new StringResponse(200, "{\"done\":true}");
			}
			return new StringResponse(404, "");
		};

		final OllamaProcessManager manager = new OllamaProcessManager(transport, (
			command, discard) -> {
			commands.add(command);
			assertTrue(discard);
			serverUp.set(true);
			return new StubProcess(0, "");
		});

		manager.prepareModel("gemma4:12b", 32768);

		assertEquals(List.of(List.of("ollama", "serve")), commands);
		final JsonObject sent = JsonParser.parseString(generateBody.get())
			.getAsJsonObject();
		assertEquals("gemma4:12b", sent.get("model").getAsString());
		assertEquals(32768, sent.getAsJsonObject("options").get("num_ctx")
			.getAsInt());
		assertFalse(sent.get("stream").getAsBoolean());
	}

	@Test
	public void testPrepareModelTruncatesLongHttpErrorBodies() {
		final StubTransport transport = new StubTransport();
		transport.onString = request -> {
			if ("/api/generate".equals(request.uri().getPath())) {
				return new StringResponse(500, "e".repeat(700));
			}
			return new StringResponse(200, "ok");
		};

		final OllamaProcessManager manager = new OllamaProcessManager(transport,
			null);
		try {
			manager.prepareModel("broken-model", 8192);
			fail("Expected IOException on HTTP 500");
		}
		catch (final IOException expected) {
			assertTrue(expected.getMessage().contains("HTTP 500"));
			assertTrue(expected.getMessage().endsWith("..."));
			assertTrue(expected.getMessage().length() < 600);
		}
		catch (final InterruptedException e) {
			fail("Unexpected interruption: " + e);
		}
	}

	@Test
	public void testGetInstalledModelsParsesCachesAndInvalidatesOnPull()
		throws Exception
	{
		final AtomicBoolean serverUp = new AtomicBoolean(true);
		final AtomicInteger listCalls = new AtomicInteger();

		final StubTransport transport = new StubTransport();
		transport.onString = request -> serverUp.get() ? new StringResponse(200,
			"ok") : new StringResponse(503, "down");
		transport.onStream = request -> new StreamResponse(200, utf8Stream(
			"{\"status\":\"pulling manifest\"}\n" +
				"{\"status\":\"downloading\",\"total\":100,\"completed\":50}\n" +
				"{\"status\":\"success\"}\n"));

		final OllamaProcessManager manager = new OllamaProcessManager(transport, (
			command, discard) -> {
			assertEquals(List.of("ollama", "list"), command);
			assertFalse(discard);
			final int call = listCalls.incrementAndGet();
			final String output = call == 1
				? "NAME            ID       SIZE   MODIFIED\ngemma4:12b      abc123   7.1 GB 2 days ago\nllama3.2:3b     def456   2.0 GB 5 days ago\n"
				: "NAME            ID       SIZE   MODIFIED\ngemma4:12b      abc123   7.1 GB 2 days ago\nnew-model:1b    ghi789   1.0 GB just now\n";
			return new StubProcess(0, output);
		});

		assertEquals(List.of("gemma4:12b", "llama3.2:3b"), manager
			.getInstalledModels());
		assertEquals(List.of("gemma4:12b", "llama3.2:3b"), manager
			.getInstalledModels());
		assertEquals(1, listCalls.get());

		manager.pullModel("new-model:1b", taskService);
		assertEquals(List.of("gemma4:12b", "new-model:1b"), manager
			.getInstalledModels());
		assertEquals(2, listCalls.get());

		serverUp.set(false);
		assertEquals(List.of(), manager.getInstalledModels());
	}

	@Test
	public void testPullModelReportsHttpAndStreamErrors() {
		final StubTransport httpErrorTransport = new StubTransport();
		httpErrorTransport.onStream = request -> new StreamResponse(404,
			utf8Stream("model not found"));
		final OllamaProcessManager httpErrorManager = new OllamaProcessManager(
			httpErrorTransport, null);
		try {
			httpErrorManager.pullModel("missing:latest", taskService);
			fail("Expected HTTP 404 failure");
		}
		catch (final Exception expected) {
			assertTrue(expected.getMessage().contains("HTTP 404"));
			assertTrue(expected.getMessage().contains("model not found"));
		}

		final StubTransport jsonErrorTransport = new StubTransport();
		jsonErrorTransport.onStream = request -> new StreamResponse(200,
			utf8Stream("{\"error\":\"pull manifest: file does not exist\"}\n"));
		final OllamaProcessManager jsonErrorManager = new OllamaProcessManager(
			jsonErrorTransport, null);
		try {
			jsonErrorManager.pullModel("bad:tag", taskService);
			fail("Expected JSON stream error");
		}
		catch (final Exception expected) {
			assertTrue(expected.getMessage().contains("file does not exist"));
		}
	}

	@Test
	public void testPullModelRespectsTaskCancellation() {
		final AtomicReference<Task> createdTask = new AtomicReference<>();
		final TaskService cancellingTaskService = new DefaultTaskService() {

			@Override
			public Task createTask(final String name) {
				final Task task = taskService.createTask(name);
				createdTask.set(task);
				return task;
			}
		};

		final StubTransport transport = new StubTransport();
		transport.onStream = request -> {
			createdTask.get().cancel("user cancelled");
			return new StreamResponse(200, utf8Stream(
				"{\"status\":\"downloading\",\"total\":100,\"completed\":10}\n" +
					"{\"status\":\"success\"}\n"));
		};

		final OllamaProcessManager manager = new OllamaProcessManager(transport,
			null);
		try {
			manager.pullModel("cancelled:model", cancellingTaskService);
			fail("Expected cancellation exception");
		}
		catch (final Exception expected) {
			assertTrue(expected.getMessage().contains("cancelled by user"));
			assertTrue(createdTask.get().isDone());
		}
	}

	private static InputStream utf8Stream(final String text) {
		return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
	}

	private static String readBody(final HttpRequest request) {
		final StringBuilder body = new StringBuilder();
		request.bodyPublisher().ifPresent(publisher -> publisher.subscribe(
			new Flow.Subscriber<ByteBuffer>()
			{

				@Override
				public void onSubscribe(final Flow.Subscription subscription) {
					subscription.request(Long.MAX_VALUE);
				}

				@Override
				public void onNext(final ByteBuffer item) {
					final byte[] bytes = new byte[item.remaining()];
					item.get(bytes);
					body.append(new String(bytes, StandardCharsets.UTF_8));
				}

				@Override
				public void onError(final Throwable throwable) {
					throw new RuntimeException(throwable);
				}

				@Override
				public void onComplete() {}
			}));
		return body.toString();
	}

	@FunctionalInterface
	private interface StringHandler {

		StringResponse handle(HttpRequest request) throws IOException,
			InterruptedException;
	}

	@FunctionalInterface
	private interface StreamHandler {

		StreamResponse handle(HttpRequest request) throws IOException,
			InterruptedException;
	}

	private static final class StubTransport implements HttpTransport {

		private StringHandler onString = req -> new StringResponse(200, "");
		private StreamHandler onStream = req -> new StreamResponse(200,
			InputStream.nullInputStream());

		@Override
		public StringResponse sendString(final HttpRequest request)
			throws IOException, InterruptedException
		{
			return onString.handle(request);
		}

		@Override
		public StreamResponse sendStream(final HttpRequest request)
			throws IOException, InterruptedException
		{
			return onStream.handle(request);
		}
	}

	private static final class StubProcess extends Process {

		private final int exitCode;
		private final byte[] stdout;

		StubProcess(final int exitCode, final String stdout) {
			this.exitCode = exitCode;
			this.stdout = stdout.getBytes(StandardCharsets.UTF_8);
		}

		@Override
		public OutputStream getOutputStream() {
			return OutputStream.nullOutputStream();
		}

		@Override
		public InputStream getInputStream() {
			return new ByteArrayInputStream(stdout);
		}

		@Override
		public InputStream getErrorStream() {
			return InputStream.nullInputStream();
		}

		@Override
		public int waitFor() {
			return exitCode;
		}

		@Override
		public boolean waitFor(final long timeout, final TimeUnit unit) {
			return true;
		}

		@Override
		public int exitValue() {
			return exitCode;
		}

		@Override
		public void destroy() {}
	}
}
