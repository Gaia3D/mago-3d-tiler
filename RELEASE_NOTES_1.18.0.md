# mago-3d-tiler v1.18.0

This release makes **photogrammetry tiling multi-threaded and deterministic**, brings **Draco, KTX2 and unlit to i3dm**, and caps the **texture memory of a batched tile** for the web. Placement (CRS offsets, geoid and terrain, KML), CityGML appearances and point cloud shading were fixed across input formats, and every release output is checked with the 3D Tiles validator.

It also includes v1.17.1, which was not released on its own: temp cleanup after a failed run, a disk space check before writing, and fewer point cloud shuffle passes.

## [Feature Additions]

- **Multi-threaded Photogrammetry LODs**  
  Leaf decimation, cutting and every LOD (decimate for LOD 1–2, oblique-camera remesh for LOD 3 and up) run in parallel workers, and the same input gives byte-identical tiles on every run and with any thread count. On the Sangji campus sample (ContextCapture DAE, 478 MB) a conversion takes about 15 minutes instead of 25 and the output is 23% smaller.  
  Usage example:  
  `-pg --multiThreadCount 4`

- **Draco, KTX2 and Unlit for i3dm**  
  The compression and unlit options now apply to instanced models. 3D Tiles 1.1 i3dm share one model buffer across all tiles: Yeouido trees (3,276 contents) went from 4.3 GB to 138 MB.  
  Usage example:  
  `-ot i3dm --meshCompression draco --textureCompression ktx2 --unlit`

- **Texture Budget per Tile**  
  Caps the atlases of one batched tile at size × size texels (default 2048, 16 MB of GPU memory uncompressed); larger tiles shrink their sources to fit.  
  Usage example:  
  `--maxTileTextureSize 2048`

- **CityGML Appearances**  
  `ParameterizedTexture` and `X3DMaterial` colors are applied per surface.

- **Point Cloud Intensity Shading**  
  LAS/LAZ files without RGB are shaded from their intensity instead of one flat gray.

- **Photogrammetry HDR Correction** (experimental)  
  Balances the texture exposure across a photogrammetry data set.  
  Usage example:  
  `-pg --highDynamicRange`

- **arm64 and macOS**  
  The jar bundles natives for linux-arm64, macOS and Apple Silicon, and the Docker image is published for arm64.

## [Feature Improvements]

- **Batched LOD Simplification**  
  Coarser LODs of batched models merge their flat regions; roofs, creases and shading keep their shape.

- **Small Photogrammetry Areas**  
  Data sets smaller than one leaf tile (25 m) are tiled instead of failing.

- **i3dm and Forest LODs**  
  REPLACE tiles show a growing subset of their instances; polygon fill handles millions of trees (4 million in about 1 minute with `-Xmx8g`).

- **KML Reading**  
  Every placemark and model in nested documents and folders is read, with `ExtendedData` as instance attributes.

- **Faster Extruded Buildings**  
  SHP and GeoPackage buildings are written in parallel: 650,000 buildings in 67 s instead of 133 s.

- **FBX Up Axis**  
  FBX files are turned Z-up from their declared `UpAxis`.

## [Behavior Changes]

- Photogrammetry output differs from 1.17: leaves are decimated, LOD 1/2 keep more boundary detail, and all stages follow `--multiThreadCount` (default: half of the CPU cores, at most 3).
- A batched tile holds at most 2048 × 2048 texels by default (was up to 64 MB of GPU memory); `--maxTileTextureSize 4096` keeps the 1.17 limits.
- FBX: drop `-rx 90`; the up axis is applied automatically.
- KML placement follows the KML rules: every placemark is converted, `heading`/`tilt`/`roll` turn batched models and 1.1 instances, and `clampToGround` ignores the altitude.
- Each SHP, GeoJSON or GeoPackage file uses its own CRS unless `--crs` is given.
- Polygon instance fill uses the real area (1.17 made about 1.6× too many instances in Korea) and a jittered grid.
- `--crs` with `--longitude`/`--latitude` is rejected, and a failed worker task fails the run.

## [Bug Fixes]

- Fixed CRS offsets, `--geoid` for i3dm and several geoid files adding up; all formats share one terrain + geoid reference.
- Fixed photogrammetry offsets turning into height, and remesh LODs cracking on flat ground and roofs.
- Fixed results that changed from run to run.
- Fixed 1.1 instances ignoring their heading, and non-glTF instance models lying on their side.
- Fixed points and lines of a model being drawn as long dark triangles.
- Fixed batched textures losing alpha modes and normal, metallic-roughness, occlusion and emissive maps.
- Fixed invalid `EXT_structural_metadata` and Korean property names in 3D Tiles 1.1 metadata.
- Fixed polygon tessellation (courtyards, window grids, near-collinear walls) and GIS vector input (upper-case files, per-file CRS, blank altitudes, invalid polygons).
- Fixed implicit tiles not covering their points and objects.
- Fixed textures and models found only on Windows (`\` and letter case in paths).

## [Dependencies]

- libktx is built from KTX-Software v4.3.2 without the Ericsson ETC decoder (not open source); the Windows build no longer depends on the installed `msvcp140.dll`.
- mago-common and mago-io are licensed under MPL 2.0 like mago-3d-tiler.
