import org.lwjgl.PointerBuffer;
import org.lwjgl.system.Configuration;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.libc.LibCStdlib;
import org.lwjgl.util.ktx.KTX;
import org.lwjgl.util.ktx.ktxBasisParams;
import org.lwjgl.util.ktx.ktxTexture;
import org.lwjgl.util.ktx.ktxTexture2;
import org.lwjgl.util.ktx.ktxTextureCreateInfo;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

/**
 * Checks a libktx build for mago-tiler.
 * <p>
 * {@code LibktxCheck <library>}: the Ericsson ETC decoder tables are absent, a Windows build does not link msvcp140.dll,
 * and an ETC1S KTX2 texture is encoded through the LWJGL bindings like Ktx2TextureEncoder does.
 * <p>
 * {@code LibktxCheck <library> --reference}: the decoder tables are found, to show that the search works (run on the
 * LWJGL build).
 */
public class LibktxCheck {
    private static final byte[] KTX2_IDENTIFIER = {(byte) 0xAB, 'K', 'T', 'X', ' ', '2', '0', (byte) 0xBB, '\r', '\n', 0x1A, '\n'};

    public static void main(String[] args) throws Exception {
        Path library = Path.of(args[0]).toAbsolutePath();
        byte[] bytes = Files.readAllBytes(library);
        // the first rows of compressParams and alphaBase in etcdec.cxx, stored as 32-bit integers
        boolean hasEtcDecoder = contains(bytes, ints(-8, -2, 2, 8, -8, -2, 2, 8, -17, -5, 5, 17)) || contains(bytes, ints(-15, -9, -6, -3, -13, -10, -7, -3));
        if (args.length > 1 && args[1].equals("--reference")) {
            require(hasEtcDecoder, "the ETC decoder tables are not found in the reference build " + library);
            System.out.println("OK reference " + library + " contains the ETC decoder tables");
            return;
        }
        require(!hasEtcDecoder, "the ETC decoder tables are found in " + library);
        if (library.toString().endsWith(".dll")) {
            require(!new String(bytes, StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT).contains("msvcp140"), library + " links msvcp140.dll");
        }

        Configuration.KTX_LIBRARY_NAME.set(library.toString());
        byte[] ktx2 = encode(8, 8);
        require(ktx2.length > KTX2_IDENTIFIER.length && Arrays.equals(Arrays.copyOf(ktx2, KTX2_IDENTIFIER.length), KTX2_IDENTIFIER), "the output is not a KTX2 file");
        System.out.println("OK " + library + " encoded " + ktx2.length + " bytes of ETC1S KTX2");
    }

    private static byte[] encode(int width, int height) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ktxTextureCreateInfo createInfo = ktxTextureCreateInfo.calloc(stack).vkFormat(43).baseWidth(width).baseHeight(height).baseDepth(1)
                    .numDimensions(2).numLevels(1).numLayers(1).numFaces(1).isArray(false).generateMipmaps(false);
            PointerBuffer texturePointer = stack.mallocPointer(1);
            check(KTX.ktxTexture2_Create(createInfo, KTX.KTX_TEXTURE_CREATE_ALLOC_STORAGE, texturePointer), "create");
            ktxTexture texture = ktxTexture.create(texturePointer.get(0));
            try {
                ByteBuffer pixels = stack.malloc(width * height * 4);
                for (int i = 0; i < width * height; i++) {
                    pixels.put((byte) (i * 4)).put((byte) (255 - i * 4)).put((byte) 128).put((byte) 255);
                }
                check(KTX.ktxTexture_SetImageFromMemory(texture, 0, 0, 0, pixels.flip()), "set image");
                ktxBasisParams params = ktxBasisParams.calloc(stack).structSize(ktxBasisParams.SIZEOF).uastc(false).threadCount(1).compressionLevel(1).qualityLevel(128);
                check(KTX.ktxTexture2_CompressBasisEx(ktxTexture2.create(texturePointer.get(0)), params), "compress");
                PointerBuffer data = stack.mallocPointer(1);
                PointerBuffer size = stack.mallocPointer(1);
                check(KTX.ktxTexture_WriteToMemory(texture, data, size), "write");
                try {
                    byte[] bytes = new byte[(int) size.get(0)];
                    MemoryUtil.memByteBuffer(data.get(0), bytes.length).get(bytes);
                    return bytes;
                } finally {
                    LibCStdlib.nfree(data.get(0));
                }
            } finally {
                KTX.ktxTexture_Destroy(texture);
            }
        }
    }

    private static byte[] ints(int... values) {
        ByteBuffer buffer = ByteBuffer.allocate(values.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int value : values) {
            buffer.putInt(value);
        }
        return buffer.array();
    }

    private static boolean contains(byte[] bytes, byte[] pattern) {
        outer:
        for (int i = 0; i + pattern.length <= bytes.length; i++) {
            for (int j = 0; j < pattern.length; j++) {
                if (bytes[i + j] != pattern[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    private static void check(int result, String step) {
        require(result == KTX.KTX_SUCCESS, "ktx " + step + ": " + KTX.ktxErrorString(result));
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            System.err.println("FAILED " + message);
            System.exit(1);
        }
    }
}
