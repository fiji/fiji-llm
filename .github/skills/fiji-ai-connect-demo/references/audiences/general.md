# General lab and bench scientists

Use this lens for biology labs, imaging core facilities, workshop attendees, and new Fiji users. Keep language plain and practical, and avoid internal architecture jargon.

## Core framing

- **Problem.** Fiji ships with thousands of plugins and menu commands. Finding the right workflow slows down new scientists.
- **Solution.** Fiji AI Connect adds natural-language assistance to Fiji through **Fiji Chat** (built into Fiji with local open-weight models) and **Fiji MCP** (connecting Fiji to external AI tools).
- **Trust and privacy.** Local models such as `Gemma4 S (12B)` run on your computer with no API keys, no per-token fees, and no image data leaving your lab. When you choose a cloud model, the image privacy button controls whether image pixels are sent.
- **Reproducibility.** Fiji AI Connect turns exploratory chat steps into standard ImageJ macros (`.ijm`) and Fiji scripts in Python, Groovy, or JavaScript. You can inspect, edit, share, and run those files without any AI installed.

## Per-stop commentary cues

- **Stop `1`.** Installing Fiji AI Connect takes one opt-in checkbox in Fiji's Updater, the same flow labs use for community plugins.
- **Stop `2`.** Local models need no API keys. Cloud keys stay in a local password-protected vault, and the MCP dialog connects external assistants to your open images and scripts.
- **Stop `3`.** Compare cloud providers with local `Gemma4 (Ollama)`. Point out the privacy notice ("All data and messages stay on your computer") and the local hardware demand meter.
- **Stop `4a`.** New users can launch the 13-step in-app tour or inspect any button without leaving Fiji.
- **Stop `4b`.** A local 12B model discovers Fiji commands, opens the sample image, binarizes it, runs **Analyze Particles**, and reads all 64 objects from the **Results** table.
- **Stop `4c`.** Converting the steps into an `.ijm` macro in the Script Editor turns a one-off chat into a repeatable method you can publish or run in batch.

## 20-second wrap-up

> Fiji AI Connect turns a plain-language analysis question into a verified result and a standard Fiji macro or script. You can run private open-weight models like Gemma4 on your own laptop, or connect external AI assistants through Fiji MCP. Everything happens inside Fiji's familiar windows, Results table, and Script Editor so you stay in control of the science.
