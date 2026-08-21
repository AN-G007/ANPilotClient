package anpilot.client.features.module.player

import anpilot.client.api.module.ANModuleCategory
import anpilot.client.bootstrap.ANServiceRegistry
import anpilot.client.features.ai.utils.FireworkUtils
import anpilot.client.features.module.ANBaseModule
import anpilot.client.features.setting.ANSetting
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3

class ANAutoElytra : ANBaseModule(
    name = "AutoElytra",
    description = "自动换上鞘翅并起飞或弹射",
    category = ANModuleCategory.MOVEMENT,
    chineseName = "自动鞘翅"
) {
    private val mode = addSetting(ANSetting("Mode", Mode.Normal))
    private val boost = addSetting(ANSetting("Boost", 2.88, 0.1, 5.0){mode.value== Mode.Boost})

    private var hasUsedFirework = false
    private var jumpDelay = 0
    private var disabledAutoArmour = false
    private var boosted = false
    private var initiated = false
    private var restoreSlot = -1
    private var hadChestItem = false

    override fun onEnable() {
        hasUsedFirework = false
        jumpDelay = 0
        disabledAutoArmour = false
        boosted = false
        initiated = false
        restoreSlot = -1
        hadChestItem = false
    }

    override fun onDisable() {
        restoreAutoArmour()
    }

    override fun onTick() {
        when (mode.value) {
            Mode.Normal -> tickNormal()
            Mode.Boost -> tickBoost()
        }
    }

    private fun tickNormal() {
        val player = mc.player ?: return
        val connection = mc.connection ?: return

        if (!isElytraEquipped()) {
            val elytra = findItemInInventory(Items.ELYTRA)
            if (elytra.found()) {
                move(elytra.slot()).toArmor(2)
                return
            } else {
                disable()
                return
            }
        }

        if (player.isFallFlying) {
            if (!hasUsedFirework) {
                FireworkUtils.useFirework()
                hasUsedFirework = true
            }
            disable()
            return
        }

        if (!player.onGround()) {
            if (jumpDelay <= 0) {
                connection.send(ServerboundPlayerCommandPacket(player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING))
                jumpDelay = 2
            } else {
                jumpDelay--
            }
        } else {
            player.jumpFromGround()
        }
    }

    private fun tickBoost() {
        val player = mc.player ?: return
        val connection = mc.connection ?: return

        val onGround = player.onGround()
        val equipped = isElytraEquipped()

        if (!equipped && !initiated) {
            val elytra = findItemInInventory(Items.ELYTRA)
            if (!elytra.found()) {
                disable("Couldn't find an elytra.")
                return
            }

            pauseAutoArmour()
            val chestStack = player.getItemBySlot(EquipmentSlot.CHEST)
            hadChestItem = !chestStack.isEmpty
            restoreSlot = elytra.slot()
            move(restoreSlot).toArmor(2)
            return
        }

        if (onGround && !initiated && equipped) {
            player.jumpFromGround()
            initiated = true
            return
        }

        if (!onGround && equipped && !boosted) {
            connection.send(
                ServerboundPlayerCommandPacket(
                    player,
                    ServerboundPlayerCommandPacket.Action.START_FALL_FLYING
                )
            )
            val velocity = player.deltaMovement
            player.deltaMovement = Vec3(0.0, velocity.y + boost.value, 0.0)
            connection.send(
                ServerboundMovePlayerPacket.PosRot(
                    player.x,
                    player.y,
                    player.z,
                    player.yRot,
                    -90.0f,
                    false,
                    player.horizontalCollision
                )
            )
            FireworkUtils.useFirework()
            boosted = true
            return
        }

        restoreChestSlot()
        restoreAutoArmour()
        boosted = false
        initiated = false
        disable()
    }

    private fun isElytraEquipped(): Boolean {
        val player = mc.player ?: return false
        return player.getItemBySlot(EquipmentSlot.CHEST).`is`(Items.ELYTRA)
    }

    private fun pauseAutoArmour() {
        val autoArmour = ANServiceRegistry.runtime.moduleManager.get("AutoArmour") as? ANAutoArmour ?: return
        if (autoArmour.enabled) {
            autoArmour.disable()
            disabledAutoArmour = true
        }
    }

    private fun restoreAutoArmour() {
        if (!disabledAutoArmour) return
        val autoArmour = ANServiceRegistry.runtime.moduleManager.get("AutoArmour") as? ANAutoArmour
        autoArmour?.enable()
        disabledAutoArmour = false
    }

    private fun restoreChestSlot() {
        val player = mc.player ?: return
        if (!hadChestItem || restoreSlot == -1) return
        if (!isElytraEquipped()) return
        move(restoreSlot).toArmor(2)
        hadChestItem = false
        restoreSlot = -1
    }

    private fun findItemInInventory(item: Item): SearchInvResult {
        val player = mc.player ?: return SearchInvResult(-1, false)
        for (slot in 35 downTo 0) {
            if (player.inventory.getItem(slot).item == item) return SearchInvResult(if (slot < 9) slot + 36 else slot, true)
        }
        return SearchInvResult(-1, false)
    }

    private fun move(from: Int): MoveAction = MoveAction(from)

    private class SearchInvResult(private val slot: Int, private val found: Boolean) {
        fun slot(): Int = slot
        fun found(): Boolean = found
    }

    private inner class MoveAction(private val from: Int) {
        fun toArmor(armorSlotId: Int) {
            val player = mc.player ?: return
            val gameMode = mc.gameMode ?: return
            val fromId = toMenuSlot(from)
            val toId = InventoryMenu.ARMOR_SLOT_START + (3 - armorSlotId)
            gameMode.handleContainerInput(player.containerMenu.containerId, fromId, 0, ContainerInput.PICKUP, player)
            gameMode.handleContainerInput(player.containerMenu.containerId, toId, 0, ContainerInput.PICKUP, player)
            gameMode.handleContainerInput(player.containerMenu.containerId, fromId, 0, ContainerInput.PICKUP, player)
        }

        private fun toMenuSlot(slot: Int): Int = if (slot < 9) InventoryMenu.USE_ROW_SLOT_START + slot else slot
    }

    private enum class Mode {
        Normal,
        Boost
    }
}
