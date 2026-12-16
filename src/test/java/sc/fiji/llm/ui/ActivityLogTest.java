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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.Insets;

import javax.swing.JButton;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

import org.junit.Test;

import sc.fiji.llm.chat.ActivityRecord;

public class ActivityLogTest {

	@Test
	public void testHardWrapBreaksLongLines() {
		final String wrapped = ActivityLog.hardWrap("x".repeat(110) + "\nshort");
		assertEquals("x".repeat(50) + "\n" + "x".repeat(50) + "\n" + "x".repeat(10) +
			"\nshort", wrapped);
	}

	@Test
	public void testToggleButtonIsAccessibleAndExpandsDetails() throws Exception {
		final JButton[] toggleHolder = new JButton[1];
		SwingUtilities.invokeAndWait(() -> {
			final ActivityLog log = new ActivityLog(13f);
			final ActivityRecord record = new ActivityRecord();
			record.toolStarted("fiji_image_list", "{}");
			record.toolFinished("fiji_image_list", false, 15, "{\"count\":1}");
			record.setElapsedSeconds(2);
			log.showRecord(record);

			final JButton toggle = findChild(log, JButton.class);
			final JScrollPane detailsScroll = findChild(log, JScrollPane.class);
			assertNotNull("ActivityLog toggle must be a JButton", toggle);
			assertNotNull("ActivityLog details scroll pane must exist", detailsScroll);
			assertTrue(toggle.isFocusable());
			assertFalse(toggle.isBorderPainted());
			assertFalse(toggle.isContentAreaFilled());
			assertFalse(toggle.isOpaque());
			assertEquals(SwingConstants.LEFT, toggle.getHorizontalAlignment());
			assertEquals(new Insets(0, 0, 0, 0), toggle.getInsets());
			assertEquals(Font.PLAIN, toggle.getFont().getStyle());
			assertEquals(12f, toggle.getFont().getSize2D(), 0.01f);
			assertTrue(toggle.getText().contains("1 tool use (2s)"));
			assertFalse(detailsScroll.isVisible());

			final AWTDialogUtils.ControlInfo control = AWTDialogUtils.describeControl(
				toggle, "root/child[0]");
			assertNotNull(control);
			assertEquals("button", control.getRole());
			assertEquals(toggle.getText(), control.getText());

			final String collapsedText = toggle.getText();
			toggle.doClick();
			assertTrue(detailsScroll.isVisible());
			assertFalse(collapsedText.equals(toggle.getText()));

			toggle.doClick();
			assertFalse(detailsScroll.isVisible());
			assertEquals(collapsedText, toggle.getText());

			SwingUtilities.updateComponentTreeUI(log);
			toggleHolder[0] = toggle;
		});
		flushEdt();
		SwingUtilities.invokeAndWait(() -> {
			final JButton toggle = toggleHolder[0];
			assertFalse(toggle.isBorderPainted());
			assertFalse(toggle.isContentAreaFilled());
			assertFalse(toggle.isOpaque());
			assertEquals(SwingConstants.LEFT, toggle.getHorizontalAlignment());
			assertEquals(new Insets(0, 0, 0, 0), toggle.getInsets());
			assertEquals(Font.PLAIN, toggle.getFont().getStyle());
			assertEquals(12f, toggle.getFont().getSize2D(), 0.01f);
		});
	}

	@Test
	public void testOnCompletedExpandFiresOnlyWhenExpandingCompletedLog()
		throws Exception
	{
		final int[] calls = { 0 };
		SwingUtilities.invokeAndWait(() -> {
			final ActivityLog log = new ActivityLog(13f);
			log.setOnCompletedExpand(() -> calls[0]++);
			final JButton toggle = findChild(log, JButton.class);

			log.appendThinking("Live thinking");
			toggle.doClick();
			toggle.doClick();
			assertEquals(0, calls[0]);

			log.finish(1);
			assertEquals(0, calls[0]);

			toggle.doClick();
			assertEquals(1, calls[0]);

			toggle.doClick();
			assertEquals(1, calls[0]);
		});
	}

	private static void flushEdt() throws Exception {
		SwingUtilities.invokeAndWait(() -> {});
	}

	private static <T extends Component> T findChild(final Container container,
		final Class<T> type)
	{
		for (final Component child : container.getComponents()) {
			if (type.isInstance(child)) return type.cast(child);
			if (child instanceof Container nested) {
				final T match = findChild(nested, type);
				if (match != null) return match;
			}
		}
		return null;
	}
}
