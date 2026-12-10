package com.gaia3d.converter.kml;

import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.joml.Vector3d;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the {@code <Model>} placements of a KML file with a streaming (StAX) parser.
 * <ul>
 *     <li>every {@code Placemark} at any depth of {@code Document}/{@code Folder}, and every {@code Model} in it
 *     (also inside {@code MultiGeometry})</li>
 *     <li>elements are matched by local name, so {@code kml:} or other prefixes work; {@code gx:altitudeMode} is read
 *     like {@code altitudeMode}</li>
 *     <li>a value is read only under its parent ({@code Location}, {@code Orientation}, {@code Scale}, {@code Link})</li>
 *     <li>{@code ExtendedData} ({@code Data/value} and {@code SchemaData/SimpleData}) becomes the properties, with the
 *     placemark {@code name} and {@code description}</li>
 *     <li>missing values take the KML defaults: altitude, heading, tilt and roll 0, scale 1; a model without a
 *     {@code Location} is skipped</li>
 * </ul>
 * Placemarks without a model (points, lines, polygons) are skipped.
 */
@Slf4j
@NoArgsConstructor
public class KmlReader implements AttributeReader {
    private static final Pattern ENCODING = Pattern.compile("encoding\\s*=\\s*[\"']([^\"']*)[\"']");
    private static final XMLInputFactory FACTORY = createFactory();

