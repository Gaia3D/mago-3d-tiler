# mago-3d-tiler v1.18.0

This release makes **photogrammetry tiling multi-threaded** from leaf to root, adds **Draco, KTX2 and a shared model buffer for i3dm**, and checks every release output against the 3D Tiles validator. Placement, materials, LOD simplification and point cloud shading were reviewed across all input formats.

v1.17.1 was not released on its own; its changes are part of this release: temporary files are removed when a run fails or is stopped, the free space of the temp and output drives is checked before writing, and the point cloud shuffle reads and writes each bucket at most twice (see [RELEASE_NOTES_1.17.1.md](RELEASE_NOTES_1.17.1.md)).

## [New Features]

- **Multi-threaded Photogrammetry LODs**  
  Leaf scenes are decimated in parallel before cutting (texture-aware remesh of dense areas, then half-edge decimation). LOD 1 and 2 are decimated and LOD 3 and up are remeshed with oblique-camera retexturing in parallel workers. The same input gives byte-identical tiles on every run and with any thread count. `--multiThreadCount` (`-mc`) sets the thread count of every photogrammetry stage; it is no longer deprecated.  
  On the Sangji campus sample (ContextCapture DAE, 16 tiles, 478 MB) a conversion takes about 15 minutes instead of 25, and the output is 23% smaller (262 → 202 MB) with the same 1,821 contents.

