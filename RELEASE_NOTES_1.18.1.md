# mago-3d-tiler v1.18.1

This hotfix fixes **CityGML textures drawn upside down**. CityGML texture coordinates start at the lower left corner of the image, glTF ones at the upper left, and 1.18.0 wrote the CityGML coordinates without turning them, so every textured CityGML surface showed its image flipped vertically.

## [Bug Fixes]

- Fixed CityGML `ParameterizedTexture` images being flipped vertically on every surface.
- Fixed the same flip for 3MF, PLY, X3D, ASE and LightWave/Modo models with textures: like OBJ, FBX, 3DS, DAE and glTF, they are read through Assimp with the texture origin at the lower left.
