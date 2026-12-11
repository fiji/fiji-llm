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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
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
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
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
	private static final String SHARED_ICONS_FILE = "shared-icons.svg";
	private static final String SHARED_STYLES_BEGIN = "/* BEGIN SHARED STYLES */";
	private static final String SHARED_STYLES_END = "/* END SHARED STYLES */";
	private static final String STANDARD_CANVAS_VIEWBOX = "0 0 1600 900";
	private static final Set<String> ALLOWED_MARKER_VIEWBOXES = Set.of(
		"0 0 21 19", "0 0 19 17");
	private static final Set<String> DISALLOWED_SVG_ELEMENTS = Set.of("script",
		"image", "foreignobject");
	private static final List<String> COLOR_ATTRIBUTES = List.of("fill", "stroke",
		"stop-color", "flood-color", "lighting-color", "color", "style");

	private static final Pattern EXTERNAL_URL_PATTERN = Pattern.compile(
		"https?://[^\\s\"'<>)]+");
	private static final Pattern CSS_FONT_SIZE_PATTERN = Pattern.compile(
		"font-size\\s*:\\s*([^;}\\s]+)", Pattern.CASE_INSENSITIVE);
	private static final Pattern CSS_CLASS_DECL_PATTERN = Pattern.compile(
		"\\.([A-Za-z_][A-Za-z0-9_-]*)\\s*\\{");
	private static final Pattern CSS_COMMENT_PATTERN = Pattern.compile(
		"/\\*.*?\\*/", Pattern.DOTALL);
	private static final Pattern HEX_COLOR_PATTERN = Pattern.compile(
		"#(?:[0-9a-fA-F]{8}|[0-9a-fA-F]{6}|[0-9a-fA-F]{3})(?![0-9a-fA-F])");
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
		final List<Path> svgFiles = listRepositorySvgs(imagesDir);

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
	public void testSharedIconsLibraryIsValid() throws IOException {
		final Path sharedIconsFile = repoRoot().resolve("doc").resolve("images")
			.resolve(SHARED_ICONS_FILE);
		assertTrue("Expected doc/images/shared-icons.svg to exist",
			Files.isRegularFile(sharedIconsFile));

		final String content = Files.readString(sharedIconsFile,
			StandardCharsets.UTF_8);
		final List<String> violations = validateSharedIconsLibrary(
			"doc/images/" + SHARED_ICONS_FILE, content);
		assertTrue("Shared icon library violations:\n" + String.join("\n",
			violations), violations.isEmpty());
	}

	@Test
	public void testRepositorySvgsFollowSharedStyleContract() throws IOException {
		final Path imagesDir = repoRoot().resolve("doc").resolve("images");
		final Path sharedCssFile = imagesDir.resolve("shared-styles.css");
		final Path sharedIconsFile = imagesDir.resolve(SHARED_ICONS_FILE);
		assertTrue("Expected doc/images/shared-styles.css to exist",
			Files.isRegularFile(sharedCssFile));
		assertTrue("Expected doc/images/shared-icons.svg to exist",
			Files.isRegularFile(sharedIconsFile));

		final SharedSvgStyle style = parseSharedSvgStyle(Files.readString(
			sharedCssFile, StandardCharsets.UTF_8));
		final SharedSvgIcons icons = parseSharedSvgIcons(Files.readString(
			sharedIconsFile, StandardCharsets.UTF_8));
		final List<Path> svgFiles = listDiagramSvgs(imagesDir);

		final List<String> violations = new ArrayList<>();
		for (final Path svgFile : svgFiles) {
			final String label = repoRoot().relativize(svgFile).toString();
			final String content = Files.readString(svgFile, StandardCharsets.UTF_8);
			violations.addAll(validateSvgStyle(label, content, style));
			violations.addAll(validateSvgIcons(label, content, icons));
		}
		assertTrue("SVG style or icon contract violations:\n" + String.join("\n",
			violations), violations.isEmpty());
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
	public void testSvgStyleValidatorRejectsStyleAndGeometryDrift() {
		final String sampleCss =
			"/* Ignored comment color #123456 */\n" +
				":root { --w: #ffffff; --g1: #173a36; --g2: #2b4542; --g3: #0f6e5e; " +
				"--g4: #e3efed; --g5: #e3f3ed; --g6: #c4d3dc; --g7: #3a5f5b; }\n" +
				SHARED_STYLES_BEGIN + "\n" +
				".font { font-family: system-ui, sans-serif; }\n" +
				".guard-head { font-size: 24px; font-weight: 700; fill: #173a36; }\n" +
				".guard-body { font-size: 17px; font-weight: 500; fill: #2b4542; }\n" +
				SHARED_STYLES_END + "\n";
		final SharedSvgStyle style = parseSharedSvgStyle(sampleCss);

		final String sharedBlock =
			"/* BEGIN SHARED STYLES */\n" +
				".font { font-family: system-ui, sans-serif; }\n" +
				".guard-head { font-size: 24px; font-weight: 700; fill: #173a36; }\n" +
				".guard-body { font-size: 17px; font-weight: 500; fill: #2b4542; }\n" +
				"/* END SHARED STYLES */\n";

		final String validSvg =
			"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 1600 900\">" +
				"<defs><style>" + sharedBlock + "</style>" +
				"<marker id=\"a\" viewBox=\"0 0 21 19\" markerUnits=\"userSpaceOnUse\"/></defs>" +
				"<g id=\"safeguards-bar\">" +
				"<rect x=\"90\" y=\"680\" width=\"1420\" height=\"160\" rx=\"18\" fill=\"#ffffff\"/>" +
				"<line x1=\"280\" y1=\"680\" x2=\"280\" y2=\"840\" stroke=\"#c4d3dc\"/>" +
				"<text x=\"185\" y=\"802\" class=\"font guard-head\">Safeguards</text>" +
				"<g id=\"safeguard-one\"><rect x=\"306\" y=\"704\" width=\"42\" height=\"42\" rx=\"10\" fill=\"#e3f3ed\"/></g>" +
				"<line x1=\"690\" y1=\"706\" x2=\"690\" y2=\"814\" stroke=\"#c4d3dc\"/>" +
				"<line x1=\"1100\" y1=\"706\" x2=\"1100\" y2=\"814\" stroke=\"#c4d3dc\"/>" +
				"</g></svg>";
		assertTrue("Expected valid styled SVG to pass: " + validateSvgStyle("ok.svg",
			validSvg, style), validateSvgStyle("ok.svg", validSvg, style).isEmpty());

		final String driftedStyle = validSvg.replace("font-size: 17px;",
			"font-size: 17.5px;");
		assertTrue(validateSvgStyle("drifted.svg", driftedStyle, style).stream()
			.anyMatch(v -> v.contains("diverges from doc/images/shared-styles.css")));

		final String shadowedClass = validSvg.replace("</style>",
			".guard-body { font-size: 24px; }</style>");
		assertTrue(validateSvgStyle("shadow.svg", shadowedClass, style).stream()
			.anyMatch(v -> v.contains("redeclares shared class .guard-body")));

		final String unlistedInlineSize = validSvg.replace("</svg>",
			"<text font-size=\"18.5px\">x</text></svg>");
		assertTrue(validateSvgStyle("size.svg", unlistedInlineSize, style).stream()
			.anyMatch(v -> v.contains("unlisted font-size attribute '18.5px'")));

		final String offPaletteColor = validSvg.replace("fill=\"#ffffff\"",
			"fill=\"#123456\"");
		assertTrue(validateSvgStyle("color.svg", offPaletteColor, style).stream()
			.anyMatch(v -> v.contains("off-palette hex color '#123456'")));

		final String oddMarker = validSvg.replace("viewBox=\"0 0 21 19\"",
			"viewBox=\"0 0 23 21\"");
		assertTrue(validateSvgStyle("marker.svg", oddMarker, style).stream()
			.anyMatch(v -> v.contains("non-standard viewBox '0 0 23 21'")));

		final String squishedBar = validSvg.replace("height=\"160\"",
			"height=\"146\"");
		assertTrue(validateSvgStyle("bar.svg", squishedBar, style).stream()
			.anyMatch(v -> v.contains("#safeguards-bar outer rect")));

		final String shiftedBar = validSvg.replace("y=\"680\"", "y=\"676\"");
		assertTrue(validateSvgStyle("shifted-bar.svg", shiftedBar, style).stream()
			.anyMatch(v -> v.contains("#safeguards-bar outer rect")));

		final String smallIconTile = validSvg.replace("width=\"42\" height=\"42\"",
			"width=\"38\" height=\"38\"");
		assertTrue(validateSvgStyle("tile.svg", smallIconTile, style).stream()
			.anyMatch(v -> v.contains("icon tile must be 42x42")));
	}

	@Test
	public void testSvgIconValidatorRejectsDriftDuplicatesAndRawGroups() {
		final String libraryXml =
			"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 24 24\"><defs>" +
				"<symbol id=\"icon-chat\" viewBox=\"0 0 24 24\" overflow=\"visible\" fill=\"none\" stroke=\"currentColor\">" +
				"<circle cx=\"12\" cy=\"12\" r=\"9\"/></symbol>" +
				"<symbol id=\"icon-tools\" viewBox=\"0 0 24 24\" overflow=\"visible\" fill=\"none\" stroke=\"currentColor\">" +
				"<line x1=\"4\" y1=\"4\" x2=\"20\" y2=\"20\"/></symbol>" +
				"</defs></svg>";
		assertTrue(validateSharedIconsLibrary("shared-icons.svg", libraryXml)
			.isEmpty());

		final String badLibraryColor = libraryXml.replace("currentColor",
			"#1b6ec2");
		assertTrue(validateSharedIconsLibrary("shared-icons.svg", badLibraryColor)
			.stream().anyMatch(v -> v.contains("hardcoded hex color")));

		final SharedSvgIcons icons = parseSharedSvgIcons(libraryXml);
		final String validDiagram =
			"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 1600 900\"><defs>" +
				"<symbol id=\"icon-chat\" viewBox=\"0 0 24 24\" overflow=\"visible\" fill=\"none\" stroke=\"currentColor\">" +
				"<circle cx=\"12\" cy=\"12\" r=\"9\"/></symbol>" +
				"</defs><use href=\"#icon-chat\" x=\"10\" y=\"10\" width=\"24\" height=\"24\" color=\"#1b6ec2\"/></svg>";
		assertTrue(validateSvgIcons("ok.svg", validDiagram, icons).isEmpty());

		final String driftedSymbol = validDiagram.replace("r=\"9\"", "r=\"8\"");
		assertTrue(validateSvgIcons("drift.svg", driftedSymbol, icons).stream()
			.anyMatch(v -> v.contains("diverges from doc/images/shared-icons.svg")));

		final String unknownSymbol = validDiagram.replace("icon-chat",
			"icon-unknown");
		assertTrue(validateSvgIcons("unknown.svg", unknownSymbol, icons).stream()
			.anyMatch(v -> v.contains("not defined in doc/images/shared-icons.svg")));

		final String duplicateUse = validDiagram.replace("</svg>",
			"<use href=\"#icon-chat\" x=\"50\" y=\"10\" width=\"24\" height=\"24\" color=\"#1b6ec2\"/></svg>");
		assertTrue(validateSvgIcons("dup.svg", duplicateUse, icons).stream()
			.anyMatch(v -> v.contains("reuses icon '#icon-chat' more than once")));

		final String unusedSymbol = validDiagram.replace("</defs>",
			"<symbol id=\"icon-tools\" viewBox=\"0 0 24 24\" overflow=\"visible\" fill=\"none\" stroke=\"currentColor\">" +
				"<line x1=\"4\" y1=\"4\" x2=\"20\" y2=\"20\"/></symbol></defs>");
		assertTrue(validateSvgIcons("unused.svg", unusedSymbol, icons).stream()
			.anyMatch(v -> v.contains("unused <symbol id=\"icon-tools\">")));

		final String missingTarget = validDiagram.replace("</svg>",
			"<use href=\"#icon-tools\" x=\"50\" y=\"10\" width=\"24\" height=\"24\"/></svg>");
		assertTrue(validateSvgIcons("missing.svg", missingTarget, icons).stream()
			.anyMatch(v -> v.contains("references undefined symbol '#icon-tools'")));

		final String rawIconGroup = validDiagram.replace("</svg>",
			"<g transform=\"translate(10, 10) scale(1)\"><circle cx=\"5\" cy=\"5\" r=\"3\"/></g></svg>");
		assertTrue(validateSvgIcons("raw.svg", rawIconGroup, icons).stream()
			.anyMatch(v -> v.contains("raw transformed <g>")));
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

	private static List<Path> listRepositorySvgs(final Path imagesDir)
		throws IOException
	{
		assertTrue("Expected doc/images directory to exist",
			Files.isDirectory(imagesDir));
		final List<Path> svgFiles;
		try (Stream<Path> stream = Files.list(imagesDir)) {
			svgFiles = stream.filter(path -> path.getFileName().toString()
				.toLowerCase(Locale.ROOT).endsWith(".svg")).sorted().toList();
		}
		assertFalse("Expected at least one SVG file under doc/images/",
			svgFiles.isEmpty());
		return svgFiles;
	}

	static SharedSvgStyle parseSharedSvgStyle(final String cssContent) {
		final List<String> sharedLines = extractDelimitedLines(cssContent);
		assertFalse("Expected non-empty " + SHARED_STYLES_BEGIN + " ... " +
			SHARED_STYLES_END + " block in shared-styles.css", sharedLines.isEmpty());

		final Set<String> sharedClasses = new LinkedHashSet<>();
		final Set<String> allowedFontSizes = new LinkedHashSet<>();
		for (final String line : sharedLines) {
			final Matcher cls = CSS_CLASS_DECL_PATTERN.matcher(line);
			while (cls.find()) {
				sharedClasses.add(cls.group(1));
			}
			final Matcher sz = CSS_FONT_SIZE_PATTERN.matcher(line);
			while (sz.find()) {
				allowedFontSizes.add(sz.group(1).toLowerCase(Locale.ROOT));
			}
		}

		final Set<String> allowedColors = new LinkedHashSet<>();
		final String cssWithoutComments = CSS_COMMENT_PATTERN.matcher(cssContent)
			.replaceAll("");
		final Matcher colorMatcher = HEX_COLOR_PATTERN.matcher(cssWithoutComments);
		while (colorMatcher.find()) {
			allowedColors.add(colorMatcher.group().toLowerCase(Locale.ROOT));
		}

		return new SharedSvgStyle(sharedLines, sharedClasses, allowedFontSizes,
			allowedColors);
	}

	static List<String> validateSvgStyle(final String label, final String content,
		final SharedSvgStyle style)
	{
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
		if (root == null) return violations;
		if (!STANDARD_CANVAS_VIEWBOX.equals(root.getAttribute("viewBox").trim())) {
			violations.add(label + ": expected canonical viewBox \"" +
				STANDARD_CANVAS_VIEWBOX + "\", got \"" + root.getAttribute("viewBox") +
				"\"");
		}

		validateSvgStyleBlock(label, doc, style, violations);
		validateSvgElementsStyle(label, doc, style, violations);
		return violations;
	}

	private static void validateSvgStyleBlock(final String label,
		final Document doc, final SharedSvgStyle style,
		final List<String> violations)
	{
		final NodeList styleNodes = doc.getElementsByTagNameNS("*", "style");
		if (styleNodes.getLength() == 0) {
			violations.add(label + ": missing <style> block");
			return;
		}
		final StringBuilder allStyleText = new StringBuilder();
		for (int i = 0; i < styleNodes.getLength(); i++) {
			allStyleText.append(styleNodes.item(i).getTextContent()).append('\n');
		}
		final String css = allStyleText.toString();
		final List<String> embeddedShared = extractDelimitedLines(css);
		if (embeddedShared.isEmpty()) {
			violations.add(label + ": missing " + SHARED_STYLES_BEGIN + " ... " +
				SHARED_STYLES_END + " block inside <style>");
		}
		else if (!style.sharedCssLines.equals(embeddedShared)) {
			violations.add(label +
				": shared <style> block diverges from doc/images/shared-styles.css");
		}

		final String outsideShared = stripDelimitedBlock(css);
		final Matcher cls = CSS_CLASS_DECL_PATTERN.matcher(outsideShared);
		while (cls.find()) {
			final String className = cls.group(1);
			if (style.sharedClassNames.contains(className)) {
				violations.add(label + ": diagram-local <style> redeclares shared class ." +
					className);
			}
		}

		checkCssFontSizes(label, "<style>", css, style, violations);
		checkHexColors(label, "<style>", css, style, violations);
	}

	private static void validateSvgElementsStyle(final String label,
		final Document doc, final SharedSvgStyle style,
		final List<String> violations)
	{
		final NodeList elements = doc.getElementsByTagName("*");
		for (int i = 0; i < elements.getLength(); i++) {
			final Node node = elements.item(i);
			if (!(node instanceof Element)) continue;
			final Element el = (Element) node;
			final String localName = el.getLocalName() != null ? el.getLocalName()
				: el.getTagName();
			final String lower = localName.toLowerCase(Locale.ROOT);

			final String fontSizeAttr = el.getAttribute("font-size").trim();
			if (!fontSizeAttr.isEmpty() && !style.allowedFontSizes.contains(
				fontSizeAttr.toLowerCase(Locale.ROOT)))
			{
				violations.add(label + ": unlisted font-size attribute '" + fontSizeAttr +
					"' on <" + localName + ">");
			}
			final String inlineStyle = el.getAttribute("style");
			if (!inlineStyle.isEmpty()) {
				checkCssFontSizes(label, "<" + localName + " style>", inlineStyle,
					style, violations);
			}
			for (final String attr : COLOR_ATTRIBUTES) {
				final String value = el.getAttribute(attr);
				if (!value.isEmpty()) {
					checkHexColors(label, "<" + localName + " " + attr + ">", value,
						style, violations);
				}
			}

			if ("marker".equals(lower)) {
				validateMarkerElement(label, el, violations);
			}
			if ("g".equals(lower) && "safeguards-bar".equals(el.getAttribute("id"))) {
				validateSafeguardsBar(label, el, violations);
			}
		}
	}

	private static void validateMarkerElement(final String label,
		final Element marker, final List<String> violations)
	{
		final String id = marker.getAttribute("id");
		final String viewBox = marker.getAttribute("viewBox").trim();
		if (!ALLOWED_MARKER_VIEWBOXES.contains(viewBox)) {
			violations.add(label + ": marker '" + id +
				"' uses non-standard viewBox '" + viewBox + "' (expected one of " +
				ALLOWED_MARKER_VIEWBOXES + ")");
		}
		if (!"userSpaceOnUse".equals(marker.getAttribute("markerUnits").trim())) {
			violations.add(label + ": marker '" + id +
				"' must set markerUnits=\"userSpaceOnUse\"");
		}
	}

	private static void validateSafeguardsBar(final String label,
		final Element bar, final List<String> violations)
	{
		Element outerRect = null;
		final Set<String> verticalLineXs = new HashSet<>();
		int guardHeadCount = 0;
		int itemGroupCount = 0;

		final NodeList children = bar.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			final Node child = children.item(i);
			if (!(child instanceof Element)) continue;
			final Element el = (Element) child;
			final String name = (el.getLocalName() != null ? el.getLocalName()
				: el.getTagName()).toLowerCase(Locale.ROOT);
			if ("rect".equals(name) && outerRect == null) {
				outerRect = el;
			}
			else if ("line".equals(name)) {
				final String x1 = el.getAttribute("x1").trim();
				final String x2 = el.getAttribute("x2").trim();
				if (!x1.isEmpty() && x1.equals(x2)) {
					verticalLineXs.add(x1);
				}
			}
			else if ("text".equals(name) && hasCssClass(el, "guard-head")) {
				guardHeadCount++;
			}
			else if ("g".equals(name) && !el.getAttribute("id").isBlank()) {
				itemGroupCount++;
				final Element iconTile = firstDirectChild(el, "rect");
				if (iconTile == null || !"42".equals(iconTile.getAttribute("width")
					.trim()) || !"42".equals(iconTile.getAttribute("height").trim()) ||
					!"10".equals(iconTile.getAttribute("rx").trim()))
				{
					violations.add(label + ": safeguards item '" + el.getAttribute("id") +
						"' icon tile must be 42x42 rx=\"10\"");
				}
			}
		}

		if (outerRect == null || !"90".equals(outerRect.getAttribute("x").trim()) ||
			!"680".equals(outerRect.getAttribute("y").trim()) || !"1420".equals(
				outerRect.getAttribute("width").trim()) || !"160".equals(outerRect
					.getAttribute("height").trim()) || !"18".equals(outerRect
						.getAttribute("rx").trim()))
		{
			violations.add(label +
				": #safeguards-bar outer rect must use x=\"90\" y=\"680\" width=\"1420\" height=\"160\" rx=\"18\"");
		}
		for (final String expectedX : List.of("280", "690", "1100")) {
			if (!verticalLineXs.contains(expectedX)) {
				violations.add(label +
					": #safeguards-bar missing canonical vertical divider at x=\"" +
					expectedX + "\"");
			}
		}
		if (guardHeadCount != 1) {
			violations.add(label +
				": #safeguards-bar must have a single .guard-head text line (found " +
				guardHeadCount + ")");
		}
		if (itemGroupCount == 0) {
			violations.add(label +
				": #safeguards-bar must contain named safeguard item groups");
		}
	}

	private static Element firstDirectChild(final Element parent,
		final String localName)
	{
		final NodeList children = parent.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			final Node child = children.item(i);
			if (!(child instanceof Element)) continue;
			final Element el = (Element) child;
			final String name = (el.getLocalName() != null ? el.getLocalName()
				: el.getTagName()).toLowerCase(Locale.ROOT);
			if (localName.equals(name)) return el;
		}
		return null;
	}

	private static boolean hasCssClass(final Element el, final String className) {
		final String classes = el.getAttribute("class").trim();
		if (classes.isEmpty()) return false;
		for (final String token : classes.split("\\s+")) {
			if (className.equals(token)) return true;
		}
		return false;
	}

	private static void checkCssFontSizes(final String label, final String where,
		final String css, final SharedSvgStyle style, final List<String> violations)
	{
		final Matcher matcher = CSS_FONT_SIZE_PATTERN.matcher(css);
		while (matcher.find()) {
			final String size = matcher.group(1).toLowerCase(Locale.ROOT);
			if (!style.allowedFontSizes.contains(size)) {
				violations.add(label + ": unlisted font-size '" + size + "' in " +
					where);
			}
		}
	}

	private static void checkHexColors(final String label, final String where,
		final String text, final SharedSvgStyle style,
		final List<String> violations)
	{
		final Matcher matcher = HEX_COLOR_PATTERN.matcher(text);
		while (matcher.find()) {
			final String hex = matcher.group().toLowerCase(Locale.ROOT);
			if (!style.allowedColors.contains(hex)) {
				violations.add(label + ": off-palette hex color '" + hex + "' in " +
					where);
			}
		}
	}

	private static List<Path> listDiagramSvgs(final Path imagesDir)
		throws IOException
	{
		final List<Path> diagramSvgs = listRepositorySvgs(imagesDir).stream()
			.filter(path -> !SHARED_ICONS_FILE.equalsIgnoreCase(path.getFileName()
				.toString())).toList();
		assertFalse("Expected at least one diagram SVG under doc/images/",
			diagramSvgs.isEmpty());
		return diagramSvgs;
	}

	static List<String> validateSharedIconsLibrary(final String label,
		final String content)
	{
		final List<String> violations = new ArrayList<>();
		final Document doc;
		try {
			doc = parseXmlQuietly(content);
		}
		catch (final SAXException | IOException e) {
			violations.add(label + ": invalid XML (" + e.getMessage() + ")");
			return violations;
		}

		final NodeList symbols = doc.getElementsByTagNameNS("*", "symbol");
		if (symbols.getLength() == 0) {
			violations.add(label + ": expected at least one <symbol> definition");
			return violations;
		}
		final Set<String> seenIds = new HashSet<>();
		for (int i = 0; i < symbols.getLength(); i++) {
			final Element symbol = (Element) symbols.item(i);
			final String id = symbol.getAttribute("id").trim();
			if (id.isEmpty() || !id.startsWith("icon-")) {
				violations.add(label + ": <symbol> id must start with 'icon-' (got '" +
					id + "')");
			}
			else if (!seenIds.add(id)) {
				violations.add(label + ": duplicate <symbol id=\"" + id + "\">");
			}
			if (symbol.getAttribute("viewBox").isBlank()) {
				violations.add(label + ": <symbol id=\"" + id +
					"\"> missing viewBox");
			}
			if (!"visible".equals(symbol.getAttribute("overflow").trim())) {
				violations.add(label + ": <symbol id=\"" + id +
					"\"> must set overflow=\"visible\"");
			}
			final String canonical = canonicalizeElement(symbol);
			final Matcher hex = HEX_COLOR_PATTERN.matcher(canonical);
			if (hex.find()) {
				violations.add(label + ": <symbol id=\"" + id +
					"\"> contains hardcoded hex color '" + hex.group() +
					"' (use currentColor instead)");
			}
		}
		return violations;
	}

	static SharedSvgIcons parseSharedSvgIcons(final String content) {
		final Document doc;
		try {
			doc = parseXmlQuietly(content);
		}
		catch (final SAXException | IOException e) {
			throw new IllegalStateException("Failed to parse shared-icons.svg", e);
		}
		final Map<String, String> symbols = new LinkedHashMap<>();
		final NodeList nodes = doc.getElementsByTagNameNS("*", "symbol");
		for (int i = 0; i < nodes.getLength(); i++) {
			final Element symbol = (Element) nodes.item(i);
			final String id = symbol.getAttribute("id").trim();
			if (!id.isEmpty()) {
				symbols.put(id, canonicalizeElement(symbol));
			}
		}
		return new SharedSvgIcons(symbols);
	}

	static List<String> validateSvgIcons(final String label, final String content,
		final SharedSvgIcons icons)
	{
		final List<String> violations = new ArrayList<>();
		final Document doc;
		try {
			doc = parseXmlQuietly(content);
		}
		catch (final SAXException | IOException e) {
			violations.add(label + ": invalid XML (" + e.getMessage() + ")");
			return violations;
		}

		final Set<String> definedSymbols = new LinkedHashSet<>();
		final NodeList symbolNodes = doc.getElementsByTagNameNS("*", "symbol");
		for (int i = 0; i < symbolNodes.getLength(); i++) {
			final Element symbol = (Element) symbolNodes.item(i);
			final String id = symbol.getAttribute("id").trim();
			if (id.isEmpty()) {
				violations.add(label + ": <symbol> missing id");
				continue;
			}
			if (!definedSymbols.add(id)) {
				violations.add(label + ": duplicate <symbol id=\"" + id + "\">");
			}
			final String expected = icons.canonicalSymbols.get(id);
			if (expected == null) {
				violations.add(label + ": <symbol id=\"" + id +
					"\"> is not defined in doc/images/" + SHARED_ICONS_FILE);
			}
			else if (!expected.equals(canonicalizeElement(symbol))) {
				violations.add(label + ": <symbol id=\"" + id +
					"\"> diverges from doc/images/" + SHARED_ICONS_FILE);
			}
		}

		final Set<String> usedIcons = new LinkedHashSet<>();
		final NodeList useNodes = doc.getElementsByTagNameNS("*", "use");
		for (int i = 0; i < useNodes.getLength(); i++) {
			final Element use = (Element) useNodes.item(i);
			final String href = use.getAttribute("href").trim();
			if (!href.startsWith("#") || href.length() == 1) {
				violations.add(label +
					": <use> must reference a local fragment href=\"#icon-...\" (got '" +
					href + "')");
				continue;
			}
			final String id = href.substring(1);
			if (!definedSymbols.contains(id)) {
				violations.add(label + ": <use> references undefined symbol '" + href +
					"'");
			}
			if (id.startsWith("icon-") && !usedIcons.add(id)) {
				violations.add(label + ": reuses icon '" + href +
					"' more than once in the same diagram");
			}
		}

		for (final String id : definedSymbols) {
			if (!usedIcons.contains(id)) {
				violations.add(label + ": unused <symbol id=\"" + id + "\">");
			}
		}

		final NodeList groups = doc.getElementsByTagNameNS("*", "g");
		for (int i = 0; i < groups.getLength(); i++) {
			final Element group = (Element) groups.item(i);
			if (!group.getAttribute("transform").isBlank()) {
				violations.add(label + ": raw transformed <g> ('" + group.getAttribute(
					"transform") + "') must use a canonical symbol from doc/images/" +
					SHARED_ICONS_FILE);
			}
		}
		return violations;
	}

	private static String canonicalizeElement(final Element el) {
		final StringBuilder out = new StringBuilder();
		final String name = el.getLocalName() != null ? el.getLocalName()
			: el.getTagName();
		out.append('<').append(name);
		final Map<String, String> attrs = new TreeMap<>();
		final NamedNodeMap map = el.getAttributes();
		for (int i = 0; i < map.getLength(); i++) {
			final Attr attr = (Attr) map.item(i);
			final String attrName = attr.getName();
			if (attrName.equals("xmlns") || attrName.startsWith("xmlns:")) continue;
			attrs.put(attrName, attr.getValue().trim().replaceAll("\\s+", " "));
		}
		for (final Map.Entry<String, String> entry : attrs.entrySet()) {
			out.append(' ').append(entry.getKey()).append("=\"").append(entry
				.getValue()).append('"');
		}
		out.append('>');
		final NodeList children = el.getChildNodes();
		for (int i = 0; i < children.getLength(); i++) {
			final Node child = children.item(i);
			if (child instanceof Element) {
				out.append(canonicalizeElement((Element) child));
			}
		}
		out.append("</").append(name).append('>');
		return out.toString();
	}

	private static List<String> extractDelimitedLines(final String text) {
		final int begin = text.indexOf(SHARED_STYLES_BEGIN);
		if (begin < 0) return Collections.emptyList();
		final int afterBegin = begin + SHARED_STYLES_BEGIN.length();
		final int end = text.indexOf(SHARED_STYLES_END, afterBegin);
		if (end < 0) return Collections.emptyList();

		final List<String> lines = new ArrayList<>();
		for (final String rawLine : text.substring(afterBegin, end).split("\\R")) {
			final String trimmed = rawLine.trim();
			if (!trimmed.isEmpty()) {
				lines.add(trimmed);
			}
		}
		return lines;
	}

	private static String stripDelimitedBlock(final String text) {
		final int begin = text.indexOf(SHARED_STYLES_BEGIN);
		if (begin < 0) return text;
		final int end = text.indexOf(SHARED_STYLES_END, begin + SHARED_STYLES_BEGIN
			.length());
		if (end < 0) return text;
		return text.substring(0, begin) + text.substring(end + SHARED_STYLES_END
			.length());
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

	static final class SharedSvgStyle {

		private final List<String> sharedCssLines;
		private final Set<String> sharedClassNames;
		private final Set<String> allowedFontSizes;
		private final Set<String> allowedColors;

		SharedSvgStyle(final List<String> sharedCssLines,
			final Set<String> sharedClassNames, final Set<String> allowedFontSizes,
			final Set<String> allowedColors)
		{
			this.sharedCssLines = Collections.unmodifiableList(sharedCssLines);
			this.sharedClassNames = Collections.unmodifiableSet(sharedClassNames);
			this.allowedFontSizes = Collections.unmodifiableSet(allowedFontSizes);
			this.allowedColors = Collections.unmodifiableSet(allowedColors);
		}
	}

	static final class SharedSvgIcons {

		private final Map<String, String> canonicalSymbols;

		SharedSvgIcons(final Map<String, String> canonicalSymbols) {
			this.canonicalSymbols = Collections.unmodifiableMap(canonicalSymbols);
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
