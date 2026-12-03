package com.gaia3d.converter.shape;

import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

@Slf4j
public class ShapeEncodingFix {
    private static final int DBF_SAMPLE_BYTES = 1 << 20;
    private final Map<String, String> ENCODING_MAP = new HashMap<>();

    public ShapeEncodingFix() {
        ENCODING_MAP.put("65001", "UTF-8");
        ENCODING_MAP.put("ANSI", "ISO-8859-1");
        ENCODING_MAP.put("UTF8", "UTF-8");
        ENCODING_MAP.put("EUC-KR", "EUC-KR");
        ENCODING_MAP.put("CP932", "MS932");
        ENCODING_MAP.put("CP936", "MS936");
        ENCODING_MAP.put("CP949", "MS949");
        ENCODING_MAP.put("CP950", "MS950");
        ENCODING_MAP.put("MS932", "MS932");
        ENCODING_MAP.put("MS936", "MS936");
        ENCODING_MAP.put("MS949", "MS949");
        ENCODING_MAP.put("MS950", "MS950");
        ENCODING_MAP.put("ISO-8859-1", "ISO-8859-1");
        ENCODING_MAP.put("UTF-16", "UTF-16");
        ENCODING_MAP.put("UTF-16LE", "UTF-16LE");
        ENCODING_MAP.put("UTF-16BE", "UTF-16BE");
        ENCODING_MAP.put("1252", "MS1252");
        ENCODING_MAP.put("932", "MS932");
        ENCODING_MAP.put("936", "MS936");
        ENCODING_MAP.put("949", "MS949");
        ENCODING_MAP.put("950", "MS950");
        // TODO: if you need more encoding, add here
    }

    /**
     * The charset of the attributes: the .cpg file next to the shapefile (any case of the extension and the value), or
     * without one, UTF-8 when the .dbf text is valid UTF-8 and CP949 otherwise (Korean data often comes without .cpg).
     * @param file File
     * @return charset Charset
     */
    public Charset detectCharset(File file) {
        File cpgFile = sibling(file, "cpg");
        if (cpgFile != null) {
            try {
                String firstLine = Files.readString(cpgFile.toPath(), StandardCharsets.ISO_8859_1).lines().findFirst().orElse("");
                String name = firstLine.replace("ï»¿", "").trim().toUpperCase(Locale.ROOT);
                if (!name.isEmpty()) {
                    Charset charset = forName(ENCODING_MAP.getOrDefault(name, name));
                    if (charset != null) {
                        log.info("Detected Encoding: {}", charset.name());
                        return charset;
                    }
                    log.warn("[WARN] Unknown encoding '{}' in {}, guessing from the .dbf.", firstLine.trim(), cpgFile.getName());
                }
            } catch (IOException e) {
                log.warn("[WARN] Failed to read {}, guessing the encoding from the .dbf.", cpgFile.getName(), e);
            }
        }

        File dbfFile = sibling(file, "dbf");
        if (dbfFile != null && !isUtf8(dbfFile)) {
            log.info("Detected Encoding: MS949 (no .cpg, the .dbf is not UTF-8)");
            return Charset.forName("MS949");
        }
        return StandardCharsets.UTF_8;
    }

    /**
     * The file with the same name and another extension, in any case, or null.
     */
    private static File sibling(File file, String extension) {
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        String base = dot < 0 ? name : name.substring(0, dot);
        File parent = file.getAbsoluteFile().getParentFile();
        for (String candidate : new String[]{extension, extension.toUpperCase(Locale.ROOT)}) {
            File sibling = new File(parent, base + "." + candidate);
            if (sibling.isFile()) {
                return sibling;
            }
        }
        File[] matches = parent.listFiles((dir, other) -> other.equalsIgnoreCase(base + "." + extension));
        return matches != null && matches.length > 0 ? matches[0] : null;
    }

    private static Charset forName(String name) {
        try {
            return Charset.forName(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Whether the records at the start of the .dbf decode as UTF-8; a sample is enough to tell CP949 from UTF-8.
     */
    private static boolean isUtf8(File dbfFile) {
        try (InputStream in = Files.newInputStream(dbfFile.toPath())) {
            byte[] header = in.readNBytes(32);
            if (header.length < 32) {
                return true;
            }
            int headerLength = (header[8] & 0xFF) | (header[9] & 0xFF) << 8;
            in.skipNBytes(Math.max(0, headerLength - 32));
            byte[] sample = in.readNBytes(DBF_SAMPLE_BYTES);
            int end = sample.length;
            if (end == DBF_SAMPLE_BYTES) {
                // the sample may cut a multi-byte character: drop the last lead byte and what follows it
                int lead = end - 1;
                while (lead > 0 && end - lead < 4 && (sample[lead] & 0xC0) == 0x80) {
                    lead--;
                }
                if ((sample[lead] & 0xC0) == 0xC0) {
                    end = lead;
                }
            }
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            decoder.decode(ByteBuffer.wrap(sample, 0, end));
            return true;
        } catch (CharacterCodingException e) {
            return false;
        } catch (IOException e) {
            log.warn("[WARN] Failed to read {}.", dbfFile.getName(), e);
            return true;
        }
    }
}
