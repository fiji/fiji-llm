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

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import com.google.gson.JsonObject;


/**
 * Tests for shared Ollama provider behavior.
 */
public class AbstractOllamaProviderTest {

	@Test
	public void testPrioritizeInstalledModels() {
		final TestOllamaProvider provider = new TestOllamaProvider();
		final String remoteXS = provider.appendRemoteString("XS (4B)");
		final String remoteM = provider.appendRemoteString("M (26B)");

		assertEquals(List.of("S", "L", remoteXS, remoteM), provider
			.prioritizeInstalledModels(List.of(remoteXS, "S", remoteM, "L")));
	}

	@Test
	public void testCustomOllamaModelsExcludeCuratedRawNames() {
		final String curatedModel =
			"hf.co/google/gemma-4-12B-it-qat-q4_0-gguf:latest";

		assertEquals(List.of("llama3.2:3b", OllamaProvider.ENTER_NEW_MODEL),
			OllamaProvider.filterAvailableModels(List.of("llama3.2:3b", curatedModel),
				Set.of(curatedModel)));
	}

	@Test
	public void testCuratedValidationKeepsAliasAndResolvesRawName() {
		final LLMProvider.ValidatedModel validated = new Gemma4Provider()
			.validateModel("S (12B)").orElseThrow();

		assertEquals("S (12B)", validated.availableModel());
		assertEquals("hf.co/google/gemma-4-12B-it-qat-q4_0-gguf:latest", validated
			.modelName());
	}

	@Test
	public void testGemma4RemoteDownloadSizes() {
		final Gemma4Provider provider = new Gemma4Provider();

		assertEquals(Long.valueOf(6_146_493_536L), provider
			.getRemoteModelDownloadSize(
				"hf.co/google/gemma-4-E4B-it-qat-q4_0-gguf:latest").get());
		assertEquals(Long.valueOf(7_150_994_912L), provider
			.getRemoteModelDownloadSize(
				"hf.co/google/gemma-4-12B-it-qat-q4_0-gguf:latest").get());
		assertEquals(Long.valueOf(15_634_191_744L), provider
			.getRemoteModelDownloadSize(
				"hf.co/google/gemma-4-26B-A4B-it-qat-q4_0-gguf:latest").get());
		assertEquals(Long.valueOf(18_851_727_936L), provider
			.getRemoteModelDownloadSize(
				"hf.co/google/gemma-4-31B-it-qat-q4_0-gguf:latest").get());
	}

	@Test
	public void testGlimmerRemoteDownloadSize() {
		final GlimmerProviderIQ2 provider = new GlimmerProviderIQ2();

		assertEquals(Long.valueOf(12_913_433_344L), provider
			.getRemoteModelDownloadSize(
				"hf.co/unsloth/Muse-Glimmer-30B-GGUF:UD-IQ2_XS").get());
		assertEquals(Long.valueOf(21_168_856_832L), provider
			.getRemoteModelDownloadSize(
				"hf.co/unsloth/Muse-Glimmer-30B-GGUF:UD-Q4_K_XL").get());
	}

	@Test
	public void testCuratedModelDemands() {
		final Gemma4Provider gemma = new Gemma4Provider();
		final LLMProvider.ModelDemand gemmaXS = gemma.getDemand("XS (4B)").get();
		assertEquals(7.76, gemmaXS.baseGiB(), 0.0);
		assertEquals(0.0000153, gemmaXS.contextGiBPerToken(), 0.0);
		assertEquals(8.0106752, gemmaXS.estimateGiB(16 * 1024), 0.0000001);
		assertEquals(8.2613504, gemmaXS.estimateGiB(32 * 1024), 0.0000001);
		assertEquals(gemmaXS, gemma.getDemand(gemma.appendRemoteString("XS (4B)"))
			.get());
		final GlimmerProviderIQ2 glimmer = new GlimmerProviderIQ2();
		final LLMProvider.ModelDemand glimmerDemand = glimmer.getDemand(
			glimmer.appendRemoteString(
				"hf.co/unsloth/Muse-Glimmer-30B-GGUF:UD-IQ2_XS")).get();
		assertEquals(15.37152, glimmerDemand.estimateGiB(32 * 1024), 0.0000001);
		assertEquals(glimmerDemand, glimmer.getDemand(glimmer.appendRemoteString(
			"XS (30B)")).get());
		assertEquals(23.05152, glimmer.getDemand("M (30B)").get().estimateGiB(
			32 * 1024), 0.0000001);
	}

	@Test
	public void testGemma4ModelDisplayUsesModelAlias() {
		final Gemma4Provider provider = new Gemma4Provider();

		assertEquals(new LLMProvider.ModelDisplay("Ollama", "Gemma4 S (12B)"),
			provider.getModelDisplay(
				"hf.co/google/gemma-4-12B-it-qat-q4_0-gguf:latest"));
	}

	@Test
	public void testGlimmerModelDisplayUsesModelAliases() {
		final GlimmerProviderIQ2 provider = new GlimmerProviderIQ2();

		assertEquals(new LLMProvider.ModelDisplay("Ollama",
			"Muse Glimmer XS (30B)"), provider.getModelDisplay("XS (30B)"));
		assertEquals(new LLMProvider.ModelDisplay("Ollama",
			"Muse Glimmer M (30B)"), provider.getModelDisplay(
			"hf.co/unsloth/Muse-Glimmer-30B-GGUF:UD-Q4_K_XL"));
	}

	@Test
	public void testPreparationRequestUsesConfiguredContextSize() {
		final JsonObject requestBody = OllamaProcessManager
			.createPreparationRequestBody("test-model", 32 * 1024);

		assertEquals("test-model", requestBody.get("model").getAsString());
		assertEquals(32 * 1024, requestBody.getAsJsonObject("options")
			.get("num_ctx").getAsInt());
	}

	@Test
	public void testWaitForServerReadyExitsImmediatelyWhenProcessTerminates()
		throws Exception
	{
		final AtomicInteger probes = new AtomicInteger();
		final long startNanos = System.nanoTime();
		final boolean ready = OllamaProcessManager.waitForServerReady(
			new ExitedProcess(), () -> {
				probes.incrementAndGet();
				return false;
			}, 10, 1000);
		final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() -
			startNanos);

		assertFalse(ready);
		assertEquals(2, probes.get());
		assertTrue("Expected immediate return when process exits, took " +
			elapsedMs + " ms", elapsedMs < 500);
	}

	private static final class ExitedProcess extends Process {

		@Override
		public OutputStream getOutputStream() {
			return OutputStream.nullOutputStream();
		}

		@Override
		public InputStream getInputStream() {
			return InputStream.nullInputStream();
		}

		@Override
		public InputStream getErrorStream() {
			return InputStream.nullInputStream();
		}

		@Override
		public int waitFor() {
			return 1;
		}

		@Override
		public boolean waitFor(final long timeout, final TimeUnit unit) {
			return true;
		}

		@Override
		public int exitValue() {
			return 1;
		}

		@Override
		public void destroy() {}
	}

	private static final class TestOllamaProvider extends AbstractOllamaProvider {

		@Override
		public String getName() {
			return "Test Ollama";
		}

		@Override
		public List<String> getAvailableModels() {
			return List.of();
		}

		@Override
		protected int getContextSize() {
			return 32 * 1024;
		}
	}
}
