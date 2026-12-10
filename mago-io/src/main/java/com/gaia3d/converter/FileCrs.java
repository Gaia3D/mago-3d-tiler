package com.gaia3d.converter;

import com.gaia3d.util.GlobeUtils;
import lombok.extern.slf4j.Slf4j;
import org.locationtech.proj4j.CoordinateReferenceSystem;

/**
 * The CRS of each input file: the file's own CRS (.prj, GeoJSON crs, GeoPackage SRS) unless the user set one with
 * --crs or --proj, otherwise the CRS the options started with. Each file sets it again, so the CRS of one file does
 * not stick to the next.
 */
@Slf4j
public class FileCrs {
    private final Parametric3DOptions options;
    private final CoordinateReferenceSystem defaultCrs;

    public FileCrs(Parametric3DOptions options) {
        this.options = options;
        this.defaultCrs = options.getSourceCrs();
    }

    /**
     * Sets the source CRS of the options for one file and returns it.
     *
     * @param fileCrs the CRS read from the file, null when it has none
     */
    public CoordinateReferenceSystem apply(org.geotools.api.referencing.crs.CoordinateReferenceSystem fileCrs) {
        CoordinateReferenceSystem crs = defaultCrs;
        if (!options.isForceCrs() && fileCrs != null) {
            CoordinateReferenceSystem converted = GlobeUtils.convertProj4jCrsFromGeotoolsCrs(fileCrs);
            if (converted == null) {
                log.warn("[WARN] The CRS of the file has no EPSG code, {} is used. Set it with --crs or --proj.", defaultCrs == null ? "none" : defaultCrs.getName());
            } else {
                crs = converted;
            }
        }
        options.setSourceCrs(crs);
        if (crs != null) {
            log.info(" - Coordinate Reference System : {}", crs.getName());
        }
        return crs;
    }
}
