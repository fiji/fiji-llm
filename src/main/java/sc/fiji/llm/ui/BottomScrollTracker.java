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

import javax.swing.BoundedRangeModel;
import javax.swing.JScrollPane;

final class BottomScrollTracker {

	private static final int BOTTOM_TOLERANCE = 4;

	private final BoundedRangeModel model;
	private boolean followBottom = true;
	private boolean adjusting;
	private int lastMaximum;
	private int lastExtent;
	private int lastValue;

	BottomScrollTracker(final JScrollPane scrollPane) {
		this.model = scrollPane.getVerticalScrollBar().getModel();
		syncObservedRange();
		this.model.addChangeListener(e -> onModelChanged());
	}

	void followBottom() {
		followBottom = true;
		moveToBottom();
	}

	void pauseFollowing() {
		followBottom = false;
	}

	boolean isFollowingBottom() {
		return followBottom;
	}

	private void onModelChanged() {
		if (adjusting) return;

		final int value = model.getValue();
		final int extent = model.getExtent();
		final int maximum = model.getMaximum();
		final boolean rangeChanged = maximum != lastMaximum || extent != lastExtent;
		final boolean valueChanged = value != lastValue;
		lastMaximum = maximum;
		lastExtent = extent;
		lastValue = value;

		if (rangeChanged) {
			if (followBottom && !model.getValueIsAdjusting()) {
				moveToBottom();
			}
			else if (isAtBottom(value, extent, maximum)) {
				followBottom = true;
			}
			return;
		}

		if (valueChanged || !model.getValueIsAdjusting()) {
			followBottom = isAtBottom(value, extent, maximum);
		}
	}

	private void moveToBottom() {
		final int target = Math.max(model.getMinimum(),
			model.getMaximum() - model.getExtent());
		if (model.getValue() == target) {
			syncObservedRange();
			return;
		}
		adjusting = true;
		try {
			model.setValue(target);
		}
		finally {
			syncObservedRange();
			adjusting = false;
		}
	}

	private void syncObservedRange() {
		lastMaximum = model.getMaximum();
		lastExtent = model.getExtent();
		lastValue = model.getValue();
	}

	private static boolean isAtBottom(final int value, final int extent,
		final int maximum)
	{
		return value + extent >= maximum - BOTTOM_TOLERANCE;
	}
}
