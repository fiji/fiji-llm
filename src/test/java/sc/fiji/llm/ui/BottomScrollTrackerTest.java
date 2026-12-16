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

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.util.function.BooleanSupplier;

import javax.swing.BoundedRangeModel;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;

import org.junit.Test;

import net.miginfocom.swing.MigLayout;

public class BottomScrollTrackerTest {

	private static final long TIMEOUT_MS = 5_000;

	@Test
	public void followsContentGrowthAcrossInitialOverflowAndLaterPasses()
		throws Exception
	{
		SwingUtilities.invokeAndWait(() -> {
			final JPanel content = new JPanel();
			content.setPreferredSize(new Dimension(600, 300));
			final JScrollPane scrollPane = new ChatMessagePanel.EdtScrollPane(
				content);
			final BottomScrollTracker tracker = new BottomScrollTracker(scrollPane);
			scrollPane.setSize(600, 400);
			settleLayout(scrollPane);

			final JScrollBar bar = scrollPane.getVerticalScrollBar();
			assertTrue(tracker.isFollowingBottom());
			assertEquals(0, bar.getValue());

			content.setPreferredSize(new Dimension(600, 700));
			settleLayout(scrollPane);
			assertAtBottom(bar);

			content.setPreferredSize(new Dimension(600, 960));
			settleLayout(scrollPane);
			assertAtBottom(bar);
			assertTrue(tracker.isFollowingBottom());
		});
	}

	@Test
	public void pausesWhenUserScrollsUpAndResumesAtBottomOrExplicitFollow()
		throws Exception
	{
		SwingUtilities.invokeAndWait(() -> {
			final JPanel content = new JPanel();
			content.setPreferredSize(new Dimension(600, 800));
			final JScrollPane scrollPane = new ChatMessagePanel.EdtScrollPane(
				content);
			final BottomScrollTracker tracker = new BottomScrollTracker(scrollPane);
			scrollPane.setSize(600, 400);
			settleLayout(scrollPane);

			final JScrollBar bar = scrollPane.getVerticalScrollBar();
			assertAtBottom(bar);

			bar.setValue(100);
			assertFalse(tracker.isFollowingBottom());

			content.setPreferredSize(new Dimension(600, 1100));
			settleLayout(scrollPane);
			assertEquals(100, bar.getValue());
			assertFalse(tracker.isFollowingBottom());

			bar.setValue(bar.getMaximum() - bar.getVisibleAmount());
			assertTrue(tracker.isFollowingBottom());
			content.setPreferredSize(new Dimension(600, 1300));
			settleLayout(scrollPane);
			assertAtBottom(bar);

			bar.setValue(50);
			assertFalse(tracker.isFollowingBottom());
			tracker.followBottom();
			assertTrue(tracker.isFollowingBottom());
			assertAtBottom(bar);
		});
	}

	@Test
	public void doesNotMoveScrollBarWhileUserIsDraggingThumb() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			final JPanel content = new JPanel();
			content.setPreferredSize(new Dimension(600, 800));
			final JScrollPane scrollPane = new ChatMessagePanel.EdtScrollPane(
				content);
			final BottomScrollTracker tracker = new BottomScrollTracker(scrollPane);
			scrollPane.setSize(600, 400);
			settleLayout(scrollPane);

			final BoundedRangeModel model = scrollPane.getVerticalScrollBar()
				.getModel();
			final int positionBeforeDrag = model.getValue();
			model.setValueIsAdjusting(true);

			content.setPreferredSize(new Dimension(600, 1050));
			settleLayout(scrollPane);
			assertEquals(positionBeforeDrag, model.getValue());

