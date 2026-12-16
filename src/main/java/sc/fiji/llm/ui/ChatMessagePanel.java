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
import java.awt.Component;
import java.awt.Container;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URISyntaxException;
import java.net.URL;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.Consumer;

import javax.swing.ImageIcon;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.AbstractBorder;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.Document;
import javax.swing.text.Element;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;

import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;

import com.vladsch.flexmark.ext.autolink.AutolinkExtension;
import com.vladsch.flexmark.ext.emoji.EmojiExtension;
import com.vladsch.flexmark.ext.gfm.strikethrough.StrikethroughExtension;
import com.vladsch.flexmark.ext.gfm.tasklist.TaskListExtension;
import com.vladsch.flexmark.ext.tables.TablesExtension;
import com.vladsch.flexmark.html.HtmlRenderer;
import com.vladsch.flexmark.parser.Parser;
import com.vladsch.flexmark.util.data.MutableDataSet;

import net.miginfocom.swing.MigLayout;
import sc.fiji.llm.chat.ActivityRecord;

/**
 * A custom panel for displaying a single chat message with icon and styled
 * bubble.
 */
public class ChatMessagePanel extends JPanel {

	static final String PROMPT_LINK = "https://fiji-chat.invalid/prompt";
	static final String TOUR_LINK = "https://fiji-chat.invalid/tour";

	private static final int ICON_SIZE = 32;
	private static final int ICON_GAP = 4;
	private static final int MARGIN = 10;
	private static final int BUBBLE_PADDING = 8;
	private static final int BUBBLE_HORIZONTAL_PADDING = 12;
	private static final int BUBBLE_BORDER_RADIUS = 12;
	private static final int BORDER_WIDTH = 2;
	private static final int RESERVED_WIDTH_BUFFER = (2 * ICON_SIZE) +
		BUBBLE_PADDING + BUBBLE_HORIZONTAL_PADDING;
	private static final int MIN_AVAILABLE_WIDTH = 200;
	private static final int DEFAULT_AVAILABLE_WIDTH = 600;
	private static final Color USER_ACCENT = new Color(213, 94, 0);
	private static final Color ASSISTANT_ACCENT = new Color(0, 114, 178);
	private static final Color SYSTEM_ACCENT = new Color(190, 145, 20);
	private static final Color ERROR_ACCENT = new Color(190, 55, 55);
	private final float textFontSize;
	private JTextPane textPane;
	private JPanel messageBubble;
	private JLabel iconLabel;
	private MessageType messageType;
	private String renderedHtml;
	private final Consumer<String> promptLinkHandler;
	private final Runnable tourLinkHandler;
	private final StringBuilder rawMarkdown;
	private ActivityLog activityLog;
	private ThinkingIndicator indicator;

	// Flexmark parser/renderer configured for common GFM extensions used by LLMs
	private static final Parser MARKDOWN_PARSER;
	private static final HtmlRenderer MARKDOWN_RENDERER;

	static {
		final MutableDataSet options = new MutableDataSet();
		options.set(Parser.EXTENSIONS, Arrays.asList(EmojiExtension.create(),
			TablesExtension.create(), StrikethroughExtension.create(),
			TaskListExtension.create(), AutolinkExtension.create()));
		MARKDOWN_PARSER = Parser.builder(options).build();
		MARKDOWN_RENDERER = HtmlRenderer.builder(options).build();
	}

	public enum MessageType {
			USER, ASSISTANT, SYSTEM, ERROR
	}

	static class EdtTextPane extends JTextPane {

		@Override
		public void updateUI() {
			updateUIOnEdt(() -> {
				super.updateUI();
				setCaret(new FocusOnlyScrollCaret());
			});
		}
	}

	private static final class FocusOnlyScrollCaret extends DefaultCaret {

		FocusOnlyScrollCaret() {
			setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
		}

		@Override
		protected void adjustVisibility(final Rectangle nloc) {
			final Component component = getComponent();
			if (component != null && component.isFocusOwner()) {
				super.adjustVisibility(nloc);
			}
		}
	}

	static class EdtScrollBar extends JScrollBar {

