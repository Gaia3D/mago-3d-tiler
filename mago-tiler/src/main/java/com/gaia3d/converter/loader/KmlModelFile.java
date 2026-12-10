package com.gaia3d.converter.loader;

import com.gaia3d.util.ImageUtils;

import java.io.File;

final class KmlModelFile {
    private KmlModelFile() {
    }

    /**
     * The model a KML placemark links to, relative to the KML file. The href is matched case-insensitively and with
     * either separator, as KML files written on Windows need it on case-sensitive file systems.
     */
    static File resolve(File kmlFile, String href) {
        File folder = kmlFile.getAbsoluteFile().getParentFile();
        File model = ImageUtils.getChildFile(folder, href);
        return model != null ? model : new File(folder, href);
    }
}
