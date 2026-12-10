/*******************************************************************************
 * Copyright (c) 2026 Vector Informatik GmbH and others.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Generates the replacement icons and the mapping file of icon pack bundles
 * from an icon set, such as {@code iconpacks/eclipse-dual-tone}.
 * <p>
 * The icon set provides {@code icon-mapping.json} (each icon with the original
 * icons it replaces) and the icons in {@code dual-tone-icons/}. The file
 * {@code icon-packs.properties} in the folder that contains {@code bundles/}
 * with the pack bundles assigns the bundles of the originals to the packs. The
 * generator writes the icons replacing originals of the bundles assigned to the
 * given pack, without editor metadata, to {@code icons/} of the pack bundle and
 * the mapping to its {@code iconpack.properties}.
 * <p>
 * Run it without arguments in {@code iconpacks/eclipse-sdk} to generate all
 * packs of {@code icon-packs.properties} from {@code ../eclipse-dual-tone}, or
 * with {@code <icon set directory> <pack bundle directory>} to generate one
 * pack, as the Maven build of the icon packs does for every pack bundle.
 */
public class GenerateIconPack {

	/** Increment whenever the generated output changes for the same input. */
	private static final int GENERATOR_VERSION = 1;

	private static final String DEFAULT_ICON_SET = "eclipse-dual-tone";
	private static final String BUNDLES = "bundles";
	private static final String MAPPING_JSON = "icon-mapping.json";
	private static final String ICONS = "dual-tone-icons";
	private static final String ASSIGNMENT = "icon-packs.properties";
	private static final String IGNORED = "ignored";
	private static final String PACK_ICONS = "icons";
	private static final String PACK_MAPPING = "iconpack.properties";
	private static final Pattern IMAGE_EXTENSION = Pattern.compile("\\.(png|gif|svg|jpe?g|bmp|ico|tiff?)$",
			Pattern.CASE_INSENSITIVE);
	private static final Set<String> EDITOR_NAMESPACES = Set.of("http://www.inkscape.org/namespaces/inkscape",
			"http://sodipodi.sourceforge.net/DTD/sodipodi-0.dtd",
			"http://sodipodi.sourceforge.net/DTD/sodipodi-0.0.dtd");

	public static void main(String[] args) throws Exception {
		Path iconSet;
		List<Path> bundles;
		Path sdk = Path.of("").toAbsolutePath();
		if (args.length == 0 && Files.isRegularFile(sdk.resolve(ASSIGNMENT))) {
			iconSet = sdk.resolveSibling(DEFAULT_ICON_SET);
			bundles = readAssignment(sdk.resolve(ASSIGNMENT)).keySet().stream().filter(pack -> !pack.equals(IGNORED))
					.map(pack -> sdk.resolve(BUNDLES).resolve(pack)).toList();
		} else if (args.length == 2) {
			iconSet = Path.of(args[0]).toAbsolutePath().normalize();
			bundles = List.of(Path.of(args[1]).toAbsolutePath().normalize());
		} else {
			System.err.println("Usage, in iconpacks/eclipse-sdk: java icon-pack-generator/GenerateIconPack.java"
					+ " [<icon set directory> <pack bundle directory>]");
			System.exit(2);
			return;
		}
		List<String> errors = new ArrayList<>();
		for (Path bundle : bundles) {
			if (!Files.isDirectory(bundle)) {
				errors.add("Icon pack bundle " + bundle + " not found");
				continue;
			}
			List<String> packErrors = new ArrayList<>();
			int replaced = generate(iconSet, bundle, packErrors);
			packErrors.stream().filter(error -> !errors.contains(error)).forEach(errors::add);
			if (packErrors.isEmpty()) {
				System.out.println("Icon pack " + bundle.getFileName() + ": " + replaced + " original icons replaced");
			}
		}
		if (!errors.isEmpty()) {
			errors.forEach(error -> System.err.println("ERROR: " + error));
			System.exit(1);
		}
	}

