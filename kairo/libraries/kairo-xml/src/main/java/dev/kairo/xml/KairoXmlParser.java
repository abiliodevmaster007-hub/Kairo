package dev.kairo.xml;

import dev.kairo.core.Diagnostic;
import dev.kairo.core.SourceLocation;
import dev.kairo.ir.BindingSpec;
import dev.kairo.ir.ComponentDefinition;
import dev.kairo.ir.IRDocument;
import dev.kairo.ir.IRValidator;
import dev.kairo.ir.KairoStyleDialect;
import dev.kairo.ir.NodeIR;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.LexicalHandler;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Secure Android- & JDK-compatible SAX XML-to-IR parser.
 * Supports both {expr} and {{ expr }} binding syntax in attributes and element text,
 * inline string interpolation, &lt;component name="..."&gt; definitions, and &lt;Item for="..." key="..."&gt;.
 */
public final class KairoXmlParser {
    private static final ThreadLocal<SAXParserFactory> SECURE_FACTORY =
            ThreadLocal.withInitial(KairoXmlParser::createSecureFactory);

    private static SAXParserFactory createSecureFactory() {
        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(false);
        factory.setValidating(false);
        setFeatureSafely(factory, XMLConstants.FEATURE_SECURE_PROCESSING, true);
        setFeatureSafely(factory, "http://apache.org/xml/features/disallow-doctype-decl", true);
        setFeatureSafely(factory, "http://xml.org/sax/features/external-general-entities", false);
        setFeatureSafely(factory, "http://xml.org/sax/features/external-parameter-entities", false);
        setFeatureSafely(factory, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        try {
            factory.setXIncludeAware(false);
        } catch (UnsupportedOperationException ignored) {
            // Some Android/minimal SAX parsers do not support XInclude configuration
        }
        return factory;
    }

    private static void setFeatureSafely(SAXParserFactory factory, String feature, boolean value) {
        try {
            factory.setFeature(feature, value);
        } catch (ParserConfigurationException | SAXException | UnsupportedOperationException ignored) {
            // Android Expat SAX does not implement every Xerces-specific feature URI
        }
    }

    public record ParseResult(NodeIR root, Diagnostic.Bag diagnostics) {}

    private static final class Frame {
        final String tag;
        final String id;
        final String keyExpr;
        final String slotName;
        final List<String> classes;
        final Map<String, String> props = new LinkedHashMap<>();
        final Map<String, BindingSpec> bindings = new LinkedHashMap<>();
        final Map<String, String> events = new LinkedHashMap<>();
        final List<NodeIR> children = new ArrayList<>();
        final SourceLocation location;
        final StringBuilder textContent = new StringBuilder();

        Frame(String tag, String id, String keyExpr, String slotName, List<String> classes, SourceLocation location) {
            this.tag = tag;
            this.id = id;
            this.keyExpr = keyExpr;
            this.slotName = slotName;
            this.classes = classes;
            this.location = location;
        }
    }

    public ParseResult parse(String fileName, String xmlSource) {
        IRDocument doc = parseDocument(fileName, xmlSource);
        return new ParseResult(doc.root(), doc.diagnostics());
    }

    public IRDocument parseDocument(String fileName, String xmlSource) {
        Diagnostic.Bag diagnostics = new Diagnostic.Bag();
        Deque<Frame> stack = new ArrayDeque<>();
        List<String> styleImports = new ArrayList<>();
        Map<String, String> componentImports = new LinkedHashMap<>();
        Map<String, ComponentDefinition> componentDefinitions = new LinkedHashMap<>();
        NodeIR[] rootHolder = new NodeIR[1];

        if (xmlSource == null) {
            diagnostics.error("XML_NULL_SOURCE", "XML source cannot be null", new SourceLocation(fileName, 1, 1));
            return new IRDocument(fileName, null, styleImports, componentImports, componentDefinitions, diagnostics);
        }

        String lower = xmlSource.toLowerCase(Locale.ROOT);
        if (lower.contains("<!doctype") || lower.contains("<!entity")) {
            diagnostics.error("XML_SYNTAX", "DTD and ENTITY declarations are forbidden for XXE safety", new SourceLocation(fileName, 1, 1));
            return new IRDocument(fileName, null, styleImports, componentImports, componentDefinitions, diagnostics);
        }

        try {
            SAXParser parser = SECURE_FACTORY.get().newSAXParser();
            XMLReader reader = parser.getXMLReader();
            SaxIrHandler handler = new SaxIrHandler(
                    fileName, diagnostics, stack, styleImports, componentImports, componentDefinitions, rootHolder);
            try {
                reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler);
            } catch (SAXException ignored) {
                // Best-effort lexical DTD hook
            }
            reader.setContentHandler(handler);
            reader.setErrorHandler(handler);
            reader.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
            reader.parse(new InputSource(new StringReader(xmlSource)));
        } catch (SAXParseException ex) {
            SourceLocation sourceLoc = new SourceLocation(fileName, ex.getLineNumber(), ex.getColumnNumber());
            diagnostics.error("XML_SYNTAX", ex.getMessage(), sourceLoc);
        } catch (ParserConfigurationException | SAXException | IOException ex) {
            diagnostics.error("XML_SYNTAX", ex.getMessage(), new SourceLocation(fileName, -1, -1));
        }

        NodeIR root = rootHolder[0];
        IRDocument doc = new IRDocument(fileName, root, styleImports, componentImports, componentDefinitions, diagnostics);
        if (root != null || !componentDefinitions.isEmpty()) {
            new IRValidator().validateInto(doc, diagnostics);
        } else if (!diagnostics.hasErrors()) {
            diagnostics.error("XML_EMPTY", "XML document produced no root UI element", new SourceLocation(fileName, 1, 1));
        }

        return doc;
    }

