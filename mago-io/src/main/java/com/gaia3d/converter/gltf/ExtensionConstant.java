package com.gaia3d.converter.gltf;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ExtensionConstant {
    // EXT_structural_metadata
    STRUCTURAL_METADATA("EXT_structural_metadata"),
    // EXT_mesh_features
    MESH_FEATURES("EXT_mesh_features"),
    // EXT_instance_features
    INSTANCE_FEATURES("EXT_instance_features"),
    // EXT_mesh_gpu_instancing
    MESH_GPU_INSTANCING("EXT_mesh_gpu_instancing"),
    // KHR_mesh_quantization
    MESH_QUANTIZATION("KHR_mesh_quantization"),
    // KHR_materials_unlit
    MATERIAL_UNLIT("KHR_materials_unlit"),
    // KHR_texture_basisu
    TEXTURE_BASISU("KHR_texture_basisu");

    private final String extensionName;
}