	private static int generate(Path iconSet, Path bundle, List<String> errors) throws Exception {
		String pack = bundle.getFileName().toString();
		Path assignmentFile = bundle.getParent().getParent().resolve(ASSIGNMENT);
		Map<String, List<Pattern>> assignment = readAssignment(assignmentFile);
		if (!assignment.containsKey(pack)) {
			errors.add(assignmentFile + " assigns no bundles to the icon pack " + pack);
			return 0;
		}
		Map<String, String> iconByOriginal = new TreeMap<>();
		Set<String> unassignedBundles = new TreeSet<>();
		for (Map.Entry<String, List<String>> entry : readMapping(iconSet.resolve(MAPPING_JSON)).entrySet()) {
			String icon = entry.getKey();
			for (String original : entry.getValue()) {
				int slash = original.indexOf('/');
				if (slash <= 0 || slash == original.length() - 1) {
					errors.add("Invalid original icon '" + original + "' of " + icon + " in " + MAPPING_JSON);
					continue;
				}
				String owner = packOf(original.substring(0, slash), assignment, errors);
				if (owner == null) {
					unassignedBundles.add(original.substring(0, slash));
				} else if (owner.equals(pack)) {
					if (!Files.isRegularFile(iconSet.resolve(ICONS).resolve(icon))) {
						errors.add("Icon " + icon + " of " + MAPPING_JSON + " not found in " + ICONS);
					}
					String previous = iconByOriginal.putIfAbsent(original, icon);
					if (previous != null && !previous.equals(icon)) {
						errors.add(original + " is replaced by both " + previous + " and " + icon + " in " + MAPPING_JSON);
					}
				}
			}
		}
		unassignedBundles.forEach(name -> errors.add("Bundle " + name + " of " + MAPPING_JSON
				+ " is assigned to no icon pack in " + assignmentFile + ", add it to a pack or to '" + IGNORED + "'"));
		if (!errors.isEmpty()) {
			return 0;
		}
		Set<String> icons = new TreeSet<>(iconByOriginal.values());
		writeIcons(iconSet.resolve(ICONS), bundle.resolve(PACK_ICONS), icons);
		writeIfChanged(bundle.resolve(PACK_MAPPING), mappingFile(iconSet, icons, iconByOriginal));
		return iconByOriginal.size();
	}

	/**
	 * @return the pack the bundle is assigned to, or {@code null} if it is
	 *         assigned to none; {@link #IGNORED} takes precedence over the packs
	 */
	private static String packOf(String bundle, Map<String, List<Pattern>> assignment, List<String> errors) {
		if (matches(assignment.getOrDefault(IGNORED, List.of()), bundle)) {
			return IGNORED;
		}
		List<String> packs = assignment.entrySet().stream()
				.filter(entry -> !entry.getKey().equals(IGNORED) && matches(entry.getValue(), bundle))
				.map(Map.Entry::getKey).toList();
		if (packs.size() > 1) {
			String error = "Bundle " + bundle + " is assigned to more than one icon pack in " + ASSIGNMENT + ": " + packs;
			if (!errors.contains(error)) {
				errors.add(error);
			}
			return IGNORED;
		}
		return packs.isEmpty() ? null : packs.get(0);
	}

	private static boolean matches(List<Pattern> patterns, String bundle) {
		return patterns.stream().anyMatch(pattern -> pattern.matcher(bundle).matches());
	}