    private final class SaxIrHandler extends DefaultHandler implements LexicalHandler {
        private final String fileName;
        private final Diagnostic.Bag diagnostics;
        private final Deque<Frame> stack;
        private final List<String> styleImports;
        private final Map<String, String> componentImports;
        private final Map<String, ComponentDefinition> componentDefinitions;
        private final NodeIR[] rootHolder;
        private Locator locator;

        private SaxIrHandler(
                String fileName,
                Diagnostic.Bag diagnostics,
                Deque<Frame> stack,
                List<String> styleImports,
                Map<String, String> componentImports,
                Map<String, ComponentDefinition> componentDefinitions,
                NodeIR[] rootHolder) {
            this.fileName = fileName;
            this.diagnostics = diagnostics;
            this.stack = stack;
            this.styleImports = styleImports;
            this.componentImports = componentImports;
            this.componentDefinitions = componentDefinitions;
            this.rootHolder = rootHolder;
        }

        @Override
        public void setDocumentLocator(Locator locator) {
            this.locator = locator;
        }

        private SourceLocation currentLocation() {
            if (locator == null) {
                return new SourceLocation(fileName, -1, -1);
            }
            return new SourceLocation(fileName, locator.getLineNumber(), locator.getColumnNumber());
        }

        @Override
        public void startElement(String uri, String localName, String qName, Attributes attributes) {
            SourceLocation sourceLoc = currentLocation();
            String tag = (qName != null && !qName.isEmpty()) ? qName : localName;
            String id = null;
            String keyExpr = null;
            String slotName = null;
            List<String> classes = List.of();

            Map<String, String> props = new LinkedHashMap<>();
            Map<String, BindingSpec> bindings = new LinkedHashMap<>();
            Map<String, String> events = new LinkedHashMap<>();

            for (int i = 0; i < attributes.getLength(); i++) {
                String fullAttr = attributes.getQName(i);
                if (fullAttr == null || fullAttr.isEmpty()) {
                    fullAttr = attributes.getLocalName(i);
                }
                String attrValue = attributes.getValue(i);
                if (attrValue == null) {
                    attrValue = "";
                }

                if ("id".equals(fullAttr)) {
                    id = attrValue;
                } else if ("key".equals(fullAttr)) {
                    keyExpr = attrValue;
                } else if ("name".equals(fullAttr) && "slot".equalsIgnoreCase(tag)) {
                    slotName = attrValue;
                    props.put(fullAttr, attrValue);
                } else if ("class".equals(fullAttr)) {
                    String[] parts = attrValue.trim().split("\\s+");
                    List<String> parsedClasses = new ArrayList<>(parts.length);
                    for (String part : parts) {
                        if (!part.isBlank()) {
                            parsedClasses.add(part);
                        }
                    }
                    classes = Collections.unmodifiableList(parsedClasses);
                } else if ("style".equals(fullAttr) && !"style".equals(tag)) {
                    validateInlineKairoStyle(attrValue, sourceLoc, diagnostics);
                    props.put(fullAttr, attrValue);
                } else if (fullAttr.startsWith("bind:")) {
                    String prop = fullAttr.substring("bind:".length());
                    String expr = unwrapOptionalBraces(attrValue);
                    bindings.put(prop, BindingSpec.twoWay(prop, expr));
                } else if (fullAttr.startsWith("on") && fullAttr.length() > 2 && Character.isUpperCase(fullAttr.charAt(2))) {
                    events.put(fullAttr, unwrapOptionalBraces(attrValue));
                } else if ("for".equals(fullAttr) && !"component".equalsIgnoreCase(tag)) {
                    String rawFor = unwrapOptionalBraces(attrValue);
                    int inIdx = rawFor.indexOf(" in ");
                    if (inIdx > 0) {
                        String loopVar = rawFor.substring(0, inIdx).trim();
                        String iterableExpr = rawFor.substring(inIdx + 4).trim();
                        props.put("__forVar", loopVar);
                        bindings.put("for", BindingSpec.oneWay("for", iterableExpr));
                    } else {
                        bindings.put("for", BindingSpec.oneWay("for", rawFor));
                    }
                } else {
                    String expr = extractBindingExpression(attrValue);
                    if (expr != null && !"component".equalsIgnoreCase(tag) && !"style".equals(tag) && !"import".equals(tag)) {
                        bindings.put(fullAttr, BindingSpec.oneWay(fullAttr, expr));
                    } else {
                        props.put(fullAttr, attrValue);
                    }
                }
            }

            if ("slot".equalsIgnoreCase(tag) && slotName == null) {
                slotName = "default";
            }
            Frame frame = new Frame(tag, id, keyExpr, slotName, classes, sourceLoc);
            frame.props.putAll(props);
            frame.bindings.putAll(bindings);
            frame.events.putAll(events);
            stack.push(frame);
        }

