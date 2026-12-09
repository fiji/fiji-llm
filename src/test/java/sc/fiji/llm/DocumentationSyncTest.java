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
package sc.fiji.llm;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/**
 * Fast, deterministic checks that keep repository diagrams and architecture
 * documentation aligned with {@code pom.xml} and {@code src/main/java}.
 */
public class DocumentationSyncTest {

	private static final String SVG_NAMESPACE = "http://www.w3.org/2000/svg";
	private static final Set<String> DISALLOWED_SVG_ELEMENTS = Set.of("script",
		"image", "foreignobject");

	private static final Pattern EXTERNAL_URL_PATTERN = Pattern.compile(
		"https?://[^\\s\"'<>)]+");
	private static final Pattern FENCED_CODE_BLOCK_PATTERN = Pattern.compile(
		"(?ms)^```[^\\n]*\\n.*?^```\\s*$");
	private static final Pattern MARKDOWN_IMAGE_PATTERN = Pattern.compile(
		"!\\[[^\\]]*\\]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)");
	private static final Pattern HTML_IMAGE_PATTERN = Pattern.compile(
		"<img\\b[^>]*\\bsrc\\s*=\\s*[\"']([^\"']+)[\"']",
		Pattern.CASE_INSENSITIVE);
	private static final Pattern BACKTICK_TOKEN_PATTERN = Pattern.compile(
		"`([^`]+)`");
	private static final Pattern BOLD_BACKTICK_BULLET_PATTERN = Pattern.compile(
		"^\\s*-\\s+\\*\\*`([A-Za-z_][A-Za-z0-9_]*)`\\*\\*");
	private static final Pattern JAVA_TYPE_NAME_PATTERN = Pattern.compile(
		"^[A-Z][A-Za-z0-9_]*$");
	private static final Pattern AI_TOOL_PLUGIN_PATTERN = Pattern.compile(
		"@Plugin\\s*\\([^)]*type\\s*=\\s*AiToolPlugin\\.class", Pattern.DOTALL);
	private static final Pattern SINGLETON_PLUGIN_INTERFACE_PATTERN = Pattern
		.compile(
			"public\\s+interface\\s+([A-Z][A-Za-z0-9_]*)\\s+extends\\s+[^{]*\\bSingletonPlugin\\b",
			Pattern.DOTALL);

	@Rule
	public TemporaryFolder tempFolder = new TemporaryFolder();

	@Test
	public void testRepositorySvgsAreValidAndGitHubSafe() throws IOException {
		final Path imagesDir = repoRoot().resolve("doc").resolve("images");
		assertTrue("Expected doc/images directory to exist",
			Files.isDirectory(imagesDir));

		final List<Path> svgFiles;
		try (Stream<Path> stream = Files.list(imagesDir)) {
			svgFiles = stream.filter(path -> path.getFileName().toString()
				.toLowerCase(Locale.ROOT).endsWith(".svg")).sorted().toList();
		}
		assertFalse("Expected at least one SVG file under doc/images/",
			svgFiles.isEmpty());

		final List<String> violations = new ArrayList<>();
		for (final Path svgFile : svgFiles) {
			final String content = Files.readString(svgFile, StandardCharsets.UTF_8);
			violations.addAll(validateSvg(repoRoot().relativize(svgFile).toString(),
				content));
		}
		assertTrue("SVG validation violations:\n" + String.join("\n", violations),
			violations.isEmpty());
	}

