package anpilot.client.features.module.movement

import anpilot.client.api.module.ANModuleCategory
import anpilot.client.features.module.ANBaseModule
import anpilot.client.features.setting.ANSetting
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.sin

class ANFlight : ANBaseModule(
    name = "Flight",
    description = "提供原版速度飞行和创造飞行",
    category = ANModuleCategory.MOVEMENT,
    chineseName = "飞行"
) {
    private val mode = addSetting(ANSetting("Mode", Mode.Vanilla))
    private val horizontal = addSetting(ANSetting("Horizontal", 1.0, 0.0, 10.0))
    private val vertical = addSetting(ANSetting("Vertical", 0.78, 0.0, 5.0))
    private val antiKick = addSetting(ANSetting("AntiKick", false))

    override fun onDisable() {
        val player = mc.player ?: return
        player.abilities.flying = false
        player.abilities.flyingSpeed = 0.05f
    }

    override fun onTick() {
        val player = mc.player ?: return

        when (mode.value) {
            Mode.Vanilla -> applyVanillaFlight()
            Mode.Creative -> {
                player.abilities.flying = true
                player.abilities.flyingSpeed = (horizontal.value / 10.0).toFloat()
            }
        }

        if (antiKick.value) {
            player.deltaMovement = player.deltaMovement.add(0.0, -0.08, 0.0)
        }
    }

    private fun applyVanillaFlight() {
        val player = mc.player ?: return
        val horizontalMotion = if (isMoving()) movementVector(horizontal.value) else Vec3.ZERO
        var y = 0.0

        if (mc.options.keyJump.isDown) y += vertical.value
        if (mc.options.keyShift.isDown) y -= vertical.value

        player.deltaMovement = Vec3(horizontalMotion.x, y, horizontalMotion.z)
    }

    private fun isMoving(): Boolean {
        return mc.options.keyUp.isDown || mc.options.keyDown.isDown || mc.options.keyLeft.isDown || mc.options.keyRight.isDown
    }

    private fun movementVector(speed: Double): Vec3 {
        val player = mc.player ?: return Vec3.ZERO
        var forward = 0.0
        var strafe = 0.0
        var yaw = player.yRot

        if (mc.options.keyUp.isDown) forward += 1.0
        if (mc.options.keyDown.isDown) forward -= 1.0
        if (mc.options.keyLeft.isDown) strafe += 1.0
        if (mc.options.keyRight.isDown) strafe -= 1.0

        if (forward != 0.0) {
            if (strafe > 0.0) yaw += if (forward > 0.0) -45f else 45f
            if (strafe < 0.0) yaw += if (forward > 0.0) 45f else -45f
            strafe = 0.0
            forward = if (forward > 0.0) 1.0 else -1.0
        }

        val radians = Math.toRadians((yaw + 90f).toDouble())
        val x = forward * speed * cos(radians) + strafe * speed * sin(radians)
        val z = forward * speed * sin(radians) - strafe * speed * cos(radians)
        return Vec3(x, 0.0, z)
    }

    enum class Mode {
        Vanilla,
        Creative
    }
}