        @Override
        public void characters(char[] ch, int start, int length) {
            if (!stack.isEmpty() && length > 0) {
                stack.peek().textContent.append(ch, start, length);
            }
        }

        @Override
        public void endElement(String uri, String localName, String qName) {
            if (stack.isEmpty()) {
                return;
            }
            Frame completed = stack.pop();
            if ("style".equals(completed.tag)) {
                String src = completed.props.get("src");
                if (src == null || src.isBlank()) {
                    diagnostics.error("XML_STYLE_MISSING_SRC", "<style> directive requires 'src'", completed.location);
                } else {
                    styleImports.add(src.trim());
                }
                return;
            }
            if ("import".equals(completed.tag)) {
                String src = completed.props.get("src");
                String component = (src != null && !src.isBlank()) ? src : completed.props.get("component");
                String alias = completed.props.get("as");
                if (alias == null || alias.isBlank()) {
                    alias = component;
                }
                if (component == null || component.isBlank()) {
                    diagnostics.error("XML_IMPORT_MISSING_COMPONENT", "<import> directive requires 'src' or 'component'", completed.location);
                } else {
                    componentImports.put(alias.trim(), component.trim());
                }
                return;
            }
            if ("component".equalsIgnoreCase(completed.tag)) {
                String compName = completed.props.get("name");
                if (compName == null || compName.isBlank()) {
                    diagnostics.error("XML_COMPONENT_MISSING_NAME", "<component> requires a 'name' attribute", completed.location);
                    return;
                }
                String targetClass = completed.props.get("target");
                if (targetClass == null || targetClass.isBlank()) {
                    targetClass = completed.props.get("class");
                }
                List<String> declaredProps = new ArrayList<>();
                String rawProps = completed.props.get("props");
                if (rawProps != null && !rawProps.isBlank()) {
                    for (String p : rawProps.split(",")) {
                        String trimmed = p.trim();
                        if (!trimmed.isEmpty()) declaredProps.add(trimmed);
                    }
                }
                NodeIR templateRoot;
                if (completed.children.size() == 1) {
                    templateRoot = completed.children.get(0);
                } else if (!completed.children.isEmpty()) {
                    templateRoot = new NodeIR(
                            "Column", null, null, List.of(), Map.of(), Map.of(), Map.of(),
                            null, completed.children, completed.location);
                } else {
                    diagnostics.error("XML_COMPONENT_EMPTY", "<component name=\"" + compName + "\"> requires a template body", completed.location);
                    return;
                }
                componentDefinitions.put(compName.trim(),
                        new ComponentDefinition(compName.trim(), targetClass != null ? targetClass.trim() : null, declaredProps, templateRoot, completed.location));
                return;
            }
            if ("kairo".equals(completed.tag)) {
                return;
            }

            String trimmedText = completed.textContent.toString().trim();
            if (!trimmedText.isEmpty() && !completed.props.containsKey("text") && !completed.bindings.containsKey("text")) {
                String expr = extractBindingExpression(trimmedText);
                if (expr != null) {
                    completed.bindings.put("text", BindingSpec.oneWay("text", expr));
                } else {
                    completed.props.put("text", trimmedText);
                }
            }

            NodeIR node = new NodeIR(
                    completed.tag,
                    completed.id,
                    completed.keyExpr,
                    completed.classes,
                    completed.props,
                    completed.bindings,
                    completed.events,
                    completed.slotName,
                    completed.children,
                    completed.location
            );
            if (stack.isEmpty()) {
                rootHolder[0] = node;
            } else if ("kairo".equals(stack.peek().tag) && rootHolder[0] == null) {
                rootHolder[0] = node;
            } else {
                stack.peek().children.add(node);
            }
        }

