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
package sc.fiji.llm.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import java.awt.Canvas;
import java.awt.Color;
import java.awt.Dialog;
import java.awt.Graphics;
import java.awt.GraphicsEnvironment;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import org.junit.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.TextContent;
import sc.fiji.llm.image.ImageRenderingService;

public class UiToolPluginTest {

	@Test
	public void renderComponentRepaintsCanvasChildren() {
		final Color background = new Color(17, 34, 51);
		final Color canvasColor = new Color(203, 41, 79);
		final JPanel component = new JPanel(null) {

			@Override
			public void paint(final Graphics graphics) {
				graphics.setColor(background);
				graphics.fillRect(0, 0, getWidth(), getHeight());
			}
		};
		component.setSize(12, 8);
		final Canvas canvas = new Canvas() {

			@Override
			public void paint(final Graphics graphics) {
				graphics.setColor(canvasColor);
				graphics.fillRect(0, 0, getWidth(), getHeight());
			}
		};
		canvas.setBounds(4, 2, 5, 4);
		component.add(canvas);

		final BufferedImage image = AWTDialogUtils.renderComponent(component);

		assertEquals(12, image.getWidth());
		assertEquals(8, image.getHeight());
		assertEquals(background.getRGB(), image.getRGB(1, 1));
		assertEquals(canvasColor.getRGB(), image.getRGB(5, 3));
	}

	@Test
	public void screenshotToolsRespectPixelSharingPrivacy() throws ReflectiveOperationException {
		final UiToolPlugin plugin = new UiToolPlugin();
		final Field imageRenderingService = UiToolPlugin.class.getDeclaredField(
			"imageRenderingService");
		imageRenderingService.setAccessible(true);
		imageRenderingService.set(plugin, disabledImageRenderingService());

		assertPrivacyDisabled(plugin.screenshot("Missing", null));
		assertPrivacyDisabled(plugin.screenCapture("Missing", null));
	}

