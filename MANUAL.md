mago-3d-tiler Manual
===
updated at 2026-7-29 by znkim

# Overview

mago 3DTiler is a command-line tool for converting various 3D data formats into `3D Tiles` format.   
`3D Tiles` is a format developed by `Cesium, Inc.` and is currently registered as an `OGC standard`.  
mago 3DTiler supports data conversion of `b3dm`, `i3dm`, and `pnts` types.   
`b3dm` represents batched 3D models, `i3dm` represents GPU-instanced 3D models, and `pnts` represents point cloud data.

# Getting Started
mago 3DTiler can be executed using Docker or directly with Java.

## Execute mago 3DTiler with Docker
use the following command to run mago 3DTiler.

### pull docker image
```bash
docker pull gaia3d/mago-3d-tiler
```

Specify the input and output data paths through the workspace volume.

```bash
docker run --rm -v "/workspace:/workspace" gaia3d/mago-3d-tiler --input /workspace/3ds-samples --output /workspace/sample-3d-tiles --inputType 3ds --crs 5186
```

### Docker memory tuning
For large meshes, point clouds, CityGML, or photogrammetry inputs, set both the container memory limit and JVM options. Java reads `JAVA_TOOL_OPTIONS` automatically before starting mago 3DTiler.

```bash
docker run --rm --memory=24g \
  -e JAVA_TOOL_OPTIONS="-Xms4g -Xmx16g -XX:+UseG1GC -XX:MaxGCPauseMillis=200 -XX:+UseStringDeduplication" \
  -v "/workspace:/workspace" \
  gaia3d/mago-3d-tiler \
  --input /workspace/3ds-samples --output /workspace/sample-3d-tiles --inputType 3ds --crs 5186
```

For percentage-based sizing inside a container:

```bash
docker run --rm --memory=24g \
  -e JAVA_TOOL_OPTIONS="-XX:InitialRAMPercentage=12.5 -XX:MaxRAMPercentage=70 -XX:+UseG1GC -XX:MaxGCPauseMillis=200 -XX:+UseStringDeduplication" \
  -v "/workspace:/workspace" \
  gaia3d/mago-3d-tiler \
  --input /workspace/3ds-samples --output /workspace/sample-3d-tiles --inputType 3ds --crs 5186
```