        @Override
        public void error(SAXParseException e) throws SAXException {
            throw e;
        }

        @Override
        public void fatalError(SAXParseException e) throws SAXException {
            throw e;
        }

        @Override
        public void startDTD(String name, String publicId, String systemId) throws SAXException {
            throw new SAXParseException("DTD declarations are forbidden for XXE safety", locator);
        }

        @Override public void endDTD() {}
        @Override public void startEntity(String name) {}
        @Override public void endEntity(String name) {}
        @Override public void startCDATA() {}
        @Override public void endCDATA() {}
        @Override public void comment(char[] ch, int start, int length) {}
    }

    static String unwrapOptionalBraces(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.startsWith("{{") && trimmed.endsWith("}}") && trimmed.length() >= 4) {
            return trimmed.substring(2, trimmed.length() - 2).trim();
        }
        if (isSingleBalancedBraceSpan(trimmed)) {
            return trimmed.substring(1, trimmed.length() - 1).trim();
        }
        return trimmed;
    }

    static String extractBindingExpression(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.startsWith("{{") && trimmed.endsWith("}}") && trimmed.length() >= 4) {
            return trimmed.substring(2, trimmed.length() - 2).trim();
        }
        if (isSingleBalancedBraceSpan(trimmed)) {
            return trimmed.substring(1, trimmed.length() - 1).trim();
        }
        return tryBuildInterpolatedExpression(trimmed);
    }

    private static boolean isSingleBalancedBraceSpan(String text) {
        if (text.length() < 2 || text.charAt(0) != '{' || text.charAt(text.length() - 1) != '}') {
            return false;
        }
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && i < text.length() - 1) {
                    return false;
                }
                if (depth < 0) {
                    return false;
                }
            }
        }
        return depth == 0;
    }

    private static String tryBuildInterpolatedExpression(String text) {
        int firstOpen = text.indexOf('{');
        if (firstOpen < 0) return null;
        List<String> parts = new ArrayList<>();
        int cursor = 0;
        int len = text.length();
        while (cursor < len) {
            int open = text.indexOf('{', cursor);
            if (open < 0) {
                String tail = text.substring(cursor);
                if (!tail.isEmpty()) parts.add(quoteStringLiteral(tail));
                break;
            }
            if (open > cursor) {
                parts.add(quoteStringLiteral(text.substring(cursor, open)));
            }
            int close = findMatchingBrace(text, open);
            if (close < 0) {
                return null;
            }
            String inner = text.substring(open + 1, close).trim();
            parts.add("(" + inner + ")");
            cursor = close + 1;
        }
        if (parts.isEmpty()) return null;
        if (parts.size() == 1) return parts.get(0);
        return String.join(" + ", parts);
    }

    private static int findMatchingBrace(String text, int openIdx) {
        int depth = 0;
        char quote = 0;
        for (int i = openIdx; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static String quoteStringLiteral(String literal) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < literal.length(); i++) {
            char c = literal.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '"' -> sb.append("\\\"");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    private void validateInlineKairoStyle(String rawStyle, SourceLocation location, Diagnostic.Bag diagnostics) {
        for (String stmt : rawStyle.split(";")) {
            String trimmed = stmt.trim();
            if (trimmed.isEmpty()) continue;
            int colon = trimmed.indexOf(':');
            if (colon > 0) {
                String prop = trimmed.substring(0, colon).trim();
                String val = trimmed.substring(colon + 1).trim();
                KairoStyleDialect.validateDeclaration(prop, val, location, diagnostics);
            }
        }
    }
}
