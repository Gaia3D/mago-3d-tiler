package com.gaia3d.converter.loader;

import com.gaia3d.converter.kml.TileTransformInfo;
import org.joml.Vector3d;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Temp chunks of instances in a compact binary form. The texts (names, altitude modes, links) and the attribute maps
 * are written once per chunk and the instances refer to them by index, so the instances of one feature share one
 * attribute map again after reading instead of carrying a copy each.
 */
final class InstancedTempFileHelper {
    private static final int MAGIC = 0x4D474931; // "MGI1"
    private static final String TEMP_FILE_SUFFIX = ".instance-temp";
    private static final int DEFAULT_CHUNK_SIZE = 100000;

    private InstancedTempFileHelper() {
    }

    static int defaultChunkSize() {
        return DEFAULT_CHUNK_SIZE;
    }

    static boolean isTempFile(File file) {
        return file.getName().endsWith(TEMP_FILE_SUFFIX);
    }

    static File createTempFile(File tempPath, File sourceFile, int chunkIndex) {
        String tempName = UUID.randomUUID() + "_" + chunkIndex + "_" + sourceFile.getName() + TEMP_FILE_SUFFIX;
        return new File(tempPath, tempName);
    }

    static void write(File file, List<TileTransformInfo> tileTransformInfos) {
        Map<String, Integer> texts = new HashMap<>();
        List<String> textList = new ArrayList<>();
        Map<Map<String, String>, Integer> propertyMaps = new IdentityHashMap<>();
        List<Map<String, String>> propertyList = new ArrayList<>();
        for (TileTransformInfo info : tileTransformInfos) {
            for (String text : new String[]{info.getName(), info.getAltitudeMode(), info.getHref()}) {
                if (text != null && texts.putIfAbsent(text, textList.size()) == null) {
                    textList.add(text);
                }
            }
            Map<String, String> properties = info.getProperties();
            if (properties != null && propertyMaps.putIfAbsent(properties, propertyList.size()) == null) {
                propertyList.add(properties);
            }
        }

        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file), 1 << 16))) {
            out.writeInt(MAGIC);
            out.writeInt(textList.size());
            for (String text : textList) {
                writeString(out, text);
            }
            out.writeInt(propertyList.size());
            for (Map<String, String> properties : propertyList) {
                out.writeInt(properties.size());
                for (Map.Entry<String, String> entry : properties.entrySet()) {
                    writeString(out, entry.getKey());
                    writeString(out, entry.getValue());
                }
            }
            out.writeInt(tileTransformInfos.size());
            for (TileTransformInfo info : tileTransformInfos) {
                out.writeInt(indexOf(texts, info.getName()));
                out.writeInt(indexOf(texts, info.getAltitudeMode()));
                out.writeInt(indexOf(texts, info.getHref()));
                out.writeInt(info.getProperties() == null ? -1 : propertyMaps.get(info.getProperties()));
                Vector3d position = info.getPosition();
                out.writeBoolean(position != null);
                if (position != null) {
                    out.writeDouble(position.x);
                    out.writeDouble(position.y);
                    out.writeDouble(position.z);
                }
                out.writeDouble(info.getHeading());
                out.writeDouble(info.getTilt());
                out.writeDouble(info.getRoll());
                out.writeDouble(info.getScaleX());
                out.writeDouble(info.getScaleY());
                out.writeDouble(info.getScaleZ());
            }
        } catch (IOException e) {
            throw new RuntimeException("Failed to write instanced temp file: " + file.getAbsolutePath(), e);
        }
    }

    static List<TileTransformInfo> read(File file) {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file), 1 << 16))) {
            if (in.readInt() != MAGIC) {
                throw new IOException("Not an instanced temp file");
            }
            String[] texts = new String[in.readInt()];
            for (int i = 0; i < texts.length; i++) {
                texts[i] = readString(in);
            }
            List<Map<String, String>> propertyMaps = new ArrayList<>();
            int propertyCount = in.readInt();
            for (int i = 0; i < propertyCount; i++) {
                int size = in.readInt();
                Map<String, String> properties = new LinkedHashMap<>();
                for (int j = 0; j < size; j++) {
                    properties.put(readString(in), readString(in));
                }
                propertyMaps.add(properties);
            }
            int count = in.readInt();
            List<TileTransformInfo> result = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                String name = textAt(texts, in.readInt());
                String altitudeMode = textAt(texts, in.readInt());
                String href = textAt(texts, in.readInt());
                int propertyIndex = in.readInt();
                Vector3d position = in.readBoolean() ? new Vector3d(in.readDouble(), in.readDouble(), in.readDouble()) : null;
                result.add(TileTransformInfo.builder()
                        .name(name)
                        .altitudeMode(altitudeMode)
                        .href(href)
                        .properties(propertyIndex < 0 ? null : propertyMaps.get(propertyIndex))
                        .position(position)
                        .heading(in.readDouble())
                        .tilt(in.readDouble())
                        .roll(in.readDouble())
                        .scaleX(in.readDouble())
                        .scaleY(in.readDouble())
                        .scaleZ(in.readDouble())
                        .build());
            }
            return result;
        } catch (IOException e) {
            throw new RuntimeException("Failed to read instanced temp file: " + file.getAbsolutePath(), e);
        }
    }

    static List<TileTransformInfo> newChunkBuffer() {
        return new ArrayList<>(DEFAULT_CHUNK_SIZE);
    }

    private static int indexOf(Map<String, Integer> texts, String text) {
        return text == null ? -1 : texts.get(text);
    }

    private static String textAt(String[] texts, int index) {
        return index < 0 ? null : texts[index];
    }

    private static void writeString(DataOutputStream out, String text) throws IOException {
        if (text == null) {
            out.writeInt(-1);
            return;
        }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String readString(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 0) {
            return null;
        }
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
