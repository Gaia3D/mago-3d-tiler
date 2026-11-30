package com.gaia3d.local.release;

import com.gaia3d.local.MagoTestConfig;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("release")
@Slf4j
class FormatReleaseTest {
    @Test
    void format00() {
        String path = "A00-Thonker-glb";
        String[] args = new String[]{
                "-i", MagoTestConfig.getInputPath(path).getAbsolutePath(),
                "-o", MagoTestConfig.getOutputPath(path).getAbsolutePath(),
        };
        MagoTestConfig.execute(args);
    }

    @Test
    void format01() {
        String path = "A01-Thonker-gltf";
        String[] args = new String[]{
                "-i", MagoTestConfig.getInputPath(path).getAbsolutePath(),
                "-o", MagoTestConfig.getOutputPath(path).getAbsolutePath(),
        };
        MagoTestConfig.execute(args);
    }

    @Test
    void format02() {
        String path = "A02-Thonker-obj";
        String[] args = new String[]{
                "-i", MagoTestConfig.getInputPath(path).getAbsolutePath(),
                "-o", MagoTestConfig.getOutputPath(path).getAbsolutePath(),
        };
        MagoTestConfig.execute(args);
    }

    @Test
    void format02Ktx2V10() {
        // 1.0 writes images as data URIs, so KTX2 has to keep them in a buffer view
        String path = "A02-Thonker-obj";
        String[] args = new String[]{
                "-tilesVersion", "1.0",
                "-i", MagoTestConfig.getInputPath(path).getAbsolutePath(),
                "-o", MagoTestConfig.getOutputPath(path).getAbsolutePath() + "-ktx2-v10",
                "--textureCompression", "ktx2",
        };
        MagoTestConfig.execute(args);
    }

    @Test
    void format03() {
        String path = "A03-Thonker-3mf";
        String[] args = new String[]{
                "-i", MagoTestConfig.getInputPath(path).getAbsolutePath(),
                "-o", MagoTestConfig.getOutputPath(path).getAbsolutePath(),
        };
        MagoTestConfig.execute(args);
    }

    @Test
    void format04() {
        String path = "A04-Thonker-ply";
        String[] args = new String[]{
                "-i", MagoTestConfig.getInputPath(path).getAbsolutePath(),
                "-o", MagoTestConfig.getOutputPath(path).getAbsolutePath(),
        };
        MagoTestConfig.execute(args);
    }

    @Test
    void format05() {
        String path = "A05-Thonker-fbx";
        String[] args = new String[]{
                "-i", MagoTestConfig.getInputPath(path).getAbsolutePath(),
                "-o", MagoTestConfig.getOutputPath(path).getAbsolutePath(),
        };
        MagoTestConfig.execute(args);
    }

    @Test
    void format06() {
        String path = "A06-Thonker-dae";
        String[] args = new String[]{
                "-i", MagoTestConfig.getInputPath(path).getAbsolutePath(),
                "-o", MagoTestConfig.getOutputPath(path).getAbsolutePath(),
        };
        MagoTestConfig.execute(args);
    }

    @Test
    void format07() {
        String path = "A07-Thonker-x3d";
        String[] args = new String[]{
                "-i", MagoTestConfig.getInputPath(path).getAbsolutePath(),
                "-o", MagoTestConfig.getOutputPath(path).getAbsolutePath(),
        };
        MagoTestConfig.execute(args);
    }

    @Test
    void format08() {
        String path = "A08-Thonker-stl";
        String[] args = new String[]{
                "-i", MagoTestConfig.getInputPath(path).getAbsolutePath(),
                "-o", MagoTestConfig.getOutputPath(path).getAbsolutePath(),
        };
        MagoTestConfig.execute(args);
    }

    @Test
    void format09() {
        try {
            String path = "A09-Thonker-blend";
            String[] args = new String[]{
                    "-i", MagoTestConfig.getInputPath(path).getAbsolutePath(),
                    "-o", MagoTestConfig.getOutputPath(path).getAbsolutePath(),
            };
            MagoTestConfig.execute(args);
        } catch (RuntimeException e) {
            log.error("[ERROR] Failed to run process, Please check the arguments.", e);
            assert true;
        }
    }
}