		EdtScrollBar(final int orientation) {
			super(orientation);
		}

		@Override
		public void updateUI() {
			updateUIOnEdt(() -> super.updateUI());
		}
	}

	static class EdtScrollPane extends JScrollPane {

		EdtScrollPane() {
			super();
		}

		EdtScrollPane(final Component view) {
			super(view);
		}

		EdtScrollPane(final Component view, final int vsbPolicy,
			final int hsbPolicy)
		{
			super(view, vsbPolicy, hsbPolicy);
		}

		@Override
		public JScrollBar createVerticalScrollBar() {
			return new EdtScrollBar(JScrollBar.VERTICAL);
		}

		@Override
		public JScrollBar createHorizontalScrollBar() {
			return new EdtScrollBar(JScrollBar.HORIZONTAL);
		}

		@Override
		public void updateUI() {
			updateUIOnEdt(() -> super.updateUI());
		}
	}

	private static void updateUIOnEdt(final Runnable update) {
		if (SwingUtilities.isEventDispatchThread()) {
			update.run();
			return;
		}
		try {
			SwingUtilities.invokeAndWait(update);
		}
		catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		catch (final InvocationTargetException e) {
			throw new RuntimeException(e.getCause());
		}
	}

	public ChatMessagePanel(final MessageType type, final String message) {
		this(type, message, 13f);
	}

	public ChatMessagePanel(final MessageType type, final String message,
		final float fontSize)
	{
		this(type, message, fontSize, null);
	}

	ChatMessagePanel(final MessageType type, final String message,
		final float fontSize, final Consumer<String> promptLinkHandler)
	{
		this(type, message, fontSize, promptLinkHandler, null);
	}

	ChatMessagePanel(final MessageType type, final String message,
		final float fontSize, final Consumer<String> promptLinkHandler,
		final Runnable tourLinkHandler)
	{
		this.textFontSize = fontSize;
		this.promptLinkHandler = promptLinkHandler;
		this.tourLinkHandler = tourLinkHandler;
		this.rawMarkdown = new StringBuilder(message == null ? "" : message);
		this.messageType = type;
		setLayout(new MigLayout("insets 0 0 0 0, fillx", "", "[]"));
		setOpaque(false);

		messageBubble = createMessageBubble(type);
		iconLabel = createIcon(type);

		layoutComponents(type, messageBubble, iconLabel);
	}

	@Override
	public void updateUI() {
		if (!SwingUtilities.isEventDispatchThread()) {
			SwingUtilities.invokeLater(this::updateUI);
			return;
		}
		super.updateUI();
		if (messageBubble == null || textPane == null) return;
		SwingUtilities.invokeLater(this::refreshLookAndFeel);
	}

	private void refreshLookAndFeel() {
		if (messageBubble == null || textPane == null) return;
		applyBubbleStyle(messageBubble, messageType);
		if (iconLabel != null && iconLabel.isOpaque()) {
			iconLabel.setBackground(getIconBackground());
		}
		final Color textColor = getTextColor(getBackgroundColor(messageType));
		textPane.setForeground(textColor);
		if (indicator != null) {
			indicator.setForeground(textColor);
		}
		if (textPane.getEditorKit() instanceof HTMLEditorKit kit) {
			applyTextPaneStyles(kit.getStyleSheet(), messageType);
			if (renderedHtml != null) textPane.setText(renderedHtml);
		}
		repaint();
	}

	private void layoutComponents(final MessageType type, final JPanel bubble, final JLabel iconLabel) {
		switch (type) {
			case USER -> layoutUserMessage(bubble, iconLabel);
			case ASSISTANT -> layoutAssistantMessage(bubble, iconLabel);
			case SYSTEM, ERROR -> add(bubble, "align center");
		}
	}

	private void layoutUserMessage(final JPanel bubble, final JLabel iconLabel) {
		final JPanel pusher = createInvisibleSpacer();
		add(pusher, "pushx");
		add(bubble, "aligny bottom");
		add(iconLabel, "aligny bottom, gapleft " + MARGIN + ", gapright " + MARGIN +
			", gapbottom " + ICON_GAP);
	}

