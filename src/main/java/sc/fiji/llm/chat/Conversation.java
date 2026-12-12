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

package sc.fiji.llm.chat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;

/**
 * Represents an ongoing conversation as a series of messages with separate
 * display and memory context.
 */
public class Conversation {

	private final List<Message> messages;
	private final String id;
	private volatile String displayName;
	private final SystemMessage systemMessage;

	/**
	 * @param id A unique, stable identifier, which is also the file name used
	 *          to save the conversation
	 * @param displayName An optional display name, which need not be unique
	 * @param systemMessage The system message for the conversation
	 */
	public Conversation(String id, String displayName, SystemMessage systemMessage) {
		this.id = id;
		this.displayName = displayName;
		messages = new ArrayList<>();
		this.systemMessage = systemMessage;
	}

	public void addMessage(String displayMessage, ChatMessage memoryMessage) {
		messages.add(new Message(displayMessage, memoryMessage));
	}

	/**
	 * Adds a message with a record of the assistant activity that produced it.
	 */
	public void addMessage(String displayMessage, ChatMessage memoryMessage,
		ActivityRecord activity)
	{
		messages.add(new Message(displayMessage, memoryMessage, activity));
	}

	/**
	 * Removes the last message when it is the expected memory message.
	 *
	 * @param expectedMemoryMessage the message that may be rolled back
	 * @return true when the last message was removed
	 */
	public boolean removeLastMessageIf(ChatMessage expectedMemoryMessage) {
		if (messages.isEmpty() || messages.get(messages.size() - 1).memory() !=
			expectedMemoryMessage)
		{
			return false;
		}
		messages.remove(messages.size() - 1);
		return true;
	}

	/**
	 * @return The {@link SystemMessage} for this conversation.
	 */
	public SystemMessage systemMessage() {
		return systemMessage;
	}

	/**
	 * @return The list of messages in this conversation, in chronological order
	 *         (oldest first).
	 */
	public List<Message> messages() {
		return Collections.unmodifiableList(messages);
	}

	/**
	 * @return The unique identifier of this conversation
	 */
	public String id() {
		return id;
	}

	/**
	 * @return The display name for this conversation, or null when it is unset
	 */
	public String displayName() {
		return displayName;
	}

	void setDisplayName(final String displayName) {
		this.displayName = displayName;
	}

	/**
	 * @return The display name for this conversation, or its {@link #id()} when
	 *         the display name is unset or blank
	 */
	@Override
	public String toString() {
		if (displayName != null && !displayName.isBlank()) return displayName;
		return id != null ? id : "";
	}

	/**
	 * Helper class represents one message in a conversation
	 */
	public static class Message {

		private final String displayMessage;
		private final ChatMessage memoryMessage;
		private final ActivityRecord activity;

		public Message(String displayMessage, ChatMessage memoryMessage) {
			this(displayMessage, memoryMessage, null);
		}

		public Message(String displayMessage, ChatMessage memoryMessage,
			ActivityRecord activity)
		{
			this.displayMessage = displayMessage;
			this.memoryMessage = memoryMessage;
			this.activity = activity;
		}

		public String display() {
			return displayMessage;
		}

		public ChatMessage memory() {
			return memoryMessage;
		}

		/**
		 * @return what the assistant did to produce this message, or null
		 */
		public ActivityRecord activity() {
			return activity;
		}

		@Override
		public String toString() {
			return "Message [displayMessage=" + displayMessage + ", memoryMessage=" +
				memoryMessage + "]";
		}
	}
}
