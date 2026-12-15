# Offline human-teacher fallback script

Use this one-page script if Wi-Fi fails or your cloud MCP client goes offline. Every step runs offline on laptop battery using local `Gemma4 S (12B)` in Fiji Chat.

Opening line if Wi-Fi drops: "Wi-Fi just went down, which lets us prove something better live. Fiji AI Connect runs local open-weight models offline on laptop battery power."

## Pre-flight checks

- Ollama is running locally with `Gemma4 S (12B)` pulled and warmed up.
- Fiji with `Fiji AI Connect` is open on the left 65% of the screen.

## 3 to 4 minute offline express loop

### Step 1. Model selector (45 s)

1. Open **Help > Assistants > Fiji Chat...**, or click the top-right model gear button in an open **Fiji Chat** window.
2. Select **ChatGPT** or **Gemini** briefly to show the cloud privacy notice and **Relative API Cost** bar.
3. Select **Gemma4 (Ollama)**, then confirm **Chat Model** is **S (12B)** (switching back resets it to **XS (4B)**).
4. Point to the local privacy notice ("All data and messages stay on your computer") and click **OK**.
5. **Check.** **Fiji Chat** opens on `Gemma4 S (12B)` and the input box enables.

### Step 2. Chat UI onboarding (30 s)

1. Click **Explain chat components** (the **?** button), advance twice (**Configure Chat Button (1 of 13)** -> **Image Privacy (2 of 13)**), and click **Stop**.
2. Toggle **Inspect chat components** (the **i** button), click one highlighted control to show its callout without firing its action, then click **Exit inspect mode**.
3. **Check.** Tour and inspect overlays are closed before prompting.

### Step 3. Live local Blobs count (about 41 s warm)

1. Click **Start a new conversation** (**+**) if an earlier chat is visible.
2. Paste and send:
   ```text
   Open the Blobs sample image, run Make Binary, and count the objects with Analyze Particles.
   ```
3. Narrate while `Gemma4 S (12B)` runs on Apple Metal: zero network traffic, searching Fiji commands, opening `blobs.gif`, binarizing, and running **Analyze Particles...**.
4. **Check.** `blobs.gif` is open (no `Montage`), **Results** has 64 rows, and clicking the collapsed **Thoughts and N tool uses** header expands the live tool trace.

### Step 4. Reproducible `.ijm` macro (about 31 s warm)

1. Paste and send:
   ```text
   Convert those steps into a reusable ImageJ macro (.ijm) in the Script Editor.
   ```
2. Narrate while `Gemma4 S (12B)` writes the macro: standard `.ijm` macros and Fiji scripts can be inspected, version-controlled, shared, and run without AI.
3. **Check.** An `.ijm` tab opens in the Script Editor containing Blobs, `Make Binary`, and `Analyze Particles`.

### Step 5. 20-second wrap-up

> Fiji AI Connect turns a plain-language analysis question into verified results and a standard Fiji macro or script, privately on your own hardware. Everything runs inside Fiji's familiar windows, Results table, and Script Editor so you stay in control of the science.

## 10-second manual reset

1. Press **Cmd+Shift+W** (**File > Close All**) to close open images without save prompts.
2. Close **Results** (**Don't Save**), **ROI Manager** (if open), and Script Editor (**No** on **Save Changes?**).
3. Click the top-right **Gemma4 S (12B)** gear button in **Fiji Chat** to reopen **Fiji Chat...**.