	private static Map<String, List<Pattern>> readAssignment(Path file) throws IOException {
		Properties properties = new Properties();
		try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			properties.load(reader);
		}
		Map<String, List<Pattern>> assignment = new TreeMap<>();
		for (String pack : properties.stringPropertyNames()) {
			assignment.put(pack, Stream.of(properties.getProperty(pack).split(",")).map(String::strip)
					.filter(glob -> !glob.isEmpty()).map(GenerateIconPack::globPattern).toList());
		}
		return assignment;
	}

	private static Pattern globPattern(String glob) {
		StringBuilder regex = new StringBuilder();
		for (String part : glob.split("\\*", -1)) {
			if (!regex.isEmpty()) {
				regex.append(".*");
			}
			regex.append(Pattern.quote(part));
		}
		return Pattern.compile(regex.toString());
	}

	private static void writeIcons(Path source, Path target, Set<String> icons) throws Exception {
		Files.createDirectories(target);
		try (Stream<Path> existing = Files.list(target)) {
			for (Path file : existing.toList()) {
				if (!icons.contains(file.getFileName().toString())) {
					Files.delete(file);
				}
			}
		}
		for (String icon : icons) {
			writeIfChanged(target.resolve(icon), withoutEditorMetadata(source.resolve(icon)));
		}
	}

	private static String mappingFile(Path iconSet, Set<String> icons, Map<String, String> iconByOriginal)
			throws IOException, NoSuchAlgorithmException {
		StringBuilder content = new StringBuilder();
		content.append("# Generated from iconpacks/").append(iconSet.getFileName())
				.append(" by iconpacks/eclipse-sdk/icon-pack-generator, do not edit.\n");
		content.append("# Hash of the replacement icons: ").append(hash(iconSet.resolve(ICONS), icons)).append('\n');
		content.append("# <bundle>/<path of original icon, preferably without file extension> = <path of replacement icon>\n");
		mappingKeys(iconByOriginal).forEach((key, icon) -> content.append(escapeKey(key)).append(" = ")
				.append(PACK_ICONS).append('/').append(icon).append('\n'));
		return content.toString();
	}

	/**
	 * Hashes the sources of the icons, so that the committed mapping file, and
	 * with it the qualifier of the pack bundle, changes whenever an icon changes.
	 */
	private static String hash(Path source, Set<String> icons) throws IOException, NoSuchAlgorithmException {
		MessageDigest digest = MessageDigest.getInstance("SHA-256");
		digest.update(("generator " + GENERATOR_VERSION + "\n").getBytes(StandardCharsets.UTF_8));
		for (String icon : icons) {
			digest.update((icon + "\n").getBytes(StandardCharsets.UTF_8));
			// line ends depend on the checkout, not on the icon
			digest.update(Files.readString(source.resolve(icon)).replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
		}
		return HexFormat.of().formatHex(digest.digest());
	}

	/**
	 * Keys without the image file extension match the original in all its
	 * formats, unless originals differing only in their extension have different
	 * replacements.
	 */
	private static Map<String, String> mappingKeys(Map<String, String> iconByOriginal) {
		Map<String, Set<String>> iconsByStem = new TreeMap<>();
		iconByOriginal.forEach((original, icon) -> iconsByStem
				.computeIfAbsent(IMAGE_EXTENSION.matcher(original).replaceFirst(""), stem -> new TreeSet<>()).add(icon));
		Map<String, String> iconByKey = new TreeMap<>();
		iconByOriginal.forEach((original, icon) -> {
			String stem = IMAGE_EXTENSION.matcher(original).replaceFirst("");
			iconByKey.put(iconsByStem.get(stem).size() == 1 ? stem : original, icon);
		});
		return iconByKey;
	}

	private static String escapeKey(String key) {
		StringBuilder escaped = new StringBuilder();
		for (char c : key.toCharArray()) {
			if ("\\:= #!".indexOf(c) >= 0) {
				escaped.append('\\');
			}
			escaped.append(c);
		}
		return escaped.toString();
	}

	private static String withoutEditorMetadata(Path svg) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		Document document = factory.newDocumentBuilder().parse(svg.toFile());
		Element root = document.getDocumentElement();
		removeEditorMetadata(root);
		for (Node child = root.getFirstChild(); child != null;) {
			Node next = child.getNextSibling();
			if (child instanceof Element element && "defs".equals(element.getLocalName())
					&& !element.hasChildNodes()) {
				root.removeChild(child);
			}
			child = next;
		}
		var transformer = TransformerFactory.newInstance().newTransformer();
		transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
		document.setXmlStandalone(true);
		StringWriter result = new StringWriter();
		transformer.transform(new DOMSource(document), new StreamResult(result));
		return result.toString().replace("\r\n", "\n") + "\n";
	}

	private static void removeEditorMetadata(Element element) {
		var attributes = element.getAttributes();
		for (int i = attributes.getLength() - 1; i >= 0; i--) {
			Node attribute = attributes.item(i);
			boolean editorAttribute = isEditorNamespace(attribute.getNamespaceURI());
			boolean editorNamespaceDeclaration = XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attribute.getNamespaceURI())
					&& isEditorNamespace(attribute.getNodeValue());
			if (editorAttribute || editorNamespaceDeclaration) {
				element.removeAttributeNode((org.w3c.dom.Attr) attribute);
			}
		}
		for (Node child = element.getFirstChild(); child != null;) {
			Node next = child.getNextSibling();
			if (child instanceof Element childElement) {
				if (isEditorNamespace(childElement.getNamespaceURI())) {
					element.removeChild(child);
				} else {
					removeEditorMetadata(childElement);
				}
			}
			child = next;
		}
	}

	private static boolean isEditorNamespace(String namespace) {
		return namespace != null && EDITOR_NAMESPACES.contains(namespace);
	}

	/** Leaves unchanged files untouched, so that IDE builds see no change. */
	private static void writeIfChanged(Path file, String content) throws IOException {
		if (Files.isRegularFile(file) && Files.readString(file).replace("\r\n", "\n").equals(content)) {
			return;
		}
		Files.writeString(file, content);
	}

	private static Map<String, List<String>> readMapping(Path file) throws IOException {
		Object json = new JsonReader(Files.readString(file)).readDocument();
		if (!(json instanceof Map<?, ?> map)) {
			throw new IOException(file + " does not contain a JSON object");
		}
		Map<String, List<String>> mapping = new LinkedHashMap<>();
		for (Map.Entry<?, ?> entry : map.entrySet()) {
			if (!(entry.getValue() instanceof List<?> originals)
					|| !originals.stream().allMatch(String.class::isInstance)) {
				throw new IOException(file + ": " + entry.getKey() + " is not mapped to a list of original icons");
			}
			mapping.put((String) entry.getKey(), originals.stream().map(String.class::cast).toList());
		}
		return mapping;
	}

	/** Reads the JSON objects, arrays and strings of the mapping; the JDK has no JSON parser. */
	private static final class JsonReader {
		private final String text;
		private int position;

		JsonReader(String text) {
			this.text = text;
		}

		Object readDocument() throws IOException {
			Object value = readValue();
			skipWhitespace();
			if (position < text.length()) {
				throw error("Unexpected content");
			}
			return value;
		}

		private Object readValue() throws IOException {
			skipWhitespace();
			if (position >= text.length()) {
				throw error("Unexpected end");
			}
			return switch (text.charAt(position)) {
			case '{' -> readObject();
			case '[' -> readArray();
			case '"' -> readString();
			default -> throw error("Unsupported value");
			};
		}

		private Map<String, Object> readObject() throws IOException {
			Map<String, Object> object = new LinkedHashMap<>();
			position++;
			if (consume('}')) {
				return object;
			}
			do {
				skipWhitespace();
				String key = readString();
				expect(':');
				if (object.put(key, readValue()) != null) {
					throw error("Duplicate key " + key);
				}
			} while (consume(','));
			expect('}');
			return object;
		}

		private List<Object> readArray() throws IOException {
			List<Object> array = new ArrayList<>();
			position++;
			if (consume(']')) {
				return array;
			}
			do {
				array.add(readValue());
			} while (consume(','));
			expect(']');
			return array;
		}

		private String readString() throws IOException {
			if (position >= text.length() || text.charAt(position) != '"') {
				throw error("String expected");
			}
			StringBuilder string = new StringBuilder();
			for (position++; position < text.length(); position++) {
				char c = text.charAt(position);
				if (c == '"') {
					position++;
					return string.toString();
				}
				if (c == '\\' && position + 1 < text.length()) {
					char escaped = text.charAt(++position);
					switch (escaped) {
					case 'n' -> string.append('\n');
					case 't' -> string.append('\t');
					case 'r' -> string.append('\r');
					case 'b' -> string.append('\b');
					case 'f' -> string.append('\f');
					case 'u' -> {
						if (position + 4 >= text.length()) {
							throw error("Incomplete unicode escape");
						}
						string.append((char) Integer.parseInt(text.substring(position + 1, position + 5), 16));
						position += 4;
					}
					default -> string.append(escaped);
					}
				} else {
					string.append(c);
				}
			}
			throw error("Unterminated string");
		}

		private boolean consume(char c) {
			skipWhitespace();
			if (position < text.length() && text.charAt(position) == c) {
				position++;
				return true;
			}
			return false;
		}

		private void expect(char c) throws IOException {
			if (!consume(c)) {
				throw error("'" + c + "' expected");
			}
		}

		private void skipWhitespace() {
			while (position < text.length() && Character.isWhitespace(text.charAt(position))) {
				position++;
			}
		}

		private IOException error(String message) {
			return new IOException(message + " at offset " + position + " of " + MAPPING_JSON);
		}
	}
}
