# Third-Party Notices

mago-3d-tiler is licensed under the [Mozilla Public License 2.0](LICENSE).
Binary distributions of mago-3d-tiler (the executable JAR and the `gaia3d/mago-3d-tiler` Docker image)
include third-party components that are distributed under their own license terms, summarized below.

## Complete dependency list

The complete, per-dependency list of Java libraries, including every license text and NOTICE file
embedded in those libraries, is generated at build time and shipped inside the executable JAR:

- `META-INF/third-party/THIRD-PARTY-LICENSES.txt` : full text report
- `META-INF/third-party/index.html` : report grouped by license
- `META-INF/third-party/<artifact>.jar/` : LICENSE and NOTICE files embedded in each library
- `META-INF/third-party/lwjgl/` : license texts of the LWJGL native libraries
- `META-INF/mago-3d-tiler/` : the mago-3d-tiler license and this notice file

To regenerate the report from source:

```shell
./gradlew :mago-tiler:generateLicenseReport
# output: mago-tiler/build/reports/dependency-license/
```

## License summary

| License | Main components |
|---|---|
| Apache License 2.0 | Apache Log4j, Apache Commons, Jackson, Woodstox, Guava, citygml4j, xml-objects (gml-objects, xal-objects, classindex), Proj4J, Eclipse ImageN, EJML, ehcache, SQLite JDBC, Kotlin stdlib, aircompressor, Disruptor, FastInfoset, json-simple, xml-commons-resolver, Jakarta Inject, API Guardian, annotations (JSR-305, Error Prone, J2ObjC, JetBrains), KTX-Software, Basis Universal, astc-encoder, Draco |
| BSD 2/3-Clause | LWJGL, Assimp, Zstandard, jai-imageio-core, HSQLDB, ANTLR, Janino, Units of Measurement (indriya, si-units), stax2-api, PicoContainer, BigInt (Huldra) |
| MIT | JOML, JglTF, SLF4J, Openize.Drako (Java port of Google Draco), DuckDB JDBC and its native library, GeographicLib-Java, Checker Framework, stb, libffi, liburing |
| GNU LGPL 2.1 | GeoTools, ImageIO-Ext, laszip4j, jgridshift |
| Eclipse Public License 1.0 / 2.0 | Eclipse EMF, Eclipse XSD, JTS Topology Suite (EPL 2.0 / EDL 1.0), Jakarta Annotations |
| CDDL 1.1 (elected from CDDL / GPL-2.0 with Classpath Exception) | JAXB API/Runtime, javax.activation, istack-commons, stax-ex |
| Eclipse Distribution License 1.0 | relaxng-datatype, XSOM |
| JDOM License (Apache-style) | JDOM 2 |
| Go License (BSD-3-Clause) | RE2/J |
| Public Domain | SQLite (native library in SQLite JDBC) |
| EPSG Dataset Terms of Use | EPSG Geodetic Parameter Dataset (bundled in gt-epsg-hsql, proj4j-epsg) |

Where a component is offered under a choice of licenses (for example CDDL or GPL-2.0 with Classpath Exception),
mago-3d-tiler distributes it under the non-GPL option.

## Native libraries (LWJGL)

The LWJGL artifacts contain native binaries that do not ship license files in their Maven artifacts.
Their license texts are included in [`licenses/lwjgl/`](licenses/lwjgl) and in the executable JAR
under `META-INF/third-party/lwjgl/`.

| Component | License | License file |
|---|---|---|
| LWJGL 3 — Copyright (c) 2012-present Lightweight Java Game Library | BSD 3-Clause | `LICENSE.md` |
| Open Asset Import Library (assimp) — Copyright (c) 2006-2016, assimp team | BSD 3-Clause | `assimp_license.txt` |
| Draco (bundled with the assimp natives) — Copyright Google LLC | Apache License 2.0 | `draco_license.txt` |
| KTX-Software — Copyright (c) The Khronos Group Inc., including Basis Universal (Binomial LLC, Apache License 2.0), astc-encoder (Arm Limited, Apache License 2.0) and Zstandard (Meta Platforms, Inc., BSD 3-Clause) | Apache License 2.0 | `ktx_license.txt` |
| ETC texture decoder (`etcdec.cxx`, compiled into libktx v4.3.2 on every platform; only used by `ktxTexture_GLUpload`, which mago-3d-tiler does not call) — Copyright Telefonaktiebolaget LM Ericsson | Ericsson Texture Compression Codec Software License Agreement (not open source: use limited to compression/decompression under the OpenGL, OpenGL ES and WebGL specifications, binary redistribution permitted, not for mission-critical systems) | `etcdec_license.txt` |
| OpenGL registry — Copyright (c) The Khronos Group Inc. | MIT-style | `khronos_license.txt` |
| stb — Sean Barrett | MIT or Public Domain | `stb_license.txt` |
| libffi — Copyright (c) Anthony Green, Red Hat, Inc. and others | MIT | `libffi_license.txt` |
| liburing — Copyright 2020 Jens Axboe | MIT | `liburing_license.txt` |

## Native libraries in Java dependencies

These native binaries are packaged inside Java dependencies of the GeoTools readers, and their license files
are shipped with the corresponding artifact under `META-INF/third-party/<artifact>.jar/`.

| Component | Packaged in | License |
|---|---|---|
| DuckDB — Copyright (c) Stichting DuckDB Foundation | `org.duckdb:duckdb_jdbc` (GeoParquet reader) | MIT |
| SQLite | `org.xerial:sqlite-jdbc` (GeoPackage reader) | Public Domain |

## Bundled data

- **EPSG Geodetic Parameter Dataset** — Copyright © International Association of Oil & Gas Producers (IOGP).
  Used under the EPSG Dataset Terms of Use (<https://epsg.org/terms-of-use.html>).
- **Geoid models** (`mago-tiler/src/main/resources/geoid/`) — derived from the Earth Gravitational Models
  EGM84, EGM96 and EGM2008 published by the U.S. National Geospatial-Intelligence Agency (NGA).

## Source code availability

The source code of the components licensed under the LGPL, EPL and CDDL is available from their project
sites and as `-sources.jar` artifacts in Maven Central (<https://repo1.maven.org/maven2/>) and the OSGeo
repository (<https://repo.osgeo.org/repository/release/>), under the same coordinates and versions listed
in `META-INF/third-party/THIRD-PARTY-LICENSES.txt`.
For questions regarding third-party components, contact Gaia3d, Inc. at <sales@gaia3d.com>.
