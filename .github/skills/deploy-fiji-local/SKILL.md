---
name: deploy-fiji-local
description: 'Build local fiji-llm Java changes and safely deploy them into a local Fiji installation. Stops Fiji first, removes stale fiji-llm JARs across jars/ and plugins/, copies only the main artifact (or runs the full dependency install with Jackson 2/3 unification), restarts Fiji, and verifies the deployed build.'
argument-hint: 'Optional target Fiji directory path and mode (fast or full, for example /tmp/fiji-dev/Fiji full)'
user-invocable: true
disable-model-invocation: true
---

# Deploy local `fiji-llm` build to Fiji

Safely install local unreleased Java changes from this repository into a local `Fiji-latest` (Java 17+) installation without corrupting a running JVM, leaking `-sources.jar` or `-tests.jar` onto Fiji's classpath, leaving stale `fiji-llm` versions behind, or breaking Jackson 2 and Jackson 3 coexistence.

## 1. Resolve target Fiji directory and ownership

1. Determine `<fiji-dir>`:
   - If the caller passed a path, use it.
   - Otherwise call `fiji_app_status` when connected through `fiji-mcp` and read `fiji_dir` and `ownership`.
   - If neither provides a target directory, ask the user which Fiji directory to update (or whether to provision a disposable copy via `node fiji-mcp/dist/fiji-mcp.mjs setup --data-dir "<tmp-data-dir>"`).
2. Normalize the path so `<fiji-dir>` points to the outer `Fiji` root that directly contains `jars/` (on macOS `Fiji-latest`, strip any trailing `/Fiji.app` segment). Confirm `<fiji-dir>/jars` exists.
3. Confirm with the user before mutating a non-disposable personal Fiji installation if the target was not explicitly named by the user in this turn.

## 2. Stop Fiji before modifying JARs

Never overwrite or delete `fiji-llm` JARs while Fiji's JVM is running against `<fiji-dir>`.

- **Managed by `fiji-mcp` (`ownership: "managed"` and `running: true` for this `<fiji-dir>`):**
  1. Call `fiji_app_shutdown`.
  2. Confirm shutdown completed (`"status": "stopped"` or `"already_stopped"`).
  3. If `fiji_app_shutdown` returns `"status": "still_running"`, stop immediately and ask the user to resolve open dialogs or unsaved work in Fiji. Never force-kill Fiji.
- **Attached externally (`ownership: "attached"` and `running: true` for this `<fiji-dir>`):**
  1. Do not kill Fiji or overwrite JARs. Ask the user to close that Fiji instance and confirm once it has exited.
- **Standalone or disposable directory not currently running:**
  1. Confirm no Fiji process is actively serving from `<fiji-dir>` before modifying `jars/`.

## 3. Choose fast JAR overlay vs. full dependency install

Check whether `pom.xml` dependencies changed relative to what `<fiji-dir>` already has installed:

- **Fast overlay (Java source/resource changes only, `fiji-llm` dependencies already installed in `<fiji-dir>`):**
  1. Build the artifact:
     ```bash
     mvn package -DskipTests
     ```
  2. Resolve the exact artifact version (for example `0.2.0-SNAPSHOT` from `<version>` in `pom.xml`, or `mvn -q -DforceStdout help:evaluate -Dexpression=project.version`) so the source artifact is `target/fiji-llm-<version>.jar`. Never glob `target/fiji-llm-*.jar`, because `mvn package` also produces `*-sources.jar` and `*-tests.jar`.
  3. Remove every existing `fiji-llm*.jar` from both `<fiji-dir>/jars/` and `<fiji-dir>/plugins/` so older versions do not remain on the classpath alongside the new JAR (avoid multi-glob `rm -f` in `zsh`, which aborts when `plugins/` has no match; delete per matching file, for example `find "<fiji-dir>/jars" "<fiji-dir>/plugins" -maxdepth 1 -name 'fiji-llm*.jar' -delete`).
  4. Copy `target/fiji-llm-<version>.jar` into `<fiji-dir>/jars/`.

- **Full dependency install (`pom.xml` dependencies changed, or `<fiji-dir>` does not yet have `fiji-llm`'s dependencies):**
  1. Remove every existing `fiji-llm*.jar` from both `<fiji-dir>/jars/` and `<fiji-dir>/plugins/`.
  2. Run Maven install online (do not pass `-o`, because `scijava:populate-app` requires online mode and skips when offline) against the outer `<fiji-dir>` root:
     ```bash
     mvn install -DskipTests -Dscijava.app.directory="<fiji-dir>"
     ```
     This activates the `unify-jackson3-jars` profile in `pom.xml`, which runs `scijava:populate-app`, renames Jackson 3 JARs (`jackson3-*.jar`), and restores Jackson 2 JARs (`jackson-*.jar`) so both coexist in `<fiji-dir>/jars/`.

## 4. Verify disk state and restart Fiji

1. Verify `<fiji-dir>/jars/` and `<fiji-dir>/plugins/` together contain **exactly one** `fiji-llm*.jar`, matching `fiji-llm-<version>.jar` (no `-sources.jar`, no `-tests.jar`, no prior version), and confirm its file size matches `target/fiji-llm-<version>.jar`.
2. If using the full dependency install, also confirm both Jackson 2 (`jackson-databind-*.jar`) and Jackson 3 (`jackson3-databind-*.jar`) exist in `<fiji-dir>/jars/`.
3. Restart Fiji and prove the deployed build starts cleanly:
   - **Managed by `fiji-mcp`:** Call `fiji_app_restart` (which launches Fiji fresh and invalidates `fiji-mcp`'s `tools-cache.json` via the updated `fiji-llm-*.jar` fingerprint). Confirm readiness with `fiji_app_status` and `fiji_system_read`.
   - **Standalone / disposable instance:** Launch with `fiji-mcp` on an isolated port (for example `node fiji-mcp/dist/fiji-mcp.mjs --fiji-dir "<fiji-dir>" --auto-port`), verify `/health` returns `ready: true` and `tools > 0`, and shut it down cleanly when done.

## Gotchas

- `mvn package -DskipTests` produces `fiji-llm-<version>.jar`, `fiji-llm-<version>-sources.jar`, and `fiji-llm-<version>-tests.jar` in `target/`. Copying with a wildcard `target/fiji-llm-*.jar` puts test classes into Fiji's `jars/` folder.
- Do not pass `-o` to `mvn install -DskipTests -Dscijava.app.directory="<fiji-dir>"`. `scijava:populate-app` requires online mode and prints a warning while skipping JAR population when Maven runs offline.
- On macOS `Fiji-latest`, passing `<fiji-dir>/Fiji.app` to `-Dscijava.app.directory` writes JARs into the wrong directory; always pass the outer `Fiji` folder containing `jars/`.
- Deploying a local `-SNAPSHOT` JAR into a Fiji directory marks `fiji-llm` as locally modified in **Help > Update...**. Use a disposable Fiji copy when you want to keep your primary Fiji update-site state clean.
