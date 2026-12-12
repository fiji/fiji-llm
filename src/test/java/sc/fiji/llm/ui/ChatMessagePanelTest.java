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
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.swing.Icon;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import javax.swing.text.AttributeSet;
import javax.swing.text.Element;
import javax.swing.text.html.HTML;

import org.junit.Test;

public class ChatMessagePanelTest {

	@Test
	public void preservesPromptLinkFragmentWhenSanitizingMarkdown() {
		final String html = ChatMessagePanel.renderMarkdownToSafeHtml(
			"[Try this prompt](" + ChatMessagePanel.PROMPT_LINK + ")\n\n" +
				"[Take a quick tour](" + ChatMessagePanel.TOUR_LINK + ")");

		assertTrue(html.contains("href=\"" + ChatMessagePanel.PROMPT_LINK + "\""));
		assertTrue(html.contains("href=\"" + ChatMessagePanel.TOUR_LINK + "\""));
	}

	@Test
	public void promptLinkPassesItsVisibleTextToHandler() {
		final String[] selectedPrompt = { null };
		final ChatMessagePanel panel = new ChatMessagePanel(
			ChatMessagePanel.MessageType.SYSTEM,
			"[Try this prompt](" + ChatMessagePanel.PROMPT_LINK + ")", 13f,
			prompt -> selectedPrompt[0] = prompt);
		final JEditorPane editorPane = findEditorPane(panel);
		final Element link = findLink(editorPane.getDocument().getDefaultRootElement(),
			ChatMessagePanel.PROMPT_LINK);
		assertNotNull(link);
		final HyperlinkEvent event = new HyperlinkEvent(editorPane,
			HyperlinkEvent.EventType.ACTIVATED, null, ChatMessagePanel.PROMPT_LINK,
			link);
		assertEquals(ChatMessagePanel.PROMPT_LINK, event.getDescription());

		for (final HyperlinkListener listener : editorPane.getHyperlinkListeners()) {
			listener.hyperlinkUpdate(event);
		}

		assertEquals("Try this prompt", selectedPrompt[0]);
	}

	@Test
	public void tourLinkInvokesHandler() {
		final boolean[] tourStarted = { false };
		final ChatMessagePanel panel = new ChatMessagePanel(
			ChatMessagePanel.MessageType.SYSTEM,
			"[Take a quick tour](" + ChatMessagePanel.TOUR_LINK + ")", 13f,
			null, () -> tourStarted[0] = true);
		final JEditorPane editorPane = findEditorPane(panel);
		final Element link = findLink(editorPane.getDocument().getDefaultRootElement(),
			ChatMessagePanel.TOUR_LINK);
		assertNotNull(link);
		final HyperlinkEvent event = new HyperlinkEvent(editorPane,
			HyperlinkEvent.EventType.ACTIVATED, null, ChatMessagePanel.TOUR_LINK,
			link);

		for (final HyperlinkListener listener : editorPane.getHyperlinkListeners()) {
			listener.hyperlinkUpdate(event);
		}

		assertTrue(tourStarted[0]);
	}

	@Test
	public void welcomeMessageRoutesTourAndStarterPromptLinks() {
		final List<String> selectedPrompts = new ArrayList<>();
		final int[] tourStarts = { 0 };
		final ChatMessagePanel panel = new ChatMessagePanel(
			ChatMessagePanel.MessageType.SYSTEM, FijiAssistantChat.WELCOME_MESSAGE,
			13f, selectedPrompts::add, () -> tourStarts[0]++);
		final JEditorPane editorPane = findEditorPane(panel);
		final List<Element> links = new ArrayList<>();
		collectLinks(editorPane.getDocument().getDefaultRootElement(), links);
		assertEquals(5, links.size());

		for (final Element link : links) {
			final String href = linkHref(link);
			final HyperlinkEvent event = new HyperlinkEvent(editorPane,
				HyperlinkEvent.EventType.ACTIVATED, null, href, link);
			for (final HyperlinkListener listener : editorPane.getHyperlinkListeners()) {
				listener.hyperlinkUpdate(event);
			}
		}

		assertEquals(1, tourStarts[0]);
		assertEquals(4, selectedPrompts.size());
		assertTrue(selectedPrompts.stream().noneMatch(p -> p.contains(
			"Take a quick tour")));
		assertTrue(selectedPrompts.stream().anyMatch(p -> p.contains(
			"My script just failed")));
	}

