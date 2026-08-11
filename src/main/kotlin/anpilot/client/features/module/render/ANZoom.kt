package anpilot.client.features.module.render

import anpilot.client.api.module.ANModuleCategory
import anpilot.client.features.module.ANBaseModule
import anpilot.client.features.setting.ANSetting
import org.lwjgl.glfw.GLFW
import kotlin.math.max

class ANZoom : ANBaseModule(
    name = "Zoom",
    description = "放大视角",
    category = ANModuleCategory.RENDER,
    chineseName = "视角放大"
) {
    val factor = addSetting(ANSetting("Factor", 4.0f, 1.5f, 12.0f))
    val smooth = addSetting(ANSetting("Smooth", true))
    val smoothSpeed = addSetting(ANSetting("SmoothSpeed", 0.35f, 0.05f, 1.0f) { smooth.value })

    private var currentFactor = 1.0f

    init {
        setBind(GLFW.GLFW_KEY_C, false)
        getBind().hold = true
    }

    override fun onEnable() {
        currentFactor = if (smooth.value) 1.0f else factor.value
    }

    override fun onDisable() {
        currentFactor = 1.0f
    }

    override fun onTick() {
        currentFactor = if (smooth.value) {
            currentFactor + (factor.value - currentFactor) * smoothSpeed.value
        } else {
            factor.value
        }
    }

    fun projectionScale(): Float {
        return if (enabled) max(1.0f, currentFactor) else 1.0f
    }

    fun mouseSensitivityScale(): Float {
        return 1.0f / projectionScale()
    }
}