    private static XMLInputFactory createFactory() {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true);
        factory.setProperty(XMLInputFactory.IS_COALESCING, true);
        return factory;
    }

    @Override
    public TileTransformInfo read(File file) {
        List<TileTransformInfo> all = readAll(file);
        if (all.isEmpty()) {
            throw new IllegalArgumentException("No Model placemark in " + file);
        }
        return all.get(0);
    }

    @Override
    public List<TileTransformInfo> readAll(File file) {
        List<TileTransformInfo> tileTransformInfos = new ArrayList<>();
        readEach(file, tileTransformInfos::add);
        return tileTransformInfos;
    }

    @Override
    public void readEach(File file, Consumer<TileTransformInfo> consumer) {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file.toPath()), 1 << 16)) {
            String encoding = findBrokenEncoding(file);
            XMLStreamReader reader = encoding == null ? FACTORY.createXMLStreamReader(in) : FACTORY.createXMLStreamReader(in, encoding);
            try {
                parse(reader, consumer, file);
            } finally {
                reader.close();
            }
        } catch (IOException | XMLStreamException e) {
            log.error("[ERROR] Failed to read KML {}", file, e);
            throw new RuntimeException(e);
        }
    }

    /**
     * UTF-8 (the KML encoding) when the XML declaration names an encoding that does not exist, e.g.
     * {@code encoding="UTF - 8"}; otherwise null and the parser reads the declaration and the byte order mark.
     */
    static String findBrokenEncoding(File file) throws IOException {
        byte[] head = new byte[256];
        int length;
        try (InputStream in = Files.newInputStream(file.toPath())) {
            length = in.readNBytes(head, 0, head.length);
        }
        String start = new String(head, 0, length, StandardCharsets.ISO_8859_1);
        if (start.startsWith("ï»¿")) {
            start = start.substring(3);
        }
        int end = start.indexOf("?>");
        if (!start.startsWith("<?xml") || end < 0) {
            return null;
        }
        Matcher matcher = ENCODING.matcher(start.substring(0, end));
        if (!matcher.find()) {
            return null;
        }
        String name = matcher.group(1);
        try {
            if (Charset.isSupported(name)) {
                return null;
            }
        } catch (IllegalArgumentException ignored) {
            // illegal charset name
        }
        log.warn("[WARN] Unknown KML encoding \"{}\", read as UTF-8: {}", name, file.getName());
        return StandardCharsets.UTF_8.name();
    }

    private static void parse(XMLStreamReader reader, Consumer<TileTransformInfo> consumer, File file) throws XMLStreamException {
        String[] stack = new String[64];
        int depth = 0;

        int placemarkDepth = -1;
        String placemarkName = null;
        String placemarkDescription = null;
        Map<String, String> extendedData = new LinkedHashMap<>();
        List<ModelValues> models = new ArrayList<>();
        ModelValues model = null;
        String dataName = null;
        int skippedPlacemarks = 0;

        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                String name = reader.getLocalName();
                String parent = depth > 0 ? stack[depth - 1] : "";
                if (depth == stack.length) {
                    stack = Arrays.copyOf(stack, depth * 2);
                }
                stack[depth++] = name;

                if (name.equals("Placemark")) {
                    placemarkDepth = depth;
                    placemarkName = null;
                    placemarkDescription = null;
                    extendedData = new LinkedHashMap<>();
                    models = new ArrayList<>();
                    continue;
                }
                if (placemarkDepth < 0) {
                    continue;
                }
                if (name.equals("Model")) {
                    model = new ModelValues();
                    continue;
                }
                if (name.equals("Data") || name.equals("SimpleData")) {
                    dataName = reader.getAttributeValue(null, "name");
                }

                String text = null;
                if (model != null) {
                    text = switch (name) {
                        case "longitude", "latitude", "altitude" -> parent.equals("Location") ? readText(reader) : null;
                        case "heading", "tilt", "roll" -> parent.equals("Orientation") ? readText(reader) : null;
                        case "x", "y", "z" -> parent.equals("Scale") ? readText(reader) : null;
                        case "href" -> parent.equals("Link") || parent.equals("Url") ? readText(reader) : null;
                        case "altitudeMode" -> parent.equals("Model") ? readText(reader) : null;
                        default -> null;
                    };
                    if (text != null) {
                        model.set(name, text);
                    }
                } else if (parent.equals("Placemark") && (name.equals("name") || name.equals("description"))) {
                    text = readText(reader);
                    if (name.equals("name")) {
                        placemarkName = text;
                    } else {
                        placemarkDescription = text;
                    }
                } else if (dataName != null && (name.equals("value") && parent.equals("Data") || name.equals("SimpleData"))) {
                    text = readText(reader);
                    extendedData.put(dataName, text);
                    dataName = null;
                }
                if (text != null) {
                    // readText consumed the end element
                    depth--;
                }
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                String name = stack[--depth];
                if (name.equals("Model") && model != null) {
                    if (model.hasLocation()) {
                        models.add(model);
                    } else {
                        log.warn("[WARN] KML Model without Location skipped in {}", file.getName());
                    }
                    model = null;
                } else if (name.equals("Data")) {
                    dataName = null;
                } else if (name.equals("Placemark") && depth + 1 == placemarkDepth) {
                    // ExtendedData may follow the models, so the placements are made at the end of the placemark
                    if (models.isEmpty()) {
                        skippedPlacemarks++;
                    } else {
                        Map<String, String> properties = new LinkedHashMap<>();
                        properties.put("name", placemarkName);
                        properties.put("description", placemarkDescription);
                        properties.putAll(extendedData);
                        for (ModelValues values : models) {
                            consumer.accept(values.toTileTransformInfo(placemarkName, properties));
                        }
                    }
                    placemarkDepth = -1;
                }
            }
        }
        if (skippedPlacemarks > 0) {
            log.debug("[DEBUG] {} KML placemarks without a Model skipped in {}", skippedPlacemarks, file.getName());
        }
    }

    private static String readText(XMLStreamReader reader) throws XMLStreamException {
        return reader.getElementText().trim();
    }

    private static class ModelValues {
        private final Map<String, String> values = new HashMap<>();

        void set(String name, String text) {
            values.put(name, text);
        }

        boolean hasLocation() {
            return values.containsKey("longitude") && values.containsKey("latitude");
        }

        double number(String name, double defaultValue) {
            return AttributeReader.parseNumber(values.get(name), defaultValue);
        }

        TileTransformInfo toTileTransformInfo(String name, Map<String, String> properties) {
            return TileTransformInfo.builder()
                    .name(name)
                    .position(new Vector3d(number("longitude", 0.0), number("latitude", 0.0), number("altitude", 0.0)))
                    .altitudeMode(values.getOrDefault("altitudeMode", "clampToGround"))
                    .heading(number("heading", 0.0))
                    .tilt(number("tilt", 0.0))
                    .roll(number("roll", 0.0))
                    .scaleX(AttributeReader.positiveOrDefault(number("x", 1.0), 1.0))
                    .scaleY(AttributeReader.positiveOrDefault(number("y", 1.0), 1.0))
                    .scaleZ(AttributeReader.positiveOrDefault(number("z", 1.0), 1.0))
                    .href(values.get("href"))
                    .properties(properties)
                    .build();
        }
    }
}