	@Test
	public void preparationStatusKeepsStableBubbleDimensionsAcrossFrames()
		throws Exception
	{
		final List<Dimension> sizes = new ArrayList<>();
		final String[] visibleText = { null };
		final boolean[] runningBeforeStop = { false };
		final boolean[] runningAfterStop = { true };
		final boolean[] iconChanged = { false };
		SwingUtilities.invokeAndWait(() -> {
			final ChatMessagePanel panel = new ChatMessagePanel(
				ChatMessagePanel.MessageType.SYSTEM, "", 14f);
			panel.startWorking("Getting your assistant ready");
			panel.setSize(600, 200);
			panel.doLayout();
			final ThinkingIndicator indicator = findThinkingIndicator(panel);
			assertNotNull(indicator);
			visibleText[0] = indicator.getText();
			runningBeforeStop[0] = indicator.isRunning();
			final int[] firstPixels = renderIconPixels(indicator);
			sizes.add(new Dimension(panel.getPreferredSize()));
			for (int i = 0; i < 10; i++) {
				indicator.tick();
				panel.doLayout();
				sizes.add(new Dimension(panel.getPreferredSize()));
				if (!Arrays.equals(firstPixels, renderIconPixels(indicator))) {
					iconChanged[0] = true;
				}
			}
			panel.finishWorking();
			runningAfterStop[0] = indicator.isRunning();
		});
		final Set<Dimension> unique = new LinkedHashSet<>(sizes);
		assertEquals("Getting your assistant ready...", visibleText[0]);
		assertTrue(runningBeforeStop[0]);
		assertFalse(runningAfterStop[0]);
		assertTrue("Expected spinner icon to animate across frames", iconChanged[0]);
		assertEquals("Bubble preferred size changed across animation frames: " +
			sizes, 1, unique.size());
	}

	private static int[] renderIconPixels(final ThinkingIndicator indicator) {
		final Icon icon = indicator.getIcon();
		assertNotNull(icon);
		final int w = Math.max(1, icon.getIconWidth());
		final int h = Math.max(1, icon.getIconHeight());
		final BufferedImage image = new BufferedImage(w, h,
			BufferedImage.TYPE_INT_ARGB);
		final Graphics2D g2d = image.createGraphics();
		icon.paintIcon(indicator, g2d, 0, 0);
		g2d.dispose();
		return image.getRGB(0, 0, w, h, null, 0, w);
	}

	private static ThinkingIndicator findThinkingIndicator(
		final Container parent)
	{
		if (parent instanceof ThinkingIndicator indicator) return indicator;
		for (final Component component : parent.getComponents()) {
			if (component instanceof Container container) {
				final ThinkingIndicator indicator = findThinkingIndicator(container);
				if (indicator != null) return indicator;
			}
		}
		return null;
	}

	private static void collectLinks(final Element element,
		final List<Element> links)
	{
		if (linkHref(element) != null) {
			links.add(element);
			return;
		}
		for (int index = 0; index < element.getElementCount(); index++) {
			collectLinks(element.getElement(index), links);
		}
	}

	private static String linkHref(final Element element) {
		final AttributeSet attributes = element.getAttributes();
		final Object direct = attributes.getAttribute(HTML.Attribute.HREF);
		if (direct instanceof String href) return href;
		final Object anchor = attributes.getAttribute(HTML.Tag.A);
		if (anchor instanceof AttributeSet anchorAttributes) {
			final Object anchorHref = anchorAttributes.getAttribute(
				HTML.Attribute.HREF);
			if (anchorHref instanceof String href) return href;
		}
		return null;
	}

	private static JEditorPane findEditorPane(final Container parent) {
		if (parent instanceof JEditorPane editorPane) return editorPane;
		for (final Component component : parent.getComponents()) {
			if (component instanceof Container container) {
				final JEditorPane editorPane = findEditorPane(container);
				if (editorPane != null) return editorPane;
			}
		}
		return null;
	}

	private static Element findLink(final Element element, final String href) {
		final AttributeSet attributes = element.getAttributes();
		final Object anchor = attributes.getAttribute(HTML.Tag.A);
		if (href.equals(attributes.getAttribute(HTML.Attribute.HREF)) ||
			anchor instanceof AttributeSet anchorAttributes && href.equals(
				anchorAttributes.getAttribute(HTML.Attribute.HREF))) return element;
		for (int index = 0; index < element.getElementCount(); index++) {
			final Element link = findLink(element.getElement(index), href);
			if (link != null) return link;
		}
		return null;
	}
}