	private void layoutAssistantMessage(final JPanel bubble,
		final JLabel iconLabel)
	{
		final JPanel pusher = createInvisibleSpacer();
		add(iconLabel, "aligny bottom, gapleft " + MARGIN + ", gapright " + MARGIN +
			", gapbottom " + ICON_GAP);
		add(bubble, "aligny bottom");
		add(pusher, "pushx");
	}

	private JPanel createInvisibleSpacer() {
		final JPanel pusher = new JPanel();
		pusher.setOpaque(false);
		return pusher;
	}

	private JLabel createIcon(final MessageType type) {
		final String iconPath = getIconPath(type);

		if (iconPath != null) {
			try {
				final URL iconURL = getClass().getResource(iconPath);
				if (iconURL != null) {
					final ImageIcon icon = new ImageIcon(iconURL);
					return createIconLabel(icon);
				}
			}
			catch (Exception e) {
				// Fall through to return empty label
			}
		}

		return createEmptyIconLabel();
	}

	private String getIconPath(final MessageType type) {
		return switch (type) {
			case USER -> "/icons/user-32.png";
			case ASSISTANT -> "/icons/fiji-32.png";
			case SYSTEM -> "/icons/info.png";
			case ERROR -> "/icons/info.png";
		};
	}

	private JLabel createIconLabel(final ImageIcon icon) {
		final ImageIcon scaledIcon = (icon.getIconWidth() != ICON_SIZE || icon
			.getIconHeight() != ICON_SIZE) ? scaleIcon(icon) : icon;

		return createLabelWithFixedSize(scaledIcon);
	}

	private ImageIcon scaleIcon(final ImageIcon icon) {
		final java.awt.Image scaledImage = icon.getImage().getScaledInstance(
			ICON_SIZE, ICON_SIZE, java.awt.Image.SCALE_SMOOTH);
		return new ImageIcon(scaledImage);
	}

	private JLabel createLabelWithFixedSize(final ImageIcon icon) {
		final JLabel label = new JLabel(icon);
		label.setOpaque(false);
		setFixedSize(label, ICON_SIZE, ICON_SIZE);
		return label;
	}

	private JLabel createEmptyIconLabel() {
		final JLabel label = new JLabel();
		label.setOpaque(false);
		setFixedSize(label, ICON_SIZE, ICON_SIZE);
		return label;
	}

	private void setFixedSize(final JLabel label, final int width,
		final int height)
	{
		final Dimension size = new Dimension(width, height);
		label.setPreferredSize(size);
		label.setMinimumSize(size);
		label.setMaximumSize(size);
	}

	private JPanel createMessageBubble(final MessageType type) {
		final JPanel bubble = new JPanel(new MigLayout("insets " + BUBBLE_PADDING +
			" " + BUBBLE_HORIZONTAL_PADDING + " " + BUBBLE_PADDING + " " +
			BUBBLE_HORIZONTAL_PADDING + ", wrap 1, hidemode 3", "", ""))
		{

			private final int RESERVED_WIDTH = (2 * MARGIN) + ICON_SIZE + (2 *
				MARGIN) + RESERVED_WIDTH_BUFFER;

			@Override
			public Dimension getPreferredSize() {
				final int availableWidth = calculateAvailableWidth();
				final Dimension pref = super.getPreferredSize();
				final int largestChildWidth = findLargestChildWidth();

				pref.width = Math.min(largestChildWidth, availableWidth);
				return pref;
			}

			private int calculateAvailableWidth() {
				int availableWidth = DEFAULT_AVAILABLE_WIDTH;
				Container parent = getParent();
				while (parent != null) {
					final int parentWidth = parent.getWidth();
					if (parentWidth > 0) {
						availableWidth = parentWidth;
						break;
					}
					parent = parent.getParent();
				}
				return Math.max(MIN_AVAILABLE_WIDTH, availableWidth - RESERVED_WIDTH);
			}

			private int findLargestChildWidth() {
				int largestChildWidth = 0;
				for (final Component child : getComponents()) {
					if (!child.isVisible()) continue;
					final Dimension childPref = child.getPreferredSize();
					if (childPref.width > largestChildWidth) {
						largestChildWidth = childPref.width;
					}
				}
				return largestChildWidth + (2 * BUBBLE_HORIZONTAL_PADDING) + (2 *
					BORDER_WIDTH);
			}
		};

		applyBubbleStyle(bubble, type);

		createTextPane(type);

		if (type == MessageType.ASSISTANT) {
			activityLog = new ActivityLog(textFontSize);
			bubble.add(activityLog, "growx");
		}
		bubble.add(textPane);
		if (type == MessageType.ASSISTANT || type == MessageType.SYSTEM) {
			indicator = new ThinkingIndicator(textFontSize);
			indicator.setForeground(getTextColor(getBackgroundColor(type)));
			indicator.setVisible(false);
			bubble.add(indicator);
		}

		return bubble;
	}