### Docker example with compression options
Converts textured OBJ buildings with Draco geometry, KTX2 textures and unlit materials (see [Compressing Geometry and Textures](#compressing-geometry-and-textures-draco--ktx2--unlit)).
The `LANG`, `LC_ALL` and `sun.jnu.encoding` settings keep non-ASCII (for example Korean) file and folder names intact.

```bash
docker pull gaia3d/mago-3d-tiler:1.18.0

docker run --rm -e LANG=C.UTF-8 -e LC_ALL=C.UTF-8 \
  -e "JAVA_TOOL_OPTIONS=-Xmx20g -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8" \
  -v "/workspace:/workspace" \
  gaia3d/mago-3d-tiler:1.18.0 \
  -i "/workspace/obj-buildings" \
  -o "/workspace/obj-buildings-tiles" \
  -t /tmp/mago -it obj -r -c 5186 \
  -mcp draco -tcp ktx2 -ul \
  -l "/workspace/obj-buildings-tiles/tiler.log"
```

On Windows, replace the line-ending `\` with `^` in Command Prompt or with `` ` `` in PowerShell, and mount a Windows folder such as `-v "D:\data:/workspace"`.

When building a custom Docker image with Jib, JVM options can be set in `mago-tiler/build.gradle`. If a custom `entrypoint` is used, include the JVM options in the entrypoint or pass them at runtime with `JAVA_TOOL_OPTIONS`.

### Using Docker Compose
Also, you can use Docker Compose to run mago 3DTiler.
When using Docker Compose, you can specifically set the input and output data paths through volume mapping.

Create a `docker-compose.yml` file with the following content:
```yaml
version: '3.8'
name: mago-3d-tiler
services:
  mago-tiler:
    image: gaia3d/mago-3d-tiler:latest
    pull_policy: always
    platform: linux/amd64
    container_name: mago-tiler
    mem_limit: 24g
    environment:
      JAVA_TOOL_OPTIONS: "-Xms4g -Xmx16g -XX:+UseG1GC -XX:MaxGCPauseMillis=200 -XX:+UseStringDeduplication"
    volumes:
      - C:/input:/input
      - D:/output:/output
    command: >
      --input /input/INPUT_DATA_DIR
      --output /output/OUTPUT_DATA_DIR
```

### Execute mago 3DTiler with Java
You can also run mago 3DTiler directly using the jar file.   
Download the latest `mago-3d-tiler.jar` file from the releases page or build it from the source code.  
Currently, **JDK 25** is required.

```
java -jar mago-3d-tiler.jar --input "/data/input/sample" --output "/data/output/sample"
```

or using short options

```
java -jar mago-3d-tiler.jar -i "/data/input/sample" -o "/data/output/sample"
```

The jar runs on Windows x64, Linux x64/arm64 and macOS x64/arm64 (Apple Silicon). Building from source needs a JDK 25, not a JRE.

Photogrammetry conversion (`-pg`) uses OpenGL. On a Linux server without a display, start a virtual display with `xvfb` first:

```
sudo apt-get install -y xvfb
Xvfb :1 -screen 0 1024x768x24 &
DISPLAY=:1 java -jar mago-3d-tiler.jar -i "/data/input/sample" -o "/data/output/sample" -pg
```

### JVM memory tuning
mago 3DTiler can require a large Java heap for large meshes, point clouds, CityGML, or photogrammetry inputs. The warning `Maximum memory is less than the recommended 16GB` checks the JVM maximum heap, not the physical RAM installed on the PC.

For large jobs, start the jar with an explicit heap size:

```bash
java -Xms4g -Xmx16g -jar mago-3d-tiler.jar --input "/data/input/sample" --output "/data/output/sample"
```

Recommended JVM options:

```bash
java -Xms4g -Xmx16g -XX:+UseG1GC -XX:MaxGCPauseMillis=200 -XX:+UseStringDeduplication -Dfile.encoding=UTF-8 -Djava.awt.headless=true -jar mago-3d-tiler.jar --input "/data/input/sample" --output "/data/output/sample"
```

You can also size the heap as a percentage of available memory instead of a fixed value:

```bash
java -XX:InitialRAMPercentage=12.5 -XX:MaxRAMPercentage=50 -XX:+UseG1GC -XX:MaxGCPauseMillis=200 -XX:+UseStringDeduplication -Dfile.encoding=UTF-8 -Djava.awt.headless=true -jar mago-3d-tiler.jar --input "/data/input/sample" --output "/data/output/sample"
```

Use `-Xmx16g` only on machines with enough free RAM. On a 32GB machine, 16GB heap is usually reasonable if no other heavy process is running. For troubleshooting out-of-memory failures, add:

```bash
-XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=./heap-dumps
```

## Supported Formats
for input data formats, various 3D model formats, GIS vector formats, point-cloud formats, and BIM/CityModel formats are supported.

### Supported 3D Model Input Types
| Category | Format Name       | Extension(s)            | Support Level             |
|----------| ----------------- | ----------------------- | ------------------------- |
| 3D Model | glTF 2.0          | `.gltf`, `.glb`         | **Full**                  |
|          | FBX               | `.fbx` (ASCII / Binary) | **Full**                  |
|          | Collada           | `.dae`                  | **Full**                  |
|          | Wavefront Object  | `.obj`                  | **Full**                  |
|          | 3D Studio         | `.3ds`, `.ase`          | **Full**                  |
|          | Stereolithography | `.stl`                  | **Full**                  |
|          | LightWave         | `.lwo`, `.lws`          | **Full**                  |
|          | DirectX X         | `.x`                    | **Full**                  |
|          | Stanford PLY      | `.ply`                  | **Full** *(3D Mesh only)* |

### Supported GIS Vector Input Types
| Category   | Format Name    | Extension(s)        | Support Level   |
| ---------- | -------------- | ------------------- |-----------------|
| GIS Vector | Esri Shapefile | `.shp`              | **Full**        |
|            | GeoJSON        | `.geojson`, `.json` | **Full**        |
|            | GeoPackage     | `.gpkg`             | **Partial**     |

### Supported Point-Cloud Input Types
| Category    | Format Name | Extension(s)   | Support Level |
| ----------- | ----------- | -------------- | ------------- |
| Point Cloud | LAS / LAZ   | `.las`, `.laz` | **Full**      |

### Supported BIM Input Types
| Category   | Format Name | Extension(s) | Support Level |
| ---------- | ----------- | ------------ | ------------- |
| City Model | CityGML     | `.gml`, `.xml` | **Partial** |
|            | IndoorGML   | `.gml` (needs `--inputType indoorgml`) | **Partial** |
| BIM        | IFC (STEP)  | `.ifc`       | **Partial**   |

KML files (`.kml`) that place 3D models are read as well, and are picked first when the input directory holds one. A `.gml` file is read as CityGML unless `--inputType indoorgml` is given.

## Command Line Options

### General Options
Options for general program behavior.

| Option               | Required | Description                                          |
| -------------------- | :------: | ---------------------------------------------------- |
| `-h`, `--help`       |    No    | Print help                                           |
| `-q`, `--quiet`      |    No    | Quiet / silent mode                                  |
| `-v`, `--verbose`    |    No    | Enable debug-level logs without changing log format  |
| `-d`, `--debug`      |    No    | Enable detailed debug output and stop on thread bugs |
| `-l`, `--log <arg>`  |    No    | Output log file path                                 |
| `-t`, `--temp <arg>` |    No    | Temporary directory path (Default: `{OUTPUT}/temp`)  |
| `-lt`, `--leaveTemp` |    No    | Leave temporary files                                |
| `-r`, `--recursive`  |    No    | Recursive directory traversal (on without the option when the input directory has sub-directories) |
| `-m`, `--merge`      |    No    | Merge multiple `tileset.json` files                  |
| `-mc`, `--multiThreadCount <arg>` | No | Thread count for pre/post-processing and the photogrammetry stages (Default: half of the CPU cores, at most 3) |

### Input/Output Options
Options for input and output data paths and types. Specify `--inputType` when the input type is not detected automatically. If `--outputType` is not specified, all data except point clouds is generated as `b3dm` by default.

| Option                      | Required | Description                               |
| --------------------------- | :------: | ----------------------------------------- |
| `-i`, `--input <arg>`       |   Yes    | Input directory path                      |
| `-o`, `--output <arg>`      |   Yes    | Output directory path                     |
| `-it`, `--inputType <arg>`  |    No    | Input file type: `kml`, `3ds`, `fbx`, `obj`, `gltf/glb`, `dae`, `stl`, `ply`, `3mf`, `x3d`, `ifc`, `las/laz`, `citygml`, `indoorgml`, `shp`, `geojson`, `gpkg` |
| `-ot`, `--outputType <arg>` |    No    | Output 3D Tiles type: `b3dm`, `i3dm`, `pnts`, `forest` (Default: `pnts` for `las/laz`, otherwise `b3dm`) |
| `-te`, `--terrain <arg>`    |    No    | GeoTIFF path/directory or local Quantized Mesh `layer.json` for `clampToGround` |
| `-ge`, `--geoid <arg>`      |    No    | Height reference correction: `Ellipsoid`, `EGM84`, `EGM96`, `EGM2008`, or a custom GeoTIFF path |
| `-if`, `--instance <arg>`   |    No    | I3DM instance file path (Default: `{INPUT}/instance.dae`) |

The input, terrain, geoid and instance paths are only read: read-only folders and mounts work.

### Coordinate System / Transform Options
Options for coordinate system and coordinate transformation.

| Option                       | Required | Description                            |
| ---------------------------- | :------: | -------------------------------------- |
| `-c`, `--crs <arg>`          |    No    | CRS EPSG code, such as `4326`, `3857`, `4978`, `5186` (Default: the CRS of the file for `shp`, `geojson` and `gpkg`, `4326` for `geojson` without one, otherwise `3857`) |
| `-p`, `--proj <arg>`         |    No    | Proj4 parameters. When set, `--crs` is ignored |
| `-xo`, `--xOffset <arg>`     |    No    | X offset for coordinate transform      |
| `-yo`, `--yOffset <arg>`     |    No    | Y offset for coordinate transform      |
| `-zo`, `--zOffset <arg>`     |    No    | Z offset for coordinate transform      |
| `-lon`, `--longitude <arg>`  |    No    | Longitude (must be used with latitude) |
| `-lat`, `--latitude <arg>`   |    No    | Latitude (must be used with longitude) |
| `-rx`, `--rotateXAxis <arg>` |    No    | Rotate X-axis in degrees               |
| `-fc`, `--flipCoordinate`    |    No    | Flip X/Y coordinates for 2D GIS data   |

How the placement options combine:

| Input | Placement | `--xOffset/--yOffset/--zOffset` | Height |
| --- | --- | --- | --- |
| 3D model with `--crs`/`--proj` | Model coordinates are read in that CRS | Added to the model coordinates before the CRS transform (CRS units) | Model Z, plus terrain and geoid if set |
| 3D model with `--longitude/--latitude` | Model origin is placed at that point (local meters, transverse Mercator) | Added in meters east/north/up | Model Z, plus terrain and geoid if set |
| 3D model with neither | Model coordinates are read as `EPSG:3857` meters | Same as with `--crs` | Same as with `--crs` |
| GIS vector (SHP, GeoJSON, GPKG, CityGML) | Feature coordinates in `--crs` or the file's CRS | Meters east/north/up after placement | Altitude/height columns, plus terrain and geoid if set |
| KML-placed models and instances (i3dm) | KML or point feature position | Meters east/north/up | Height above ground (terrain + geoid), or the given altitude plus geoid for `altitudeMode=absolute` |
| `--crs 4978` (ECEF) | Model coordinates are ECEF | Not applied | As given |

`--crs`/`--proj` and `--longitude/--latitude` cannot be used together. `--geoid` adds the geoid undulation to every output type (batched, instanced, photogrammetry), so orthometric heights become ellipsoidal heights.

### Tileset Options
Options for 3D Tiles tileset generation.

| Option                             | Required | Description                                  |
| ---------------------------------- | :------: | -------------------------------------------- |
| `-ra`, `--refineAdd`               |    No    | Set tileset refine mode to `ADD` (always on for `shp`, `geojson`, `gpkg`, `citygml` and `indoorgml` input written as `b3dm`) |
| `-nl`, `--minLod <arg>`            |    No    | Minimum LOD                                  |
| `-xl`, `--maxLod <arg>`            |    No    | Maximum LOD                                  |
| `-ng`, `--minGeometricError <arg>` |    No    | Minimum geometric error                      |
| `-mg`, `--maxGeometricError <arg>` |    No    | Maximum geometric error                      |
| `-mp`, `--maxPoints <arg>`         |    No    | Maximum number of points per tile            |
| `-mcp`, `--meshCompression <arg>`  |    No    | Mesh compression: `none` (Default), `quantize` (`KHR_mesh_quantization`) or `draco` (`KHR_draco_mesh_compression`, batched and instanced models) |
| `-tcp`, `--textureCompression <arg>` | No     | Texture compression: `none` (Default, source JPEG/PNG) or `ktx2` (Basis Universal ETC1S with mipmaps, `KHR_texture_basisu`, about 1/8 of the GPU memory). |
| `-mts`, `--maxTileTextureSize <arg>` | No     | Batched models: texture budget of one tile, as the side of a square atlas in pixels (Default: `2048`, at least `64`) |
| `-ul`, `--unlit`                   |    No    | Write unlit materials (`KHR_materials_unlit`): textures show their own colors without scene lighting |
| `-qt`, `--quantize`                |    No    | Deprecated, same as `--meshCompression quantize` |
| `-tv`, `--tilesVersion <arg>`      |    No    | 3D Tiles version: `1.0` or `1.1` (Default: `1.1`) |
| `-vr`, `--validationReport`        |    No    | Write per-file validation reports and a batch summary |

### Point-Cloud Options
Options for point-cloud data conversion.

| Option                       | Required | Description                  |
| ---------------------------- | :------: | ---------------------------- |
| `-pcr`, `--pointRatio <arg>` |    No    | Percentage of sampled points |
| `-f4`, `--force4ByteRGB`     |    No    | Force 4-byte RGB             |

### GIS Vector Options
Options for GIS vector data conversion.

| Option                            | Required | Description                               |
| --------------------------------- | :------: | ----------------------------------------- |
| `-af`, `--attributeFilter <arg>`  |    No    | Attribute filter for extrusion, such as `classification=window,door;type=building` |
| `-hc`, `--heightColumn <arg>`     |    No    | Height column (Default: `height`, meters) |
| `-ac`, `--altitudeColumn <arg>`   |    No    | Altitude column (Default: `altitude`, meters) |
| `-hd`, `--headingColumn <arg>`    |    No    | Heading column for I3DM (Default: `heading`, degrees) |
| `-scl`, `--scaleColumn <arg>`     |    No    | Scale column for I3DM (Default: `scale`)  |
| `-den`, `--densityColumn <arg>`   |    No    | Density column for I3DM (Default: `density`) |
| `-dc`, `--diameterColumn <arg>`   |    No    | Pipe diameter column (Default: `diameter`, millimeters) |
| `-mh`, `--minimumHeight <arg>`    |    No    | Minimum extrusion height (Default: `0.0`, meters) |
| `-aa`, `--absoluteAltitude <arg>` |    No    | Absolute altitude for all features; overrides altitude column |
| `-sh`, `--skirtHeight <arg>`      |    No    | Building skirt height (Default: `4.0`, meters) |

### Experimental Options
These options are available but may change in future releases.

| Option                                  | Required | Description                                  |
| --------------------------------------- | :------: | -------------------------------------------- |
| `-pg`, `--photogrammetry`               |    No    | Compatibility-focused photogrammetry tiling  |
| `-hdr`, `--highDynamicRange`            |    No    | Photogrammetry: balance texture exposure (HDR correction) before tiling |
| `-sbn`, `--splitByNode`                 |    No    | Split tiles by scene graph nodes             |
| `-cc`, `--curvatureCorrection`          |    No    | Apply ellipsoid curvature correction         |
| `-urt`, `--updateRootTransform <arg>`   |    No    | Add 16 comma-separated transform values to the root node of `tileset.json` |
| `-tm`, `--tilingMode <arg>`             |    No    | 3D Tiles hierarchy mode: `explicit` or `implicit` |
| `-isl`, `--implicitSubtreeLevels <arg>` |    No    | Implicit tiling subtree levels (Default: `4`, `1` to `10`) |

### Deprecated Options
These options remain for compatibility and should be avoided in new workflows.

| Option                            | Required | Description                      |
| --------------------------------- | :------: | -------------------------------- |
| `-glb`, `--glb`                   |    No    | Deprecated GLB generation        |
| `-igtx`, `--ignoreTextures`       |    No    | Deprecated texture ignore option |
| `-mx`, `--maxCount <arg>`         |    No    | No effect, kept for compatibility (was: maximum triangles per node) |
| `-sp`, `--sourcePrecision`        |    No    | No effect, kept for compatibility (was: original point cloud precision) |
| `-nc`, `--nameColumn <arg>`       |    No    | No effect, kept for compatibility (was: name column) |

## Batched Model Conversion Cases

### Batched 3D Model (b3dm)
The example below shows how to convert various modeled 3D building data.
Can be used to convert common data.
Except for point cloud data, if you do not enter an outputType, it will be generated as b3dm.

```
java -jar mago-3d-tiler.jar --input "/input_path/kml_with_collada" --output "/output_path/kml_with_collada"
```

### DEM elevation application case
This is the case of putting 3D data on the terrain height of a single channel such as GeoTIFF.
```
java -jar mago-3d-tiler.jar --input "/input_path/sample" --output "/output_path/sample" --terrain "/input_path/sample/terrain.tif"
```

multiple terrain files case :
```
java -jar mago-3d-tiler.jar --input "/input_path/sample" --output "/output_path/sample" --terrain "/input_path/sample/terrain_dir"
```

### Geoid Height Correction
Use `--geoid` when input heights are referenced to a geoid model and should be corrected during tiling. The default is `Ellipsoid`, which applies no geoid correction.

Built-in geoid models:
```bash
java -jar mago-3d-tiler.jar --input "/input_path/sample" --output "/output_path/sample" --geoid EGM84
java -jar mago-3d-tiler.jar --input "/input_path/sample" --output "/output_path/sample" --geoid EGM96
java -jar mago-3d-tiler.jar --input "/input_path/sample" --output "/output_path/sample" --geoid EGM2008
```

Custom GeoTIFF geoid file or directory:
```bash
java -jar mago-3d-tiler.jar --input "/input_path/sample" --output "/output_path/sample" --geoid "/input_path/geoid/custom-geoid.tif"
```

### Converting 3D data with an applied coordinate system
This is the case of converting 3D data that already has a coordinate system applied to it.
The example below is a sample of converting 3ds (3D MAX) data. It converts to the case where the data has a coordinate system applied to it by adding the `crs` option.
In this case, we have entered the EPSG:5186 coordinate system.

```
java -jar mago-3d-tiler.jar --input "/input_path/3ds" --inputType "3ds" --output "/output_path/3ds" --crs "5186"
```

### Converting 3D data with curvature correction
When converting 3D data with a wide range, you may need to apply earth curvature correction.
In this case, you can apply curvature correction by adding the `--curvatureCorrection` option.
```
java -jar mago-3d-tiler.jar --input "/input_path/kml_with_collada" --inputType "obj" --output "/output_path/kml_with_collada" --crs "5186" --curvatureCorrection
```

---

### Compressing Geometry and Textures (Draco / KTX2 / Unlit)
Batched (b3dm/glb) and instanced (i3dm) models can compress their geometry and textures. The options can be combined.

| Option | Extension | Effect |
| ------ | --------- | ------ |
| `--meshCompression draco` | `KHR_draco_mesh_compression` | Geometry about 30-40% of its original size. Positions are quantized to 16 bits, texture coordinates to 14 and colors to 8; normals and feature IDs are kept exact |
| `--meshCompression quantize` | `KHR_mesh_quantization` | 16-bit positions and byte normals, about 10% smaller geometry; same as the former `--quantize` |
| `--textureCompression ktx2` | `KHR_texture_basisu` | Basis Universal ETC1S textures with mipmaps, about 1/8 of the GPU memory of JPEG/PNG; conversion takes about 2.5 times longer |
| `--unlit` | `KHR_materials_unlit` | Textures show their own colors without scene lighting, suited to photo-textured buildings |

Draco applies to batched (b3dm, glb) and instanced (i3dm) models; pnts content is written uncompressed with a warning.
Viewers must support the extensions used (CesiumJS supports all of them).
With `-tilesVersion 1.0`, KTX2 textures are embedded in the glTF instead of the data URIs 1.0 content otherwise uses, so the viewer must support `KHR_texture_basisu` for 1.0 content as well.

Smallest output and GPU memory:
```
java -jar mago-3d-tiler.jar --input "/input_path/obj" --output "/output_path/obj" --inputType obj --crs 5186 --meshCompression draco --textureCompression ktx2 --unlit
```

Faster conversion, geometry compression only:
```
java -jar mago-3d-tiler.jar --input "/input_path/obj" --output "/output_path/obj" --inputType obj --crs 5186 --meshCompression draco
```

For photogrammetry (`--photogrammetry`), `--meshCompression quantize --textureCompression ktx2 --unlit` is the tested combination.

## GPU Instance Model Conversion Cases

### Instanced 3D Model (i3dm)

When converting instance model data, the following options are available for conversion.
(kml with collada) data, and the `outputType` option is required in the current version.

```
java -jar mago-3d-tiler.jar --input "/input_path/i3dm" --output "/output_path/i3dm" --outputType "i3dm"
```

The instance model is written once and shared by every tile: 3D Tiles 1.0 tiles refer to `data/instance-<n>.glb`, and 3D Tiles 1.1 tiles keep only their instance transforms and metadata in the GLB and read the model mesh and textures from a shared `data/instance-<hash>.bin` buffer.

### Converting i3dm data to Shape

To converting i3dm as a Shape file with Point geometry type, you can convert it with the following options.
You need to specify `inputType` as shp and specify the path to the instance file through the 'instance' option.

```
java -jar mago-3d-tiler.jar --input "/input_path/i3dm" --output "/output_path/i3dm" --inputType "shp" --outputType "i3dm" --instance "/input_path/instance.gltf"
```

### Instance refine modes

`i3dm` and `forest` output place instances over several depths. Which instances a tile shows is fixed per instance
(by its position), so the output is the same on every run.

| Mode | Option | Tiles | Where an instance appears |
|------|--------|-------|---------------------------|
| Density `REPLACE` | (default) | Each depth shows a spatially even subset of the instances in the tile, about four times denser than the depth above, with a more detailed model LOD. Tiles with at most 128 instances show all of them. | In its leaf tile, and in coarser tiles if it was picked for them; a child always shows what its parent showed. |
| `ADD` | `--refineAdd` | Each depth adds instances not shown above, at full model detail. | In exactly one tile. |

`forest` output uses the same modes (3D Tiles 1.0, explicit tiling), starting with a larger geometric error.
All instances of a run use one model: KML placemarks that point at different models are rejected; convert each model's placemarks separately.

---
## GIS Vector Data Conversion Cases

### Converting 2D GIS Polygon Data
The example below extrudes 2D GIS polygon data.
The extrusion height can be specified to reference a customized attribute name using the `--heightColumn <arg>` attribute.
Similarly, the extrusion start height defaults to 0, and the height of the base plane can be specified via `--altitudeColumn <arg>`.

```
java -jar mago-3d-tiler.jar --input "/input_path/shp" --inputType "shp" --output "/output_path/shp" --crs "5186"
```
or
```
java -jar mago-3d-tiler.jar --input "/input_path/shp" --inputType "shp" --output "/output_path/shp" --crs "5186" --heightColumn "height"
```

### Converting 2D GIS Polyline Data
Convert polyline data to pipe. Polyline data with a z-axis can be converted via the `diameter` property.
The default dimension for a pipe in mago 3DTiler is diameter and The length is in millimeters (mm)
```
java -jar mago-3d-tiler.jar --input "/input_path/shp" --inputType "shp" --output "/output_path/shp" --crs "5186"
```
or
```
java -jar mago-3d-tiler.jar --input "/input_path/shp" --inputType "shp" --output "/output_path/shp" --crs "5186" --diameterColumn "diameter"
```

### Converting 2D GIS Point Data
When converting point data, you can convert it to i3dm by specifying the instance model through the `--instance <arg>` option.
```
java -jar mago-3d-tiler.jar --input "/input_path/geopackage" --inputType "gpkg" --output "/output_path/geopackage" --crs "5186" --outputType "i3dm" --instance "instance.glb"
```

## Point-Clouds Data Conversion Cases

### Converting Point-Clouds data (Point Clouds)

When converting point-clouds data, the following default options are available for conversion.
If the input data is "las", the `--outputType` will automatically be `pnts`.

```
java -jar mago-3d-tiler.jar --input "/input_path/las" --inputType "las" --output "/output_path/las"
```
or
```
java -jar mago-3d-tiler.jar --input "/input_path/las" --inputType "las" --output "/output_path/las" --outputType "pnts"
```

## Special Conversion Cases

### Up-Axis Swap Example
mago3dTiler treats mesh data as z-up. If your original data is y-up (e.g. OBJ or 3DS exported from a y-up tool), add `--rotateXAxis 90` to stand it up.
```
java -jar mago-3d-tiler.jar --input "/input_path/y-up-obj" --inputType "obj" --output "/output_path/y-up-obj" --rotateXAxis "90"
```
FBX files declare their up axis (`UpAxis` in GlobalSettings), and since 1.18.0 it is applied automatically, so y-up FBX needs no option. `--rotateXAxis` on FBX now rotates on top of that; remove `--rotateXAxis 90` from older FBX commands. FBX units (`UnitScaleFactor`) are not applied.

### Translating Data to Origin
When converting data that is not located at the origin, you can use the `--xOffset`, `--yOffset`, and `--zOffset` options to translate it to the origin.
```
java -jar mago-3d-tiler.jar --input "/input_path/translated-model" --inputType "gltf" --output "/output_path/translated-model" --zOffset "50.0" --crs "5186"
```

### Converting CityGML
When converting CityGML, it is recommended to set `--inputType citygml`.
CityGML data can have different extensions, such as `.xml` and `.gml`.
```
java -jar mago-3d-tiler.jar --input "/input_path/citygml" --inputType "citygml" --output "/output_path/citygml" --crs "5186"
```

### Photogrammetry Tiling
When converting photogrammetry data, use `--photogrammetry` to enable the experimental compatibility-focused pipeline. This pipeline makes broader use of CPU processing and includes performance and visual-quality improvements.
```
java -jar mago-3d-tiler.jar --input "/input_path/photogrammetry" --output "/output_path/photogrammetry" --inputType "obj" --outputType "b3dm" --crs "5186" --photogrammetry
```
The `--outputType "b3dm"` option can be omitted as below.
```
java -jar mago-3d-tiler.jar --input "/input_path/photogrammetry" --output "/output_path/photogrammetry" --inputType "obj" --crs "5186" --photogrammetry
```
Add `--highDynamicRange` to balance the exposure of the textures before tiling. Only the texture copies in the temp directory are changed.
```
java -jar mago-3d-tiler.jar --input "/input_path/photogrammetry" --output "/output_path/photogrammetry" --inputType "obj" --crs "5186" --photogrammetry --highDynamicRange
```
`--multiThreadCount` sets the number of threads of the photogrammetry stages (leaf decimation, cutting, LOD generation). When it is not given, the leaf decimation and cutting use 3 threads and the LOD 1-7 generation uses 4 threads. Data sets smaller than one leaf tile (25 m) are tiled with two levels (LOD 0 and LOD 1).

### Converting Large Point-Clouds Data
When converting large point-clouds, you can use the `--pointRatio` option to adjust the percentage of conversion points from the source data as follows.
In the example below, 25% of the points are converted.
```
java -jar mago-3d-tiler.jar --input "/input_path/las" --inputType "las" --output "/output_path/las" --pointRatio "25"
```