			model.setValueIsAdjusting(false);
			assertFalse(tracker.isFollowingBottom());
		});
	}

	@Test
	public void followsViewportShrinkWhenPinnedToBottom() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			final JPanel content = new JPanel();
			content.setPreferredSize(new Dimension(600, 800));
			final JScrollPane scrollPane = new ChatMessagePanel.EdtScrollPane(
				content);
			final BottomScrollTracker tracker = new BottomScrollTracker(scrollPane);
			scrollPane.setSize(600, 400);
			settleLayout(scrollPane);
			assertAtBottom(scrollPane.getVerticalScrollBar());

			scrollPane.setSize(600, 260);
			settleLayout(scrollPane);
			assertAtBottom(scrollPane.getVerticalScrollBar());
			assertTrue(tracker.isFollowingBottom());
		});
	}

	@Test
	public void followsRealChatMessagePanelGrowthWhenThinkingExpands()
		throws Exception
	{
		final JScrollPane[] scrollPaneHolder = new JScrollPane[1];
		final ChatMessagePanel[] assistantHolder = new ChatMessagePanel[1];
		final int[] initialMaxHolder = new int[1];
		SwingUtilities.invokeAndWait(() -> {
			final JPanel chatPanel = new JPanel(new MigLayout(
				"fillx, wrap, insets 0", "[grow,fill]", "[grow][][]"));
			final JPanel glue = new JPanel();
			glue.setOpaque(false);
			chatPanel.add(glue, "pushy, growy");

			final StringBuilder longReply = new StringBuilder();
			for (int i = 1; i <= 16; i++) {
				longReply.append("- Line ").append(i).append(
					" filling the initial chat viewport height.\n");
			}
			chatPanel.add(new ChatMessagePanel(ChatMessagePanel.MessageType.USER,
				"First prompt", 14f), "growx");
			chatPanel.add(new ChatMessagePanel(ChatMessagePanel.MessageType.ASSISTANT,
				longReply.toString(), 14f), "growx");
			chatPanel.add(new ChatMessagePanel(ChatMessagePanel.MessageType.USER,
				"Second prompt", 14f), "growx");

			final ChatMessagePanel streaming = new ChatMessagePanel(
				ChatMessagePanel.MessageType.ASSISTANT, "", 14f);
			streaming.startWorking();
			chatPanel.add(streaming, "growx");

			final JScrollPane scrollPane = new ChatMessagePanel.EdtScrollPane(
				chatPanel);
			new BottomScrollTracker(scrollPane);
			scrollPane.setSize(700, 360);
			settleLayout(scrollPane);

			final int initialMax = scrollPane.getVerticalScrollBar().getMaximum();
			assertAtBottom(scrollPane.getVerticalScrollBar());

			for (int i = 1; i <= 12; i++) {
				streaming.appendThinking("Reasoning paragraph " + i +
					" expanding the live activity log.\n\n");
			}
			scrollPaneHolder[0] = scrollPane;
			assistantHolder[0] = streaming;
			initialMaxHolder[0] = initialMax;
			assertTrue(initialMax > scrollPane.getVerticalScrollBar()
				.getVisibleAmount());
		});

		waitUntil("ActivityLog renders thinking text", () -> isThinkingRendered(
			assistantHolder[0], "Reasoning paragraph 12"));

		SwingUtilities.invokeAndWait(() -> {
			settleLayout(scrollPaneHolder[0]);
			final JScrollBar bar = scrollPaneHolder[0].getVerticalScrollBar();
			assertTrue("Expected thinking expansion to increase scroll maximum " +
				"(before=" + initialMaxHolder[0] + ", after=" + bar.getMaximum() + ")",
				bar.getMaximum() > initialMaxHolder[0] + 100);
			assertAtBottom(bar);
			assistantHolder[0].finishWorking();
		});
	}

	private static boolean isThinkingRendered(final ChatMessagePanel panel,
		final String marker)
	{
		final boolean[] rendered = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				final ActivityLog log = findFirst(panel, ActivityLog.class);
				if (log == null) return;
				final JTextPane details = findFirst(log, JTextPane.class);
				rendered[0] = details != null && details.getText().contains(marker);
			});
		}
		catch (final Exception e) {
			return false;
		}
		return rendered[0];
	}

	private static void waitUntil(final String description,
		final BooleanSupplier condition) throws Exception
	{
		final long deadline = System.currentTimeMillis() + TIMEOUT_MS;
		while (System.currentTimeMillis() < deadline) {
			if (condition.getAsBoolean()) return;
			Thread.sleep(25);
		}
		assertTrue("Timed out waiting for: " + description, condition
			.getAsBoolean());
	}

	private static void settleLayout(final JScrollPane scrollPane) {
		int previousMax = -1;
		int stablePasses = 0;
		for (int pass = 0; pass < 8; pass++) {
			layoutTree(scrollPane);
			final int currentMax = scrollPane.getVerticalScrollBar().getMaximum();
			if (currentMax == previousMax) {
				stablePasses++;
				if (stablePasses >= 2) return;
			}
			else {
				stablePasses = 0;
				previousMax = currentMax;
			}
		}
	}

	private static void layoutTree(final Container container) {
		container.invalidate();
		container.doLayout();
		for (final Component child : container.getComponents()) {
			if (child instanceof Container nested) {
				layoutTree(nested);
			}
		}
	}

	private static <T extends Component> T findFirst(final Container root,
		final Class<T> type)
	{
		for (final Component child : root.getComponents()) {
			if (type.isInstance(child)) return type.cast(child);
			if (child instanceof Container nested) {
				final T match = findFirst(nested, type);
				if (match != null) return match;
			}
		}
		return null;
	}

	private static void assertAtBottom(final JScrollBar bar) {
		assertTrue("Expected scrollbar at bottom (value=" + bar.getValue() +
			", extent=" + bar.getVisibleAmount() + ", max=" + bar.getMaximum() + ")",
			bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 4);
	}
}
