package anpilot.client.features.module.movement

import anpilot.client.api.module.ANModuleCategory
import anpilot.client.features.event.ANEventHandler
import anpilot.client.features.event.impl.PacketEvent
import anpilot.client.features.module.ANBaseModule
import anpilot.client.features.setting.ANSetting
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket
import net.minecraft.network.protocol.game.ServerboundPaddleBoatPacket
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.sin

class ANBoatFly : ANBaseModule(
    name = "BoatFly",
    description = "控制船进行Packet飞行",
    category = ANModuleCategory.MOVEMENT,
    chineseName = "船飞"
) {
    private val speed = addSetting(ANSetting("Speed", 2.0, 0.0, 25.0))
    private val ySpeed = addSetting(ANSetting("YSpeed", 1.0, 0.0, 10.0))
    private val antiSetback = addSetting(ANSetting("AntiSetback", true))

    private val allowedVehiclePackets = ArrayDeque<ServerboundMoveVehiclePacket>()
    private var returnGravity = false

    override fun onEnable() {
        allowedVehiclePackets.clear()
        returnGravity = false
    }

    override fun onDisable() {
        val player = mc.player ?: return
        allowedVehiclePackets.clear()
        returnGravity = false
        player.noPhysics = false
        player.setNoGravity(false)
        player.controlledVehicle?.let {
            it.noPhysics = false
            it.setNoGravity(false)
        }
    }

    override fun onTick() {
        val player = mc.player ?: return
        val vehicle = player.controlledVehicle

        if (vehicle == null) {
            return
        }

        if (shouldStop(vehicle)) {
            returnGravity = true
            return
        }

        returnGravity = false
        vehicle.yRot = player.yRot

        vehicle.setNoGravity(true)
        player.setNoGravity(true)

        val horizontal = if (isMoving()) movementVector(speed.value) else Vec3.ZERO
        var nextY = vehicle.y

        if (mc.options.keyJump.isDown) {
            nextY += ySpeed.value
        } else if (mc.options.keyShift.isDown) {
            nextY -= ySpeed.value
        }

        val nextPosition = Vec3(vehicle.x + horizontal.x, nextY, vehicle.z + horizontal.z)
        if (shouldStop(nextPosition)) {
            returnGravity = true
            return
        }

        vehicle.setPos(nextPosition)
        sendVehiclePacket(vehicle)
    }

    @ANEventHandler
    fun onPacketReceive(event: PacketEvent.Receive) {
        val player = mc.player ?: return
        val packet = event.packet

        if (packet is ClientboundDisconnectPacket) {
            disable()
            return
        }

        if (player.controlledVehicle == null || returnGravity || !antiSetback.value) return

        if (packet is ClientboundMoveVehiclePacket ||
            packet is ClientboundPlayerPositionPacket ||
            packet is ClientboundEntityPositionSyncPacket ||
            packet is ClientboundSetPassengersPacket
        ) {
            event.cancel()
        }
    }

    @ANEventHandler
    fun onPacketSend(event: PacketEvent.Send) {
        val player = mc.player ?: return
        val packet = event.packet

        if (player.vehicle != null) {
            if (packet is ServerboundPlayerInputPacket) {
                event.cancel()
                return
            }

            if (packet is ServerboundPaddleBoatPacket) {
                event.cancel()
                return
            }
        }

        if (returnGravity && packet is ServerboundMoveVehiclePacket) {
            event.cancel()
            return
        }

        if (packet is ServerboundMoveVehiclePacket) {
            if (!allowedVehiclePackets.remove(packet)) {
                event.cancel()
            }
        }
    }

    private fun sendVehiclePacket(vehicle: Entity) {
        val packet = ServerboundMoveVehiclePacket.fromEntity(vehicle)
        allowedVehiclePackets.addLast(packet)
        mc.connection?.send(packet)
    }

    private fun shouldStop(entity: Entity): Boolean = shouldStop(entity.position())

    private fun shouldStop(position: Vec3): Boolean {
        val level = mc.level ?: return true
        return !level.isLoaded(BlockPos.containing(position))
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

}