- **Texture Budget per Tile**  
  `--maxTileTextureSize` (`-mts`, default 2048) caps the atlases of one batched tile at size × size texels together, 16 MB of GPU memory uncompressed; larger tiles shrink their sources to fit. `4096` keeps the 1.17 limits (#137).

- **Small Photogrammetry Areas**  
  Data sets smaller than one leaf tile (25 m) are tiled with a leaf of a tenth of their extent in two levels (LOD 0 and LOD 1) instead of failing with a negative octree depth.

- **HDR Texture Correction** (`--highDynamicRange`, `-hdr`, experimental)  
  Balances the exposure of photogrammetry textures across the data set before tiling. Only the temporary copies are changed; source textures are never written.

- **Draco, KTX2 and Unlit for i3dm**  
  `--meshCompression draco`, `--textureCompression ktx2` and `--unlit` now apply to instanced models. 3D Tiles 1.1 i3dm move the model's mesh and images into one `data/instance-<hash>.bin` that every tile refers to, and each texture is encoded once.  
  On I03-seoul-yeouido-gpkg (3,276 contents) the 1.1 output drops from 4.3 GB / 305 s to 137 MB plus one 1.3 MB shared buffer / 43 s.

- **CityGML Appearances**  
  CityGML `ParameterizedTexture` (texture coordinates per ring) and `X3DMaterial` colors are applied per surface; the first theme is used and missing images fall back to the material color (#118). `ImplicitGeometry` is not converted yet (#129).

- **Point Cloud Intensity Shading**  
  LAS/LAZ files without RGB are shaded in grayscale from their intensity (1st-99th percentile of the first 200k points) instead of one flat gray (#35, #126).

- **arm64 and macOS Natives**  
  The jar bundles LWJGL natives for linux-arm64, macos and macos-arm64, so it runs on Apple Silicon and in the arm64 Docker image (#53, #65, #76, #127).

## [Feature Improvements]

- **Simplified Batched LODs**  
  Coarser REPLACE LOD contents of batched models merge their flat regions by quadric edge collapse: a collapse may move the surface at most 1 cm and turn no face by more than about one degree, so roofs, creases and shading keep their shape; borders, UV seams, colors and object borders stay fixed (#120, #136).

- **i3dm and Forest LODs**  
  One explicit tiler serves i3dm and forest: REPLACE tiles show a growing, position-ranked subset of their instances and ADD shows each instance once; the instance model is batched once per LOD (#124).

- **FBX Up Axis**  
  FBX files are turned Z-up from their declared `UpAxis` automatically (#82).

- **Validated Output**  
  Release and smoke tests check tileset structure, content files, geometric error order and root position, and run `3d-tiles-validator` 0.6.1 when Node.js is available (#116).

- **KML Reading**  
  KML files are read with a streaming XML parser: every placemark and model at any depth of documents and folders, prefixed (`kml:`) elements, and `ExtendedData` as instance attributes. Batched KML input no longer stops at the first placemark, and a `Folder` root no longer fails for i3dm.

- **Filling Polygons with Instances**  
  Polygons are filled on a jittered grid in parallel, and the instances of a feature share one attribute map; the model is prepared once instead of once per instance. The instance tree reuses one longitude/latitude box per instance and builds sibling subtrees in parallel. A 4 km² forest of 4 million trees with 15 attributes converts in about 1 minute with `-Xmx8g`, where 1.17 ran out of memory (#133).

- **Faster Extruded Buildings**  
  SHP and GeoPackage buildings are written to temp files on `--multiThreadCount` threads while the next ones are extruded: 650,000 buildings in 67 s instead of 133 s with 3 threads.

## [Behavior Changes]

- **FBX:** drop `-rx 90` (`--rotateXAxis`). The up axis is now applied automatically, and an extra rotation turns the model further; a warning is logged.
- **Photogrammetry output differs from 1.17:**
  - leaves are decimated
  - LOD 1/2 keep boundary vertices up to 2°/3° (was 0.9°)
  - LOD 3 and up are remeshed in parallel workers with the 1.17 oblique-camera remesh
  - geometric error is 5% of the node size (was 5.5%), and leaves use 0.00001
- **Batched textures:** a tile holds at most 2048 × 2048 texels by default (was up to four 2048 atlases or one 4096 atlas, up to 64 MB of GPU memory); `--maxTileTextureSize 4096` keeps the 1.17 limits (#137).
- **`--crs`/`--proj` with `--longitude`/`--latitude`** is rejected instead of silently ignoring longitude and latitude (#78).
- **A failed worker task fails the run** instead of leaving a tileset that points at missing content files (#39).
- **Point cloud tile structure:** nodes carry only the quantization matrix (no TRS).
- **KML placement** follows the KML rules for batched, instanced and photogrammetry input:
  - every `<Placemark>` with a `<Model>` is converted, not only the first one
  - `heading`, `tilt` and `roll` turn batched models and 3D Tiles 1.1 instances too (heading clockwise from north)
  - `absolute` altitudes are above sea level (geoid) without the terrain; `clampToGround` (the KML default) ignores the altitude
- **Photogrammetry threads:** every photogrammetry stage uses `--multiThreadCount` (default: half of the CPU cores, at most 3); remesh and decimate used 4 threads and leaf decimate and scissoring 3 unless the option was given. KTX2 encoding stays within `--multiThreadCount` too (it used every core).
- **CRS of GIS vector files:** each SHP, GeoJSON or GeoPackage file uses its own CRS (`.prj`, `crs`, SRS) unless `--crs`/`--proj` is given; an explicit `--crs 3857` is no longer replaced by the file's CRS.
- **`--absoluteAltitude`** overrides the altitude column for extruded buildings and instances, as its help says.
- **Shapefiles without `.cpg`** are read as CP949 when their `.dbf` is not valid UTF-8.
- **Polygon instance fill (#133):**
  - one instance per `scale²/density` m² of the real area; the count used the Web Mercator area before, about 1.6x too many instances in Korea
  - instances keep their distance on a jittered grid instead of uniform random points, and neighbouring polygons do not double instances along a shared edge
  - forest headings are random per instance and the same on every run

## [Bug Fixes]

- Fixed offsets of 3D models with a CRS being added after placement (12 km off for EPSG:5186 with false-origin offsets, twice with `--curvatureCorrection`) (#117).
- Fixed `--geoid` being ignored for i3dm, instance offsets added in degrees, and absolute altitude added twice (#117).
- Fixed several geoid files adding up; batched, instanced, photogrammetry and point cloud use one terrain + geoid reference, and point clouds accept a quantized-mesh terrain (#117).
- Fixed batched textures losing BLEND/MASK alpha modes and normal, metallic-roughness, occlusion and emissive maps (#119).
- Fixed invalid `EXT_structural_metadata` (buffer view alignment, string lengths, misaligned columns) (#116).
- Fixed photogrammetry `--xOffset`/`--yOffset`/`--zOffset` being added before the up-axis rotation: a north offset became a height (the Sangji sample was placed 530 km under the ground).
- Fixed photogrammetry reMesh LODs cracking on flat ground and roofs: each piece was pushed out by half a remesh cell before vertex clustering.
- Fixed photogrammetry output changing from run to run (unseeded shuffle in the half-edge decimators, collections iterated in hash order, results merged in thread completion order). For every input, tile infos keep the file order and the input files are sorted by path, so the tile order no longer depends on thread timing or the file system.
- Fixed points and lines of a model (for example the edges of a Blender DAE) being read as triangles, which drew long dark triangles across the model (#138).
- Fixed 3MF embedded textures referenced by name.
- Fixed a singular quantization matrix for a single position.
- Fixed 3D Tiles 1.1 instances ignoring their heading (KML orientation and `--headingColumn`), and 1.0 instances keeping only the Z scale (`SCALE_NON_UNIFORM` is written when the scales differ).
- Fixed instance models other than glTF (DAE, OBJ, FBX and the other formats) lying on their side in i3dm: the model is written to the instance glTF in Y-up, and the tile regions use the model height instead of its depth.
- Fixed 3D Tiles 1.1 metadata property ids with other characters than `[a-zA-Z0-9_]` (Korean column names, `-`); the column name is kept as the property name.
- Fixed polygon instances failing for a GeoJSON without `crs` or a SHP without `.prj`, and a line feature failing the whole instance run (#133).
- Fixed GIS vector input:
  - upper-case `.SHP` files failing while reading the encoding, and `.cpg` values in lower case or with a BOM being ignored
  - the CRS of the first file being used for every later file of a folder
  - a blank or text altitude value aborting the conversion
  - attribute filters missing upper-case columns and numbers written as `3.0`
  - invalid polygons being dropped instead of repaired
  - `--flipCoordinate` being ignored for instances
  - pipes from longitude/latitude data placed at 0°, 0° without their depth offset, and a `name` column overwritten with null
  - shapefiles staying open after an error
- Fixed polygon tessellation (extruded buildings, CityGML, GeoJSON surfaces):
  - buildings with a courtyard losing a roof triangle and an outer wall
  - holes at the same distance from the polygon corner being filled (e.g. a grid of windows)
  - hole bridges crossing other holes, and holes with the same winding as the outer ring
  - walls collapsing when their first vertex is nearly collinear, walls at exactly 45° being dropped, and NaN normals
  - empty holes failing the file
- Fixed implicit tiling:
  - point cloud tiles: the implicit root used the fitted region while the octree splits the cube, so most points were outside their implicit tile (up to 93 m); the root is the cube now and each tile keeps its fitted region and its own geometric error as `TILE_BOUNDING_REGION` / `TILE_GEOMETRIC_ERROR` metadata
  - batched and instanced objects reaching beyond their tile (up to 115 m, they go to the child holding their center): each tile writes the region of its objects as `TILE_BOUNDING_REGION` metadata
  - the point cloud implicit root error matches the octree nodes on average instead of twice the largest child
  - batched ADD with `--minLod` above 0 dropping small objects at the last level, and `availableLevels` counting levels without tiles
  - subtrees use constant availability when no tile or every tile is available
  - `--implicitSubtreeLevels` outside 1–10 and implicit tiling with `--tilesVersion 1.0` are rejected before the conversion
- Fixed quantized nodes keeping a rotation next to their matrix (b3dm 1.0 with `--quantize`); the node transform is now part of the matrix.
- Fixed empty `extensionsUsed`/`extensionsRequired` arrays in the photogrammetry `tileset.json`.
- Fixed the photogrammetry node altitude being scaled as an angle and a degree/radian mix-up when choosing oblique cameras for retexturing.
- Fixed photogrammetry `reMeshTemp` being written under the output path instead of `--temp` (#109).
- Fixed textures and models found only on Windows (#131):
  - texture paths written with `\` or in another case are resolved on Linux
  - temp textures are read back by the name of the copied image
  - a missing texture leaves the model untextured instead of dropping it
  - KML hrefs are resolved case-insensitively against the KML file

## [Dependencies]

- Removed `lwjgl-glfw`; declared Jackson 2.19.0, commons-io 2.19.0 and commons-text 1.13.0.
- libktx is built from KTX-Software v4.3.2 without the Ericsson ETC decoder, whose license is not open source, instead of the LWJGL build. The Windows build links the C++ runtime statically, so `--textureCompression ktx2` also works on JDKs with an older `msvcp140.dll`, which crashed the LWJGL build and turned KTX2 off.
- mago-common and mago-io are licensed under MPL 2.0 like mago-3d-tiler (were Apache 2.0).
- THIRD-PARTY-NOTICES lists the KTX-Software sub-components and the DuckDB/SQLite natives.