	@Test
	public void testMarkdownImagePathsExist() throws IOException {
		final Path root = repoRoot();
		final List<Path> markdownFiles = new ArrayList<>();
		markdownFiles.add(root.resolve("README.md"));
		try (Stream<Path> stream = Files.walk(root.resolve("doc"))) {
			stream.filter(Files::isRegularFile)
				.filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT)
					.endsWith(".md"))
				.sorted()
				.forEach(markdownFiles::add);
		}

		final List<String> violations = new ArrayList<>();
		for (final Path mdFile : markdownFiles) {
			final String content = Files.readString(mdFile, StandardCharsets.UTF_8);
			violations.addAll(findBrokenLocalImages(mdFile, content));
		}
		assertTrue("Broken local Markdown image paths:\n" + String.join("\n",
			violations), violations.isEmpty());
	}

	@Test
	public void testTechnicalSummaryDependenciesMatchPom() throws IOException {
		final Path root = repoRoot();
		final String techSummary = Files.readString(root.resolve("doc").resolve(
			"TECHNICAL_SUMMARY.md"), StandardCharsets.UTF_8);
		final String pomXml = Files.readString(root.resolve("pom.xml"),
			StandardCharsets.UTF_8);

		final PomDependencies deps = parsePomDependencies(pomXml);
		final List<String> violations = findMissingDependencies(techSummary, deps);
		assertTrue("doc/TECHNICAL_SUMMARY.md dependency drift:\n" + String.join(
			"\n", violations), violations.isEmpty());
	}

	@Test
	public void testTechnicalSummaryClassesAndPluginsMatchSource()
		throws IOException
	{
		final Path root = repoRoot();
		final String techSummary = Files.readString(root.resolve("doc").resolve(
			"TECHNICAL_SUMMARY.md"), StandardCharsets.UTF_8);
		final JavaSourceIndex sources = indexJavaSources(root.resolve("src")
			.resolve("main").resolve("java"));

		final List<String> violations = findTechnicalSummaryClassIssues(techSummary,
			sources);
		assertTrue("doc/TECHNICAL_SUMMARY.md class or plugin drift:\n" + String
			.join("\n", violations), violations.isEmpty());
	}

	@Test
	public void testSvgValidatorRejectsUnsafeAndMalformedSvgs() {
		final String validSvg =
			"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 100 100\">" +
				"<rect width=\"100\" height=\"100\" fill=\"#ffffff\"/></svg>";
		assertTrue(validateSvg("valid.svg", validSvg).isEmpty());

		final String withScript =
			"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 100 100\">" +
				"<script>alert(1)</script></svg>";
		assertFalse(validateSvg("script.svg", withScript).isEmpty());

		final String withImage =
			"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 100 100\">" +
				"<image href=\"logo.png\"/></svg>";
		assertFalse(validateSvg("image.svg", withImage).isEmpty());

		final String withImport =
			"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 100 100\">" +
				"<style>@import url('font.css');</style></svg>";
		assertFalse(validateSvg("import.svg", withImport).isEmpty());

		final String withExternalUrl =
			"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 100 100\">" +
				"<a href=\"https://example.com\"><text>x</text></a></svg>";
		assertFalse(validateSvg("url.svg", withExternalUrl).isEmpty());

		final String missingViewBox =
			"<svg xmlns=\"http://www.w3.org/2000/svg\"><rect width=\"10\" height=\"10\"/></svg>";
		assertFalse(validateSvg("novb.svg", missingViewBox).isEmpty());

		final String malformedXml = "<svg xmlns=\"http://www.w3.org/2000/svg\"><rect>";
		assertFalse(validateSvg("broken.svg", malformedXml).isEmpty());
	}

	@Test
	public void testMarkdownImageCheckerRejectsBrokenLocalPathAndIgnoresRemoteUrls()
		throws IOException
	{
		final Path mdFile = tempFolder.newFile("README.md").toPath();
		final Path imagesDir = tempFolder.newFolder("images").toPath();
		Files.writeString(imagesDir.resolve("ok.svg"), "<svg/>",
			StandardCharsets.UTF_8);

		final String validMd =
			"![Badge](https://img.shields.io/badge/ok-green)\n" +
				"![Local](images/ok.svg)\n" +
				"```md\n![Ignored](images/does-not-exist.png)\n```\n";
		assertTrue(findBrokenLocalImages(mdFile, validMd).isEmpty());

		final String brokenMd =
			"![Deleted](images/fiji-llm-user-perspective.png)\n";
		final List<String> violations = findBrokenLocalImages(mdFile, brokenMd);
		assertFalse(violations.isEmpty());
		assertTrue(violations.get(0).contains("fiji-llm-user-perspective.png"));
	}

	@Test
	public void testDependencyCheckCatchesRemovedArtifactAndSurvivesVersionBump() {
		final String pomV1 =
			"<project><dependencies>" +
				"<dependency><groupId>dev.langchain4j</groupId><artifactId>langchain4j</artifactId><version>1.21.0</version></dependency>" +
				"<dependency><groupId>dev.langchain4j</groupId><artifactId>langchain4j-open-ai</artifactId><version>1.21.0</version></dependency>" +
				"</dependencies></project>";
		final String pomV2 = pomV1.replace("1.21.0", "2.0.0");

		final String cleanSummary =
			"### Provider Plugin System\n\n" +
				"| Provider | Backend | Local/Cloud |\n|---|---|---|\n" +
				"| `OpenAIProvider` | `langchain4j-open-ai` | Cloud |\n\n" +
				"## Key Dependencies Summary\n\n" +
				"| Library | Role |\n|---|---|\n" +
				"| `langchain4j` | LLM abstraction |\n";

		assertTrue(findMissingDependencies(cleanSummary, parsePomDependencies(pomV1))
			.isEmpty());
		assertTrue(findMissingDependencies(cleanSummary, parsePomDependencies(pomV2))
			.isEmpty());

		final String staleSummary = cleanSummary +
			"| `langchain4j-mcp` | Removed MCP client |\n";
		final List<String> violations = findMissingDependencies(staleSummary,
			parsePomDependencies(pomV1));
		assertFalse(violations.isEmpty());
		assertTrue(violations.get(0).contains("langchain4j-mcp"));
	}

	@Test
	public void testClassCheckCatchesMissingClassAndUndocumentedToolPlugin() {
		final JavaSourceIndex sources = new JavaSourceIndex(
			Set.of("OpenAIProvider", "SampleToolPlugin", "ExtraToolPlugin",
				"AiToolPlugin", "Fiji_Chat"),
			Set.of("SampleToolPlugin", "ExtraToolPlugin"),
			Set.of("AiToolPlugin"));

		final String summary =
			"### Provider Plugin System\n\n" +
				"| Provider | Backend | Local/Cloud |\n|---|---|---|\n" +
				"| `OpenAIProvider` | `langchain4j-open-ai` | Cloud |\n\n" +
				"Built-in tools include:\n" +
				"- **`SampleToolPlugin`** — sample tool\n" +
				"- **`DeletedToolPlugin`** — stale entry\n\n" +
				"## Extension Points\n\n" +
				"| Extension Point | Mechanism |\n|---|---|\n" +
				"| New tool | Implement `AiToolPlugin`, add `@Plugin(type = AiToolPlugin.class)` |\n\n" +
				"## UI and Entry Points\n\n" +
				"- **`Fiji_Chat`** — chat window\n";

		final List<String> violations = findTechnicalSummaryClassIssues(summary,
			sources);
		assertTrue("Expected missing DeletedToolPlugin violation",
			violations.stream().anyMatch(v -> v.contains("DeletedToolPlugin")));
		assertTrue("Expected undocumented ExtraToolPlugin violation",
			violations.stream().anyMatch(v -> v.contains("ExtraToolPlugin")));
	}

	private static Path repoRoot() {
		final Path root = Paths.get(System.getProperty("basedir", "."))
			.toAbsolutePath().normalize();
		assertTrue("Expected pom.xml at repository root: " + root,
			Files.isRegularFile(root.resolve("pom.xml")));
		return root;
	}

	static List<String> validateSvg(final String label, final String content) {
		final List<String> violations = new ArrayList<>();
		final Document doc;
		try {
			doc = parseXmlQuietly(content);
		}
		catch (final SAXException | IOException e) {
			violations.add(label + ": invalid XML (" + e.getMessage() + ")");
			return violations;
		}

		final Element root = doc.getDocumentElement();
		if (root == null || !"svg".equals(root.getLocalName()) ||
			!SVG_NAMESPACE.equals(root.getNamespaceURI()))
		{
			violations.add(label + ": root element must be <svg> in " + SVG_NAMESPACE);
			return violations;
		}
		if (root.getAttribute("viewBox").isBlank()) {
			violations.add(label + ": missing non-empty viewBox attribute");
		}

		final NodeList elements = doc.getElementsByTagName("*");
		for (int i = 0; i < elements.getLength(); i++) {
			final Node node = elements.item(i);
			if (!(node instanceof Element)) continue;
			final Element el = (Element) node;
			final String localName = el.getLocalName() != null ? el.getLocalName()
				: el.getTagName();
			final String lower = localName.toLowerCase(Locale.ROOT);
			if (DISALLOWED_SVG_ELEMENTS.contains(lower)) {
				violations.add(label + ": disallowed <" + localName + "> element");
			}
			if ("style".equals(lower) && el.getTextContent().toLowerCase(Locale.ROOT)
				.contains("@import"))
			{
				violations.add(label + ": disallowed @import inside <style>");
			}
			final String inlineStyle = el.getAttribute("style");
			if (!inlineStyle.isEmpty() && inlineStyle.toLowerCase(Locale.ROOT)
				.contains("@import"))
			{
				violations.add(label + ": disallowed @import inside style attribute");
			}
		}

		final Matcher urlMatcher = EXTERNAL_URL_PATTERN.matcher(content);
		while (urlMatcher.find()) {
			final String url = urlMatcher.group();
			if (!SVG_NAMESPACE.equals(url)) {
				violations.add(label +
					": external URL not allowed in self-contained repo SVG: " + url);
			}
		}
		return violations;
	}

	static List<String> findBrokenLocalImages(final Path markdownFile,
		final String content)
	{
		final String stripped = FENCED_CODE_BLOCK_PATTERN.matcher(content)
			.replaceAll("");
		final List<String> targets = new ArrayList<>();
		collectMatches(MARKDOWN_IMAGE_PATTERN, stripped, targets);
		collectMatches(HTML_IMAGE_PATTERN, stripped, targets);

		final List<String> violations = new ArrayList<>();
		final Path parent = markdownFile.getParent();
		for (final String rawTarget : targets) {
			final String lower = rawTarget.toLowerCase(Locale.ROOT);
			if (lower.startsWith("http://") || lower.startsWith("https://") ||
				lower.startsWith("data:") || lower.startsWith("#"))
			{
				continue;
			}
			String cleanPath = rawTarget;
			final int hashIdx = cleanPath.indexOf('#');
			if (hashIdx >= 0) cleanPath = cleanPath.substring(0, hashIdx);
			final int queryIdx = cleanPath.indexOf('?');
			if (queryIdx >= 0) cleanPath = cleanPath.substring(0, queryIdx);
			if (cleanPath.isBlank()) continue;

			final Path resolved = parent.resolve(cleanPath).normalize();
			if (!Files.isRegularFile(resolved)) {
				violations.add(markdownFile.getFileName() + ": missing image target '" +
					rawTarget + "'");
			}
		}
		return violations;
	}

	static List<String> findMissingDependencies(final String techSummary,
		final PomDependencies pomDeps)
	{
		final List<String> violations = new ArrayList<>();

		final List<String[]> keyDepRows = parseTableRows(extractSection(techSummary,
			"## Key Dependencies Summary"));
		if (keyDepRows.isEmpty()) {
			violations.add("Missing or empty '## Key Dependencies Summary' table");
		}
		for (final String[] cols : keyDepRows) {
			if (cols.length < 1) continue;
			for (final String token : extractBacktickTokens(cols[0])) {
				if (!pomDeps.contains(token)) {
					violations.add("Key Dependencies Summary references '" + token +
						"', which is not declared in pom.xml");
				}
			}
		}

		final List<String[]> providerRows = parseTableRows(extractSection(
			techSummary, "### Provider Plugin System"));
		if (providerRows.isEmpty()) {
			violations.add("Missing or empty '### Provider Plugin System' table");
		}
		for (final String[] cols : providerRows) {
			if (cols.length < 2) continue;
			for (final String token : extractBacktickTokens(cols[1])) {
				if (!pomDeps.contains(token)) {
					violations.add("Provider Plugin System references backend '" + token +
						"', which is not declared in pom.xml");
				}
			}
		}
		return violations;
	}

	static List<String> findTechnicalSummaryClassIssues(final String techSummary,
		final JavaSourceIndex sources)
	{
		final List<String> violations = new ArrayList<>();
		checkProviderPluginSection(techSummary, sources, violations);
		checkBuiltInToolsSection(techSummary, sources, violations);
		checkExtensionPointsSection(techSummary, sources, violations);
		checkUiEntryPointsSection(techSummary, sources, violations);
		return violations;
	}

	private static void checkProviderPluginSection(final String techSummary,
		final JavaSourceIndex sources, final List<String> violations)
	{
		final List<String[]> providerRows = parseTableRows(extractSection(
			techSummary, "### Provider Plugin System"));
		if (providerRows.isEmpty()) {
			violations.add("Missing or empty '### Provider Plugin System' table");
		}
		for (final String[] cols : providerRows) {
			if (cols.length < 1) continue;
			for (final String token : extractBacktickTokens(cols[0])) {
				if (!sources.allTypes.contains(token)) {
					violations.add("Provider Plugin System lists missing class '" +
						token + "'");
				}
			}
		}
	}

	private static void checkBuiltInToolsSection(final String techSummary,
		final JavaSourceIndex sources, final List<String> violations)
	{
		final Set<String> documentedTools = extractBoldBulletsAfter(techSummary,
			"Built-in tools include:");
		if (documentedTools.isEmpty()) {
			violations.add("Missing or empty 'Built-in tools include:' list");
		}
		for (final String toolClass : documentedTools) {
			if (!sources.allTypes.contains(toolClass)) {
				violations.add("Built-in tools list references missing class '" +
					toolClass + "'");
			}
		}
		for (final String actualPlugin : sources.aiToolPlugins) {
			if (!documentedTools.contains(actualPlugin)) {
				violations.add("AiToolPlugin '" + actualPlugin +
					"' is missing from 'Built-in tools include:' in doc/TECHNICAL_SUMMARY.md");
			}
		}
	}

	private static void checkExtensionPointsSection(final String techSummary,
		final JavaSourceIndex sources, final List<String> violations)
	{
		final List<String[]> extRows = parseTableRows(extractSection(techSummary,
			"## Extension Points"));
		if (extRows.isEmpty()) {
			violations.add("Missing or empty '## Extension Points' table");
		}
		final Set<String> documentedExtTypes = new HashSet<>();
		for (final String[] cols : extRows) {
			if (cols.length < 2) continue;
			for (final String token : extractBacktickTokens(cols[1])) {
				if (JAVA_TYPE_NAME_PATTERN.matcher(token).matches()) {
					documentedExtTypes.add(token);
					if (!sources.allTypes.contains(token)) {
						violations.add("Extension Points lists missing type '" + token +
							"'");
					}
				}
			}
		}
		for (final String pluginInterface : sources.singletonPluginInterfaces) {
			if (!documentedExtTypes.contains(pluginInterface)) {
				violations.add("SingletonPlugin interface '" + pluginInterface +
					"' is missing from '## Extension Points' in doc/TECHNICAL_SUMMARY.md");
			}
		}
	}

	private static void checkUiEntryPointsSection(final String techSummary,
		final JavaSourceIndex sources, final List<String> violations)
	{
		final Set<String> uiCommands = extractBoldBulletsInSection(extractSection(
			techSummary, "## UI and Entry Points"));
		if (uiCommands.isEmpty()) {
			violations.add("Missing or empty '## UI and Entry Points' command list");
		}
		for (final String cmdClass : uiCommands) {
			if (!sources.allTypes.contains(cmdClass)) {
				violations.add("UI and Entry Points lists missing class '" + cmdClass +
					"'");
			}
		}
	}

	static PomDependencies parsePomDependencies(final String pomXml) {
		final Document doc;
		try {
			doc = parseXmlQuietly(pomXml);
		}
		catch (final SAXException | IOException e) {
			throw new IllegalStateException("Failed to parse pom.xml", e);
		}
		final Set<String> artifactIds = new HashSet<>();
		final Set<String> coords = new HashSet<>();
		final NodeList deps = doc.getElementsByTagName("dependency");
		for (int i = 0; i < deps.getLength(); i++) {
			final Node node = deps.item(i);
			if (!(node instanceof Element)) continue;
			final Element dep = (Element) node;
			final String groupId = childText(dep, "groupId");
			final String artifactId = childText(dep, "artifactId");
			if (!artifactId.isEmpty()) {
				artifactIds.add(artifactId);
				if (!groupId.isEmpty()) {
					coords.add(groupId + ":" + artifactId);
				}
			}
		}
		return new PomDependencies(artifactIds, coords);
	}

	private static JavaSourceIndex indexJavaSources(final Path javaSrcRoot)
		throws IOException
	{
		final Set<String> allTypes = new HashSet<>();
		final Set<String> aiToolPlugins = new LinkedHashSet<>();
		final Set<String> singletonPluginInterfaces = new LinkedHashSet<>();

		try (Stream<Path> stream = Files.walk(javaSrcRoot)) {
			final List<Path> javaFiles = stream.filter(Files::isRegularFile)
				.filter(p -> p.getFileName().toString().endsWith(".java"))
				.sorted()
				.toList();
			for (final Path file : javaFiles) {
				final String fileName = file.getFileName().toString();
				final String simpleName = fileName.substring(0,
					fileName.length() - ".java".length());
				allTypes.add(simpleName);

				final String src = Files.readString(file, StandardCharsets.UTF_8);
				if (AI_TOOL_PLUGIN_PATTERN.matcher(src).find()) {
					aiToolPlugins.add(simpleName);
				}
				final Matcher ifaceMatcher = SINGLETON_PLUGIN_INTERFACE_PATTERN
					.matcher(src);
				if (ifaceMatcher.find()) {
					singletonPluginInterfaces.add(ifaceMatcher.group(1));
				}
			}
		}
		return new JavaSourceIndex(allTypes, aiToolPlugins,
			singletonPluginInterfaces);
	}

	private static Document parseXmlQuietly(final String xml)
		throws SAXException, IOException
	{
		final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		try {
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setFeature(
				"http://apache.org/xml/features/disallow-doctype-decl", true);
			final DocumentBuilder builder = factory.newDocumentBuilder();
			builder.setErrorHandler(new ErrorHandler() {

				@Override
				public void warning(final SAXParseException e) {
				}

				@Override
				public void error(final SAXParseException e) throws SAXException {
					throw e;
				}

				@Override
				public void fatalError(final SAXParseException e) throws SAXException {
					throw e;
				}
			});
			return builder.parse(new InputSource(new StringReader(xml)));
		}
		catch (final ParserConfigurationException e) {
			throw new IllegalStateException("XML parser configuration failed", e);
		}
	}

	private static String childText(final Element parent, final String tagName) {
		final NodeList children = parent.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			final Node child = children.item(i);
			if (child instanceof Element && tagName.equals(child.getLocalName())) {
				return child.getTextContent().trim();
			}
		}
		return "";
	}

	private static void collectMatches(final Pattern pattern, final String text,
		final List<String> dest)
	{
		final Matcher matcher = pattern.matcher(text);
		while (matcher.find()) {
			dest.add(matcher.group(1));
		}
	}

	private static String extractSection(final String markdown,
		final String headingLine)
	{
		final int level = countLeadingHashes(headingLine);
		final String[] lines = markdown.split("\\R");
		final StringBuilder out = new StringBuilder();
		boolean capturing = false;
		for (final String line : lines) {
			final String trimmed = line.trim();
			if (!capturing) {
				if (trimmed.equals(headingLine)) {
					capturing = true;
				}
				continue;
			}
			final int lineLevel = countLeadingHashes(trimmed);
			if (lineLevel > 0 && lineLevel <= level) {
				break;
			}
			out.append(line).append('\n');
		}
		return out.toString();
	}

	private static int countLeadingHashes(final String text) {
		int count = 0;
		while (count < text.length() && text.charAt(count) == '#') {
			count++;
		}
		return count > 0 && count < text.length() && text.charAt(count) == ' '
			? count : 0;
	}

	private static List<String[]> parseTableRows(final String section) {
		final String[] lines = section.split("\\R");
		final List<String[]> rows = new ArrayList<>();
		boolean sawSeparator = false;
		for (final String rawLine : lines) {
			final String line = rawLine.trim();
			if (!line.startsWith("|")) {
				if (sawSeparator) break;
				continue;
			}
			if (line.matches("^\\|[\\s:\\-|]+\\|$")) {
				sawSeparator = true;
				continue;
			}
			if (!sawSeparator) continue;
			final String inner = line.endsWith("|") ? line.substring(1,
				line.length() - 1) : line.substring(1);
			final String[] parts = inner.split("\\|");
			for (int i = 0; i < parts.length; i++) {
				parts[i] = parts[i].trim();
			}
			rows.add(parts);
		}
		return rows;
	}

	private static List<String> extractBacktickTokens(final String cell) {
		final List<String> tokens = new ArrayList<>();
		final Matcher matcher = BACKTICK_TOKEN_PATTERN.matcher(cell);
		while (matcher.find()) {
			tokens.add(matcher.group(1).trim());
		}
		return tokens;
	}

	private static Set<String> extractBoldBulletsAfter(final String markdown,
		final String markerLine)
	{
		final String[] lines = markdown.split("\\R");
		final Set<String> items = new LinkedHashSet<>();
		boolean capturing = false;
		for (final String line : lines) {
			if (!capturing) {
				if (line.trim().equals(markerLine)) {
					capturing = true;
				}
				continue;
			}
			final Matcher matcher = BOLD_BACKTICK_BULLET_PATTERN.matcher(line);
			if (matcher.find()) {
				items.add(matcher.group(1));
			}
			else if (line.trim().isEmpty()) {
				break;
			}
		}
		return items;
	}

	private static Set<String> extractBoldBulletsInSection(final String section) {
		final Set<String> items = new LinkedHashSet<>();
		for (final String line : section.split("\\R")) {
			final Matcher matcher = BOLD_BACKTICK_BULLET_PATTERN.matcher(line);
			if (matcher.find()) {
				items.add(matcher.group(1));
			}
		}
		return items;
	}

	static final class PomDependencies {

		private final Set<String> artifactIds;
		private final Set<String> coordinates;

		PomDependencies(final Set<String> artifactIds,
			final Set<String> coordinates)
		{
			this.artifactIds = Collections.unmodifiableSet(artifactIds);
			this.coordinates = Collections.unmodifiableSet(coordinates);
		}

		boolean contains(final String token) {
			return token.contains(":") ? coordinates.contains(token)
				: artifactIds.contains(token);
		}
	}

	static final class JavaSourceIndex {

		private final Set<String> allTypes;
		private final Set<String> aiToolPlugins;
		private final Set<String> singletonPluginInterfaces;

		JavaSourceIndex(final Set<String> allTypes,
			final Set<String> aiToolPlugins,
			final Set<String> singletonPluginInterfaces)
		{
			this.allTypes = allTypes;
			this.aiToolPlugins = aiToolPlugins;
			this.singletonPluginInterfaces = singletonPluginInterfaces;
		}
	}
}