	private void applyBubbleStyle(final JPanel bubble, final MessageType type) {
		final Color bgColor = getBackgroundColor(type);
		final Color borderColor = getBorderColor(type);

		bubble.setBackground(bgColor);
		bubble.setBorder(new RoundedBorder(borderColor, BUBBLE_BORDER_RADIUS));
	}

	private Color getBackgroundColor(final MessageType type) {
		final Color background = uiBackground();
		return blend(background, accentColor(type), 0.16f);
	}

	private Color getBorderColor(final MessageType type) {
		return blend(uiBackground(), accentColor(type), 0.70f);
	}

	static Color accentColor(final MessageType type) {
		return switch (type) {
			case USER -> USER_ACCENT;
			case ASSISTANT -> ASSISTANT_ACCENT;
			case SYSTEM -> SYSTEM_ACCENT;
			case ERROR -> ERROR_ACCENT;
		};
	}

	private JTextPane createTextPane(final MessageType type) {
		// create the pane and configure basic properties
		textPane = new EdtTextPane();
		textPane.setEditable(false);
		textPane.setFocusable(true); // Allow highlighting and copying
		textPane.setOpaque(false);
		textPane.setFont(textPane.getFont().deriveFont(textFontSize));

		// Use an HTMLEditorKit with a programmatic StyleSheet for predictable styling
		final HTMLEditorKit kit = new HTMLEditorKit();
		textPane.setEditorKit(kit);
		textPane.setContentType("text/html");
		applyTextPaneStyles(kit.getStyleSheet(), type);

		// Convert Markdown => HTML and sanitize from the tracked raw markdown
		String safeHtml = renderMarkdownToSafeHtml(rawMarkdown.toString());

		renderedHtml = safeHtml;
		textPane.setText(renderedHtml);

		// Remove extra JTextPane margin
		textPane.setMargin(new java.awt.Insets(0, 0, 0, 0));

		// Add hyperlink handling (open in system browser)
		if (textPane instanceof JEditorPane) {
			((JEditorPane) textPane).addHyperlinkListener(new HyperlinkListener() {
				@Override
				public void hyperlinkUpdate(final HyperlinkEvent e) {
					if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED) {
						if (TOUR_LINK.equals(e.getDescription())) {
							if (tourLinkHandler != null) tourLinkHandler.run();
							return;
						}
						if (PROMPT_LINK.equals(e.getDescription())) {
							if (promptLinkHandler != null) {
								final String prompt = getHyperlinkText(e);
								if (!prompt.isBlank()) promptLinkHandler.accept(prompt);
							}
							return;
						}
						try {
							if (Desktop.isDesktopSupported()) {
								Desktop.getDesktop().browse(e.getURL().toURI());
							}
						} catch (IOException | URISyntaxException ex) {
							// ignore
						}
					}
				}
			});
		}

