# Offline human-teacher fallback script

Use this one-page script if Wi-Fi fails or your cloud MCP client goes offline. Every step runs offline on a 32 GB Apple Silicon MacBook Pro on battery using local `Gemma4 S (12B)` in Fiji Chat.

If Wi-Fi drops during a demo, open with this line: "Wi-Fi just went down, which lets us prove something better live. Fiji AI Connect runs local open-weight models offline on laptop battery power."

## Pre-flight requirements

- Ollama is running locally with `Gemma4 S (12B)` pulled and warmed up.
- Fiji (`Fiji-latest` with `Fiji AI Connect`) is open on the left 65% of the screen.

## 3 to 4 minute offline express loop

### Step 1. Model selector (45 s)

1. Open **Help > Assistants > Fiji Chat...**, or click the top-right model gear button in an open **Fiji Chat** window.
2. Click **ChatGPT** or **Gemini** briefly to show the cloud privacy notice and **Relative API Cost** bar.
3. Select **Gemma4 (Ollama)**, then verify and select **S (12B)**.
4. Point to the local privacy notice ("Local AI service. Models run on your hardware. All data and messages stay on your computer.").
5. Click **OK** and wait about 1 second for the input box to enable.

### Step 2. Chat UI onboarding (30 s)

1. Click **Explain chat components** (the **?** button in the top-right toolbar).
2. Click **Next** twice to show **Configure Chat Button (1 of 13)** and **Image Privacy (2 of 13)**, then click **Stop**.
3. Mention that new users can toggle **Inspect chat components** (the **i** button) to click any control and read what it does.

### Step 3. Live local Blobs count (about 41 s warm)

1. Click **Start a new conversation** (the **+** button) if an earlier chat is visible.
2. Paste this prompt into Fiji Chat and click **Send**:

```text
Open the Blobs sample image, run Make Binary, and count the objects with Analyze Particles.
```

3. Narrate while `Gemma4 S (12B)` runs on Apple Metal.
   - "There is zero network traffic. Gemma4 is searching Fiji's command registry, opening `blobs.gif`, binarizing it, and running `Analyze Particles...`."
4. When the reply finishes, point to `blobs.gif`, the **Results** table (64 rows), and the collapsed **Thoughts and N tool uses** header. Click the header to expand the live tool trace.

### Step 4. Reproducible `.ijm` macro (about 31 s warm)

1. Paste this follow-up prompt into Fiji Chat and click **Send**:

```text
Convert those steps into a reusable ImageJ macro (.ijm) in the Script Editor.
```

2. Narrate while `Gemma4 S (12B)` writes the macro.
   - "Instead of a proprietary AI workflow format, Fiji AI Connect exports standard `.ijm` macros and Fiji scripts that any lab can read, version-control, share, and run without AI."
3. Point to the open `.ijm` tab in the Script Editor and walk through the generated lines.

### Step 5. 20-second wrap-up

- **For general lab visitors.** "Fiji AI Connect turns plain-language analysis questions into verified results and standard Fiji macros or scripts, privately on your own hardware."
- **For developers.** "Fiji AI Connect gives plugin authors four BSD-2-Clause SciJava `@Plugin` extension points so any plugin can join both Fiji Chat and external MCP clients without a custom LLM stack."

## 10-second manual reset

1. Press **Cmd+Shift+W** (**File > Close All**) to close all open sample images without save prompts.
2. Close **Results** and click **Don't Save** on "Save 64 measurements?".
3. Close **ROI Manager** if open.
4. Close the Script Editor window and click **No** on "Save Changes?".
5. Click the top-right **Gemma4 S (12B)** gear button in **Fiji Chat** to reopen **Fiji Chat...** for the next visitor.
