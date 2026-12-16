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

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Insets;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextPane;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;

import net.miginfocom.swing.MigLayout;
import sc.fiji.llm.chat.ActivityRecord;
import sc.fiji.llm.chat.ActivityRecord.Step;

/**
 * A collapsible view of an {@link ActivityRecord}: what the assistant did while producing a response:
 * its thinking and each tool call with arguments, outcome, and result. Live
 * activity is expanded while a response is in progress; completed activity is
 * collapsed so it does not distract from the response itself. Must be used on
 * the EDT.
 */
public class ActivityLog extends JPanel {

	private static final int MAX_DETAILS_HEIGHT = 240;
	private static final int RENDER_DELAY_MS = 250;
	private static final int CODE_LINE_LENGTH = 50;
	private static final String EXPANDED = "▾";
	private static final String COLLAPSED = "▸";

	private ActivityRecord record = new ActivityRecord();
	private final JButton toggle;
	private final JTextPane details;
	private final JScrollPane detailsScroll;
	private final Timer renderTimer;
	private final boolean arrowsSupported;
	private final float toggleFontSize;
	private final float detailsFontSize;
	private boolean expanded = true;
	private boolean finished;
	private Runnable onCompletedExpand;

	public ActivityLog(final float fontSize) {
		super(new MigLayout("insets 0, wrap 1, hidemode 3, fillx", "[grow, fill]",
			""));
		setOpaque(false);
		toggleFontSize = fontSize - 1;
		detailsFontSize = fontSize - 2;

		toggle = new JButton();
		styleToggle(ChatMessagePanel.uiBackground());
		toggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		toggle.setToolTipText("Show or hide what the assistant did");
		toggle.addActionListener(e -> {
			if (finished && !expanded && onCompletedExpand != null) {
				onCompletedExpand.run();
			}
			setExpanded(!expanded);
		});
		arrowsSupported = toggle.getFont().canDisplayUpTo(EXPANDED +
			COLLAPSED) == -1;

		details = createDetailsPane(fontSize - 2);
		detailsScroll = new ChatMessagePanel.EdtScrollPane(details,
			ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
			ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER)
		{

			@Override
			public Dimension getPreferredSize() {
				final Dimension size = super.getPreferredSize();
				final int width = getViewport().getWidth();
				if (width > 0) {
					// Measure the wrapped height at the actual width.
					details.setSize(width, Short.MAX_VALUE);
					final Insets insets = getInsets();
					size.height = details.getPreferredSize().height + insets.top +
						insets.bottom;
				}
				size.height = Math.min(size.height, MAX_DETAILS_HEIGHT);
				return size;
			}
		};
		detailsScroll.setBorder(BorderFactory.createMatteBorder(0, 2, 0, 0,
			ChatMessagePanel.blend(ChatMessagePanel.uiBackground(), ChatMessagePanel
				.accentColor(ChatMessagePanel.MessageType.ASSISTANT), 0.70f)));
		detailsScroll.setOpaque(false);
		detailsScroll.getViewport().setOpaque(false);
		detailsScroll.setVisible(expanded);

		renderTimer = new Timer(RENDER_DELAY_MS, e -> render());
		renderTimer.setRepeats(false);

		add(toggle);
		add(detailsScroll, "gapleft 4");
		setVisible(false);
		updateToggle();
	}

	@Override
	public void updateUI() {
		if (!SwingUtilities.isEventDispatchThread()) {
			SwingUtilities.invokeLater(this::updateUI);
			return;
		}
		super.updateUI();
		if (toggle == null || details == null || detailsScroll == null) return;
		SwingUtilities.invokeLater(this::refreshLookAndFeel);
	}

	private void refreshLookAndFeel() {
		if (toggle == null || details == null || detailsScroll == null) return;
		final Color background = ChatMessagePanel.uiBackground();
		styleToggle(background);
		detailsScroll.setBorder(BorderFactory.createMatteBorder(0, 2, 0, 0,
			ChatMessagePanel.blend(background, ChatMessagePanel.accentColor(
				ChatMessagePanel.MessageType.ASSISTANT), 0.70f)));
		if (details.getEditorKit() instanceof HTMLEditorKit kit) {
			applyDetailsStyles(kit.getStyleSheet());
			details.setText(details.getText());
		}
		repaint();
	}

	private void styleToggle(final Color background) {
		toggle.setFont(toggle.getFont().deriveFont(Font.PLAIN, toggleFontSize));
		toggle.setForeground(ChatMessagePanel.readableTextColor(background));
		toggle.setHorizontalAlignment(SwingConstants.LEFT);
		toggle.setBorderPainted(false);
		toggle.setContentAreaFilled(false);
		toggle.setOpaque(false);
		toggle.setBorder(BorderFactory.createEmptyBorder());
		toggle.setMargin(new Insets(0, 0, 0, 0));
	}

	/** @see ActivityRecord#appendThinking(String) */
	public void appendThinking(final String text) {
		record.appendThinking(text);
		changed();
	}

	/** @see ActivityRecord#toolStarted(String, String) */
	public void toolStarted(final String name, final String arguments) {
		record.toolStarted(name, arguments);
		changed();
	}

	/** @see ActivityRecord#toolFinished(String, boolean, long, String) */
	public void toolFinished(final String name, final boolean failed,
		final long millis, final String result)
	{
		record.toolFinished(name, failed, millis, result);
		changed();
	}

	/** Marks the response as complete, summarizing the activity. */
	public void finish(final long seconds) {
		finished = true;
		record.setElapsedSeconds(seconds);
		render();
		setExpanded(false);
	}

	public boolean isEmpty() {
		return record.isEmpty();
	}

	/** @return the recorded activity */
	public ActivityRecord getRecord() {
		return record;
	}