		// Try to set paragraph alignment for non-HTML fallback editors. With HTML content
		// alignment is handled above by wrapping or CSS rules.
		final StyledDocument doc = textPane.getStyledDocument();
		final SimpleAttributeSet attrs = new SimpleAttributeSet();
		final int alignment = switch (type) {
			case USER, ASSISTANT -> StyleConstants.ALIGN_LEFT;
			case SYSTEM, ERROR -> StyleConstants.ALIGN_LEFT;
		};
		StyleConstants.setAlignment(attrs, alignment);
		// Remove extra paragraph indents
		StyleConstants.setLeftIndent(attrs, 0f);
		StyleConstants.setRightIndent(attrs, 0f);
		try {
			doc.setParagraphAttributes(0, doc.getLength(), attrs, false);
		} catch (Exception ignored) {
		}

		// Add right-click context menu for copying text
		addContextMenu(textPane);

		return textPane;
	}

	private String getHyperlinkText(final HyperlinkEvent event) {
		final Element element = event.getSourceElement();
		if (element == null) return "";
		final Document document = textPane.getDocument();
		final int start = Math.max(0, element.getStartOffset());
		final int end = Math.min(document.getLength(), element.getEndOffset());
		if (start >= end) return "";
		try {
			return document.getText(start, end - start).trim();
		}
		catch (final BadLocationException e) {
			return "";
		}
	}

	private void applyTextPaneStyles(final StyleSheet styleSheet,
		final MessageType type)
	{
		final Color bubbleBackground = getBackgroundColor(type);
		final Color textColor = getTextColor(bubbleBackground);
		final Color codeBackground = blend(bubbleBackground, textColor, 0.10f);
		final Color codeBorder = blend(bubbleBackground, textColor, 0.35f);
		final Color linkColor = getTextColor(bubbleBackground, new Color(0, 86,
			179));
		styleSheet.addRule("body { font-family: Dialog, Arial, sans-serif; font-size: " +
			(int) textFontSize + "px; color: " + cssColor(textColor) + "; }");
		styleSheet.addRule("pre { font-family: monospace; background: " + cssColor(
			codeBackground) + "; border: 1px solid " + cssColor(codeBorder) +
			"; padding: 6px; }");
		styleSheet.addRule("code { font-family: monospace; background: " + cssColor(
			codeBackground) + "; padding: 2px 4px; border-radius: 3px; }");
		styleSheet.addRule("blockquote { color: " + cssColor(textColor) +
			"; margin-left: 8px; padding-left: 8px; border-left: 3px solid " +
			cssColor(codeBorder) + "; }");
		styleSheet.addRule("a { color: " + cssColor(linkColor) +
			"; text-decoration: underline; }");
		styleSheet.addRule("img { max-width: 100%; }");
		styleSheet.addRule("body { margin: " + ((type == MessageType.SYSTEM || type ==
			MessageType.ERROR) ? "0" : "1px") + "; }");
		styleSheet.addRule("div { margin: 1px; }");
		if (type == MessageType.SYSTEM || type == MessageType.ERROR) {
			styleSheet.addRule("h1, h2, h3 { margin-top: 0; margin-bottom: 8px; }");
			styleSheet.addRule("ul, ol { margin-top: 0; margin-bottom: 8px; margin-left: 0; padding-left: 18px; }");
			styleSheet.addRule("li { padding-left: 3px; }");
			styleSheet.addRule("p { margin-top: 0; margin-bottom: 8px; }");
		}
		else {
			styleSheet.addRule("p { margin-top: 1px; margin-bottom: 1px; }");
		}
	}

	private Color getTextColor(final Color background) {
		return readableTextColor(background, uiForeground());
	}

	private Color getTextColor(final Color background, final Color preferred) {
		return readableTextColor(background, preferred);
	}

	static Color readableTextColor(final Color background) {
		return readableTextColor(background, uiForeground());
	}

	static Color readableTextColor(final Color background, final Color preferred) {
		if (contrastRatio(background, preferred) >= 4.5) return preferred;
		return contrastRatio(background, Color.BLACK) >= contrastRatio(background,
			Color.WHITE) ? Color.BLACK : Color.WHITE;
	}

	private Color getIconBackground() {
		return blend(uiBackground(), uiForeground(), 0.08f);
	}

	static Color uiBackground() {
		final Color panelBackground = UIManager.getColor("Panel.background");
		if (panelBackground != null) return panelBackground;
		final Color textPaneBackground = UIManager.getColor("TextPane.background");
		return textPaneBackground == null ? Color.WHITE : textPaneBackground;
	}

	static Color uiForeground() {
		final Color textPaneForeground = UIManager.getColor("TextPane.foreground");
		if (textPaneForeground != null) return textPaneForeground;
		final Color labelForeground = UIManager.getColor("Label.foreground");
		return labelForeground == null ? Color.BLACK : labelForeground;
	}

	static Color blend(final Color base, final Color overlay, final float amount) {
		final float ratio = Math.max(0f, Math.min(1f, amount));
		return new Color(Math.round(base.getRed() * (1f - ratio) + overlay.getRed() *
			ratio), Math.round(base.getGreen() * (1f - ratio) + overlay.getGreen() *
		ratio), Math.round(base.getBlue() * (1f - ratio) + overlay.getBlue() * ratio));
	}

	static String cssColor(final Color color) {
		return String.format(Locale.ROOT, "#%02x%02x%02x", color.getRed(), color
			.getGreen(), color.getBlue());
	}

	private static double contrastRatio(final Color first, final Color second) {
		final double firstLuminance = relativeLuminance(first);
		final double secondLuminance = relativeLuminance(second);
		final double lighter = Math.max(firstLuminance, secondLuminance);
		final double darker = Math.min(firstLuminance, secondLuminance);
		return (lighter + 0.05) / (darker + 0.05);
	}

	private static double relativeLuminance(final Color color) {
		return 0.2126 * linearize(color.getRed() / 255.0) + 0.7152 * linearize(
			color.getGreen() / 255.0) + 0.0722 * linearize(color.getBlue() / 255.0);
	}

	private static double linearize(final double channel) {
		return channel <= 0.03928 ? channel / 12.92 : Math.pow((channel + 0.055) /
			1.055, 2.4);
	}

	private void addContextMenu(final JTextPane textPane) {
		final JPopupMenu contextMenu = new JPopupMenu();
		final JMenuItem copyItem = new JMenuItem("Copy");

		copyItem.addActionListener(e -> {
			final String selectedText = textPane.getSelectedText();
			if (selectedText != null && !selectedText.isEmpty()) {
				final StringSelection selection = new StringSelection(selectedText);
				java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
					selection, null);
			}
		});

		contextMenu.add(copyItem);
		textPane.setComponentPopupMenu(contextMenu);
	}

	/**
	 * Shows the animated working indicator until {@link #finishWorking()}.
	 * Supported for assistant and system messages; for other types this does
	 * nothing. Like the other activity methods, this is safe to call from any
	 * thread.
	 */
	public void startWorking() {
		startWorking(null);
	}

	/**
	 * Shows the animated working indicator with a fixed status message until
	 * {@link #finishWorking()}. Supported for assistant and system messages; for
	 * other types this does nothing. Safe to call from any thread.
	 *
	 * @param status the status label shown beside the animated spinner
	 */
	public void startWorking(final String status) {
		onEdt(() -> {
			if (indicator == null) return;
			if (rawMarkdown.length() == 0) textPane.setVisible(false);
			indicator.start(status);
			revalidate();
		});
	}

	/** Records streamed thinking text in the collapsible activity log. */
	public void appendThinking(final String text) {
		onEdt(() -> {
			if (activityLog != null) activityLog.appendThinking(text);
		});
	}

	/** Records a tool call and shows it in the working indicator. */
	public void toolStarted(final String name, final String arguments) {
		onEdt(() -> {
			if (activityLog == null) return;
			activityLog.toolStarted(name, arguments);
			indicator.setActivity("Running " + name);
		});
	}

	/** Records a tool call's outcome. */
	public void toolFinished(final String name, final boolean failed,
		final long millis, final String result)
	{
		onEdt(() -> {
			if (activityLog == null) return;
			activityLog.toolFinished(name, failed, millis, result);
			indicator.setActivity(null);
		});
	}

	/** Stops the working indicator and summarizes the recorded activity. */
	public void finishWorking() {
		onEdt(() -> {
			if (indicator == null || !indicator.isRunning()) return;
			final long seconds = indicator.elapsedSeconds();
			indicator.stop();
			textPane.setVisible(true);
			if (activityLog != null && !activityLog.isEmpty()) activityLog.finish(
				seconds);
			revalidate();
		});
	}

	/**
	 * @return the recorded activity, or null if there was none; call on the EDT
	 */
	public ActivityRecord getActivity() {
		return activityLog == null || activityLog.isEmpty() ? null : activityLog
			.getRecord();
	}

	/** Shows a previously recorded activity, such as from a saved conversation. */
	public void showActivity(final ActivityRecord activity) {
		onEdt(() -> {
			if (activityLog != null && activity != null) activityLog.showRecord(
				activity);
		});
	}

	void setOnCompletedActivityExpand(final Runnable listener) {
		if (activityLog != null) activityLog.setOnCompletedExpand(listener);
	}

	private static void onEdt(final Runnable runnable) {
		if (javax.swing.SwingUtilities.isEventDispatchThread()) runnable.run();
		else javax.swing.SwingUtilities.invokeLater(runnable);
	}

	/**
	 * Appends text to this message panel (for streaming updates). This method is
	 * thread-safe and can be called from any thread.
	 *
	 * @param text the text to append
	 */
	public void appendText(final String text) {
		if (text == null || text.isEmpty()) {
			return;
		}

		if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
			javax.swing.SwingUtilities.invokeLater(() -> appendText(text));
			return;
		}

		if (textPane != null) {
			textPane.setVisible(true);

			// Append incoming streaming tokens to the tracked raw markdown,
			// then re-render the sanitized HTML and replace the pane contents.
			rawMarkdown.append(text);

			try {
				final String safeHtml = renderMarkdownToSafeHtml(rawMarkdown
					.toString());
				renderedHtml = safeHtml;
				textPane.setText(renderedHtml);
			}
			catch (Exception ex) {
				// If rendering fails for any reason, fall back to inserting plain text
				try {
					final StyledDocument doc = textPane.getStyledDocument();
					doc.insertString(doc.getLength(), text, null);
				}
				catch (BadLocationException e) {
					// Ignore insertion errors
				}
			}
		}
	}

	/**
	 * Gets the raw text content of this message.
	 *
	 * @return the text content as a string
	 */
	public String getText() {
		return rawMarkdown.toString();
	}

	/**
	 * Render markdown to HTML and sanitize the output with jsoup.
	 */
	static String renderMarkdownToSafeHtml(final String markdown) {
		String md = markdown == null ? "" : markdown;
		// Guard against code fences that are on line ends instead of their own
		// lines
		md = md.replaceAll("([^\n])```", "$1\n```");

		final String html = MARKDOWN_RENDERER.render(MARKDOWN_PARSER.parse(md));

		final Safelist safelist = Safelist.relaxed().addTags("pre", "code")
			.addAttributes("img", "src", "alt", "width", "height");

		final String clean = Jsoup.clean(html, safelist);
		return "<html><body>" + clean + "</body></html>";
	}

	/**
	 * Custom border for rounded corners on message bubbles.
	 */
	private static class RoundedBorder extends AbstractBorder {

		private final Color color;
		private final int radius;

		public RoundedBorder(final Color color, final int radius) {
			this.color = color;
			this.radius = radius;
		}

		@Override
		public void paintBorder(final Component c, final Graphics g, final int x,
			final int y, final int width, final int height)
		{
			final Graphics2D g2d = (Graphics2D) g.create();
			g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
				RenderingHints.VALUE_ANTIALIAS_ON);
			g2d.setColor(color);
			g2d.drawRoundRect(x, y, width - 1, height - 1, radius, radius);
			g2d.dispose();
		}

		@Override
		public Insets getBorderInsets(final Component c) {
			return new Insets(BORDER_WIDTH, BORDER_WIDTH, BORDER_WIDTH, BORDER_WIDTH);
		}

		@Override
		public Insets getBorderInsets(final Component c, final Insets insets) {
			insets.left = insets.right = insets.top = insets.bottom = BORDER_WIDTH;
			return insets;
		}
	}
}
