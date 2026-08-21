package anpilot.client.renderer.render.pipeline

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.vertex.VertexFormat

object ANVertexFormats {
    val ROUNDED_RECTANGLE: VertexFormat = builder()
        .addPosition()
        .addUV0()
        .addUV1()
        .addUV2()
        .addColor()
        .build()

    val ROUNDED_BORDER_RECTANGLE: VertexFormat = builder()
        .addPosition()
        .addUV0()
        .addUV1()
        .addUV2()
        .addColor()
        .build()

    val FONT_TEXT: VertexFormat = builder()
        .addPosition()
        .addUV0()
        .addColor()
        .build()

    val DECOR_IMAGE: VertexFormat = builder()
        .addPosition()
        .addUV0()
        .addColor()
        .build()

    val ROUNDED_IMAGE_RECTANGLE: VertexFormat = builder()
        .addPosition()
        .addUV0()
        .addUV1()
        .addUV2()
        .addColor()
        .build()

    val GRADIENT_RECTANGLE: VertexFormat = builder()
        .addPosition()
        .addColor()
        .build()

    val ROUNDED_GRADIENT_RECTANGLE: VertexFormat = builder()
        .addPosition()
        .addUV0()
        .addUV1()
        .addColor()
        .build()

    val BLUR: VertexFormat = builder()
        .addPosition()
        .addUV0()
        .addUV1()
        .addUV2()
        .addColor()
        .build()

    private fun VertexFormat.Builder.addPosition() = addAttribute("Position", GpuFormat.RGB32_FLOAT)

    private fun VertexFormat.Builder.addUV0() = addAttribute("UV0", GpuFormat.RG32_FLOAT)

    private fun VertexFormat.Builder.addUV1() = addAttribute("UV1", GpuFormat.RG16_SINT)

    private fun VertexFormat.Builder.addUV2() = addAttribute("UV2", GpuFormat.RG16_SINT)

    private fun VertexFormat.Builder.addColor() = addAttribute("Color", GpuFormat.RGBA8_UNORM)

    private fun builder(): VertexFormat.Builder = VertexFormat.builder(0)
}