	@Test
	public void blankTitleWindowCanBeReadAndInteractedWithWhenUnique() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		final BlankTitleDialog dialog = createVisibleBlankTitleDialog();
		try {
			final UiToolPlugin plugin = new UiToolPlugin();
			final String className = BlankTitleDialog.class.getName();
			final JsonObject controls = JsonParser.parseString(plugin.readControls("", className))
				.getAsJsonObject();
			assertEquals("", controls.get("window_title").getAsString());
			assertEquals(className, controls.get("window_class_name").getAsString());

			final String buttonPath = controlPath(controls, "Acknowledge");
			final JsonObject result = JsonParser.parseString(plugin.interactWithControl("",
				className, buttonPath, "click", null, null, null)).getAsJsonObject();
			assertTrue(result.has("run_id"));
			assertEquals("completed", result.get("status").getAsString());
			assertFalse(dialog.isShowing());
		}
		finally {
			SwingUtilities.invokeAndWait(dialog::dispose);
		}
	}

	@Test
	public void blankTitleWindowMustBeUniqueForReadAndInteraction() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		final BlankTitleDialog first = createVisibleBlankTitleDialog();
		final BlankTitleDialog second = createVisibleBlankTitleDialog();
		try {
			final UiToolPlugin plugin = new UiToolPlugin();
			final String className = BlankTitleDialog.class.getName();
			final JsonObject read = JsonParser.parseString(plugin.readControls("", className))
				.getAsJsonObject();
			assertTrue(read.get("error").getAsString().contains(
				"Multiple visible windows"));

			final JsonObject result = JsonParser.parseString(plugin.interactWithControl("",
				className, "root", "click", null, null, null)).getAsJsonObject();
			assertTrue(result.has("run_id"));
			assertEquals("failed", result.get("status").getAsString());
			assertTrue(result.get("error").getAsString().contains(
				"Multiple visible windows"));
			assertTrue(first.isShowing());
			assertTrue(second.isShowing());
		}
		finally {
			SwingUtilities.invokeAndWait(() -> {
				first.dispose();
				second.dispose();
			});
		}
	}

	@Test(timeout = 10000)
	public void closeWindowCompletesInlineForUnmodifiedFrame() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		final JFrame[] holder = new JFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			final JFrame frame = new JFrame("Inline Close Frame Test");
			frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
			frame.setSize(200, 100);
			frame.setVisible(true);
			holder[0] = frame;
		});
		try {
			final UiToolPlugin plugin = new UiToolPlugin();
			final JsonObject result = JsonParser.parseString(plugin.closeWindow(
				"Inline Close Frame Test", JFrame.class.getName())).getAsJsonObject();
			assertTrue(result.has("run_id"));
			assertEquals("completed", result.get("status").getAsString());
			assertFalse(result.has("wait_expired"));
			assertFalse(result.getAsJsonObject("snapshot").getAsJsonObject("changes")
				.getAsJsonObject("target_window_visibility").get("after")
				.getAsBoolean());
			assertFalse(holder[0].isShowing());
		}
		finally {
			SwingUtilities.invokeAndWait(() -> holder[0].dispose());
		}
	}

	@Test(timeout = 10000)
	public void closeWindowReturnsBlockedByDialogInlineOnSavePrompt()
		throws Exception
	{
		assumeFalse(GraphicsEnvironment.isHeadless());
		final JFrame[] holder = new JFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			final JFrame frame = new JFrame("Prompting Close Frame Test");
			frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
			frame.addWindowListener(new WindowAdapter() {

				@Override
				public void windowClosing(final WindowEvent event) {
					final JDialog prompt = new JDialog(frame, "Save Changes Test?",
						Dialog.ModalityType.APPLICATION_MODAL);
					final JButton discard = new JButton("Don't Save");
					discard.addActionListener(e -> {
						prompt.dispose();
						frame.dispose();
					});
					prompt.add(discard);
					prompt.pack();
					prompt.setVisible(true);
				}
			});
			frame.setSize(200, 100);
			frame.setVisible(true);
			holder[0] = frame;
		});
		try {
			final UiToolPlugin plugin = new UiToolPlugin();
			final JsonObject blocked = JsonParser.parseString(plugin.closeWindow(
				"Prompting Close Frame Test", JFrame.class.getName()))
				.getAsJsonObject();
			assertEquals("blocked_by_dialog", blocked.get("status").getAsString());
			assertEquals("Save Changes Test?", blocked.getAsJsonArray("dialogs")
				.get(0).getAsJsonObject().get("dialog_title").getAsString());
			final String runID = blocked.get("run_id").getAsString();

			final JsonObject responded = JsonParser.parseString(plugin
				.respondToDialog("Save Changes Test?", "Don't Save"))
				.getAsJsonObject();
			assertFalse(responded.get("dialog_visible_after").getAsBoolean());

			final JsonObject completed = awaitStatus(() -> plugin.closeWindowStatus(
				runID));
			assertEquals("completed", completed.get("status").getAsString());
			assertFalse(holder[0].isShowing());
		}
		finally {
			SwingUtilities.invokeAndWait(() -> holder[0].dispose());
		}
	}

	@Test(timeout = 10000)
	public void interactInsideOpenModalDialogDoesNotSelfBlock() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		final JDialog[] dialogHolder = new JDialog[1];
		final JTextField[] fieldHolder = new JTextField[1];
		final CountDownLatch dialogShown = new CountDownLatch(1);
		final Thread modalThread = new Thread(() -> {
			try {
				SwingUtilities.invokeAndWait(() -> {
					final JDialog modal = new JDialog((JFrame) null,
						"Existing Modal Dialog Test",
						Dialog.ModalityType.APPLICATION_MODAL);
					final JPanel panel = new JPanel();
					final JTextField field = new JTextField("before", 12);
					final JButton close = new JButton("Done");
					close.addActionListener(e -> modal.dispose());
					panel.add(field);
					panel.add(close);
					modal.add(panel);
					modal.pack();
					dialogHolder[0] = modal;
					fieldHolder[0] = field;
					SwingUtilities.invokeLater(dialogShown::countDown);
					modal.setVisible(true);
				});
			}
			catch (final Exception e) {
				throw new RuntimeException(e);
			}
		});
		modalThread.setDaemon(true);
		modalThread.start();
		assertTrue(dialogShown.await(5, TimeUnit.SECONDS));
		try {
			final UiToolPlugin plugin = new UiToolPlugin();
			final String className = JDialog.class.getName();
			final JsonObject controls = JsonParser.parseString(plugin.readControls(
				"Existing Modal Dialog Test", className)).getAsJsonObject();
			final String fieldPath = controlPathByRole(controls, "text_field");

			final JsonObject result = JsonParser.parseString(plugin
				.interactWithControl("Existing Modal Dialog Test", className, fieldPath,
					"set_text", "after", null, null)).getAsJsonObject();
			assertEquals("completed", result.get("status").getAsString());
			assertEquals("after", fieldHolder[0].getText());
		}
		finally {
			if (dialogHolder[0] != null) {
				SwingUtilities.invokeAndWait(() -> dialogHolder[0].dispose());
			}
			modalThread.join(5000);
		}
	}

	@Test(timeout = 10000)
	public void interactReturnsWaitExpiredWhenActionExceedsWait()
		throws Exception
	{
		assumeFalse(GraphicsEnvironment.isHeadless());
		final JFrame[] holder = new JFrame[1];
		final CountDownLatch releaseAction = new CountDownLatch(1);
		SwingUtilities.invokeAndWait(() -> {
			final JFrame frame = new JFrame("Slow Interaction Frame Test");
			final JButton slow = new JButton("Run Slow");
			slow.addActionListener(e -> {
				try {
					releaseAction.await(5, TimeUnit.SECONDS);
				}
				catch (final InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
			});
			frame.add(slow);
			frame.pack();
			frame.setVisible(true);
			holder[0] = frame;
		});
		try {
			final UiToolPlugin plugin = new UiToolPlugin(100);
			final String className = JFrame.class.getName();
			final JsonObject controls = JsonParser.parseString(plugin.readControls(
				"Slow Interaction Frame Test", className)).getAsJsonObject();
			final String buttonPath = controlPath(controls, "Run Slow");

			final JsonObject expired = JsonParser.parseString(plugin
				.interactWithControl("Slow Interaction Frame Test", className,
					buttonPath, "click", null, null, null)).getAsJsonObject();
			assertEquals("running", expired.get("status").getAsString());
			assertTrue(expired.get("wait_expired").getAsBoolean());
			final String runID = expired.get("run_id").getAsString();

			releaseAction.countDown();
			final JsonObject completed = awaitStatus(() -> plugin
				.interactWithControlStatus(runID));
			assertEquals("completed", completed.get("status").getAsString());
			assertFalse(completed.has("wait_expired"));
		}
		finally {
			releaseAction.countDown();
			SwingUtilities.invokeAndWait(() -> holder[0].dispose());
		}
	}

	@Test
	public void visibleDialogsOmitAnonymousAndHiddenButtons() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		final JDialog[] holder = new JDialog[1];
		SwingUtilities.invokeAndWait(() -> {
			final JDialog dialog = new JDialog();
			dialog.setTitle("Dialog Button Filter Test");
			final JPanel panel = new JPanel();
			panel.add(new JButton("OK"));
			panel.add(new JButton());
			final JButton hidden = new JButton("Hidden");
			hidden.setVisible(false);
			panel.add(hidden);
			dialog.add(panel);
			dialog.pack();
			dialog.setVisible(true);
			holder[0] = dialog;
		});
		try {
			final AWTDialogUtils.DialogInfo info = AWTDialogUtils.getVisibleDialogs()
				.stream().filter(d -> "Dialog Button Filter Test".equals(d.getTitle()))
				.findFirst().orElseThrow();
			assertEquals(1, info.getButtons().size());
			assertEquals("OK", info.getButtons().get(0).getText());
		}
		finally {
			SwingUtilities.invokeAndWait(() -> holder[0].dispose());
		}
	}

	private static void assertPrivacyDisabled(final List<Content> result) {
		assertEquals(1, result.size());
		assertTrue(result.get(0) instanceof TextContent);
		assertEquals("{\"error\":\"" + ImageRenderingService
			.PIXEL_SHARING_DISABLED_MESSAGE + "\"}", ((TextContent) result.get(0)).text());
	}

	private static ImageRenderingService disabledImageRenderingService() {
		return (ImageRenderingService) Proxy.newProxyInstance(ImageRenderingService.class
			.getClassLoader(), new Class<?>[] { ImageRenderingService.class }, (proxy, method,
				arguments) -> {
					if ("isPixelSharingAllowed".equals(method.getName())) return false;
					throw new UnsupportedOperationException(method.getName());
				});
	}

		private static String controlPath(final JsonObject controls, final String label) {
			for (final JsonElement element : controls.getAsJsonArray("controls")) {
				final JsonObject control = element.getAsJsonObject();
				if (control.has("text") && label.equals(control.get("text")
					.getAsString())) return control.get("component_path").getAsString();
			}
			throw new AssertionError("No control found with label: " + label);
		}

		private static String controlPathByRole(final JsonObject controls,
			final String role)
		{
			for (final JsonElement element : controls.getAsJsonArray("controls")) {
				final JsonObject control = element.getAsJsonObject();
				if (role.equals(control.get("role").getAsString())) return control.get(
					"component_path").getAsString();
			}
			throw new AssertionError("No control found with role: " + role);
		}

		private static JsonObject awaitStatus(final Supplier<String> poller)
			throws InterruptedException
		{
			final long deadline = System.nanoTime() + 5_000_000_000L;
			JsonObject status;
			do {
				status = JsonParser.parseString(poller.get()).getAsJsonObject();
				final String state = status.get("status").getAsString();
				if ("completed".equals(state) || "failed".equals(state)) return status;
				Thread.sleep(10);
			}
			while (System.nanoTime() < deadline);
			return status;
		}

		private static BlankTitleDialog createVisibleBlankTitleDialog() throws Exception {
			final BlankTitleDialog[] result = new BlankTitleDialog[1];
			SwingUtilities.invokeAndWait(() -> {
				result[0] = new BlankTitleDialog();
				result[0].setVisible(true);
			});
			return result[0];
		}

		private static final class BlankTitleDialog extends JDialog {

			private static final long serialVersionUID = 1L;

			BlankTitleDialog() {
				setTitle("");
				final JButton button = new JButton("Acknowledge");
				button.addActionListener(event -> dispose());
				add(button);
				pack();
			}
		}
}