	/** Shows a previously recorded, completed activity, collapsed. */
	public void showRecord(final ActivityRecord completed) {
		record = completed;
		finished = true;
		setVisible(!record.isEmpty());
		setExpanded(false);
	}

	void setOnCompletedExpand(final Runnable onCompletedExpand) {
		this.onCompletedExpand = onCompletedExpand;
	}

	/** @return a short summary, such as "Thoughts and 2 tool uses (12s)" */
	String summary() {
		final List<Step> steps = record.getSteps();
		final long toolCount = steps.stream().filter(s -> !s.isThinking()).count();
		final long failures = steps.stream().filter(Step::isFailed).count();
		final boolean thought = steps.stream().anyMatch(Step::isThinking);
		final StringBuilder sb = new StringBuilder();
		if (thought) sb.append("Thoughts");
		if (toolCount > 0) {
			sb.append(thought ? " and " : "").append(toolCount).append(toolCount == 1
				? " tool use" : " tool uses");
			if (failures > 0) sb.append(", ").append(failures).append(" failed");
		}
		if (finished) sb.append(" (").append(record.getElapsedSeconds()).append("s)");
		return sb.toString();
	}

	private void setExpanded(final boolean expand) {
		expanded = expand;
		detailsScroll.setVisible(expand);
		updateToggle();
		if (expand) render();
		revalidateBubble();
	}

	private void changed() {
		setVisible(true);
		updateToggle();
		if (expanded && !renderTimer.isRunning()) renderTimer.start();
	}

	private void updateToggle() {
		final String arrow = arrowsSupported ? (expanded ? EXPANDED : COLLAPSED)
			: (expanded ? "[-]" : "[+]");
		toggle.setText(arrow + " " + summary());
	}

	private void render() {
		if (!expanded) return;
		details.setText(ChatMessagePanel.renderMarkdownToSafeHtml(toMarkdown()));
		revalidateBubble();
		// Follow new activity while the response is in progress.
		if (!finished) {
			SwingUtilities.invokeLater(() -> detailsScroll.getVerticalScrollBar()
				.setValue(detailsScroll.getVerticalScrollBar().getMaximum()));
		}
	}

	String toMarkdown() {
		final StringBuilder md = new StringBuilder();
		for (final Step step : record.getSteps()) {
			if (step.isThinking()) {
				md.append("**Thinking**\n\n").append(step.getText()).append("\n\n");
				continue;
			}
			md.append("**Tool** `").append(step.getTool()).append("` ");
			if (!step.isFinished()) md.append("*running*");
			else md.append(step.isFailed() ? "*failed* after " : "*done* in ").append(
				step.getMillis()).append(" ms");
			md.append("\n\n");
			appendCode(md, step.getArguments());
			if (step.isFinished()) appendCode(md, step.getText());
		}
		return md.toString();
	}

	private static void appendCode(final StringBuilder md, final String text) {
		if (text == null || text.isBlank()) return;
		// Note: tildes, since ChatMessagePanel splits backtick runs mid-line.
		md.append("~~~~\n").append(hardWrap(text.strip())).append("\n~~~~\n\n");
	}

	/**
	 * Breaks long lines, since Swing HTML cannot wrap preformatted text and
	 * tool arguments and results are often single-line JSON.
	 */
	static String hardWrap(final String text) {
		final StringBuilder sb = new StringBuilder();
		for (final String line : text.split("\n", -1)) {
			if (sb.length() > 0) sb.append("\n");
			for (int i = 0; i < line.length(); i += CODE_LINE_LENGTH) {
				if (i > 0) sb.append("\n");
				sb.append(line, i, Math.min(line.length(), i + CODE_LINE_LENGTH));
			}
		}
		return sb.toString();
	}

	private void revalidateBubble() {
		revalidateParent();
		// Note: again after layout, since the wrapped height depends on the width.
		SwingUtilities.invokeLater(this::revalidateParent);
	}

	private void revalidateParent() {
		// Note: revalidating the scroll pane invalidates it and every ancestor.
		detailsScroll.revalidate();
		revalidate();
		repaint();
	}

	private JTextPane createDetailsPane(final float fontSize) {
		final JTextPane pane = new ChatMessagePanel.EdtTextPane() {

			// Note: always wrap prose, even when a code line is wider than the view.
			@Override
			public boolean getScrollableTracksViewportWidth() {
				return true;
			}
		};
		pane.setEditable(false);
		pane.setOpaque(false);
		final HTMLEditorKit kit = new HTMLEditorKit();
		pane.setEditorKit(kit);
		pane.setContentType("text/html");
		applyDetailsStyles(kit.getStyleSheet());
		return pane;
	}

	private void applyDetailsStyles(final StyleSheet styleSheet) {
		final Color background = ChatMessagePanel.uiBackground();
		final Color textColor = ChatMessagePanel.readableTextColor(background);
		final Color codeBackground = ChatMessagePanel.blend(background, textColor,
			0.10f);
		final Color codeBorder = ChatMessagePanel.blend(background, textColor, 0.35f);
		styleSheet.addRule("body { font-family: Dialog, Arial, sans-serif; font-size: " +
			(int) detailsFontSize + "px; color: " + ChatMessagePanel.cssColor(
				textColor) + "; margin: 2px 4px; }");
		styleSheet.addRule("pre { font-family: monospace; background: " +
			ChatMessagePanel.cssColor(codeBackground) + "; border: 1px solid " +
			ChatMessagePanel.cssColor(codeBorder) + "; padding: 4px; }");
		styleSheet.addRule("code { font-family: monospace; }");
		styleSheet.addRule("p { margin-top: 1px; margin-bottom: 3px; }");
	}

}
