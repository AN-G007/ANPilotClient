package anpilot.client.features.module.combat

import anpilot.client.api.module.ANModuleCategory
import anpilot.client.features.event.ANEventHandler
import anpilot.client.features.event.ANEventPriority
import anpilot.client.features.event.impl.EventPreSync
import anpilot.client.features.event.impl.PacketEvent
import anpilot.client.features.manager.ANFriendManager
import anpilot.client.features.manager.inventory.Inventory
import anpilot.client.features.manager.rotation.RotationUtil
import anpilot.client.features.module.ANBaseModule
import anpilot.client.features.setting.ANSetting
import anpilot.client.minecraft.ANMinecraftRegistries
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.ceil

class ANPearlBlocker : ANBaseModule(
    name = "PearlBlocker",
    description = "预测末影珍珠轨迹并放置黑曜石阻挡",
    category = ANModuleCategory.COMBAT,
    chineseName = "珍珠拦截"
) {
    private val range = addSetting(ANSetting("Range", 4.0f, 1.0f, 6.0f))
    private val placeDistance = addSetting(ANSetting("PlaceRange", 1.5f, 1.0f, 6.0f))
    private val blocksPerTick = addSetting(ANSetting("PlaceBlocks", 1, 1, 4))

    private val extrapolateTicks = addSetting(ANSetting("Predict", 20, 0, 100))
    private val rotate = addSetting(ANSetting("Rotate", RotateMode.SILENT))
    private val autoSwap = addSetting(ANSetting("AutoSwap", true))
    private val silentSwap = addSetting(ANSetting("SilentSwap", false) { autoSwap.value })
    private val swapBack = addSetting(ANSetting("SwapBack", true) { autoSwap.value && !silentSwap.value })
    private val ignoreSelf = addSetting(ANSetting("IgnoreSelf", true))
    private val ignoreFriends = addSetting(ANSetting("IgnoreFriends", true))

    private val thrownPearls = linkedSetOf<Int>()
    private val ignoredPearls = linkedSetOf<Int>()
    private var plannedPlacements = emptyList<PlacementData>()

    override fun onDisable() {
        thrownPearls.clear()
        ignoredPearls.clear()
        plannedPlacements = emptyList()
        Inventory.endSwap()
        Inventory.swapBack()
    }

    override fun onTick() {
        val level = mc.level ?: return clearPlan()
        val player = mc.player ?: return clearPlan()

        thrownPearls += level.entitiesForRendering()
            .asSequence()
            .filter { it.type == ANMinecraftRegistries.ENDER_PEARL }
            .filterNot { it.id in ignoredPearls || shouldIgnorePearl(it) }
            .map { it.id }
            .toSet()

        val placements = linkedSetOf<BlockPos>()
        val iterator = thrownPearls.iterator()
        while (iterator.hasNext()) {
            val pearl = level.getEntity(iterator.next())
            if (pearl == null || pearl.isRemoved || pearl.horizontalCollision || pearl.type != ANMinecraftRegistries.ENDER_PEARL) {
                iterator.remove()
                continue
            }
            if (pearl.id in ignoredPearls || shouldIgnorePearl(pearl)) {
                ignoredPearls += pearl.id
                iterator.remove()
                continue
            }

            val trajectory = pearlTrajectory(pearl).asReversed()
            for (vec in trajectory) {
                if (player.distanceToSqr(vec) > range.value * range.value) continue
                val position = bestPlacementNear(vec) ?: continue
                placements += position
                break
            }
        }

        plannedPlacements = placements
            .asSequence()
            .filter { canPlaceAt(it) }
            .mapNotNull { pos -> supportHitResult(pos)?.let { PlacementData(pos, it) } }
            .sortedBy { player.distanceToSqr(Vec3.atCenterOf(it.pos)) }
            .toList()
    }

    @ANEventHandler(priority = ANEventPriority.HIGH)
    fun onPreSync(event: EventPreSync) {
        val placements = plannedPlacements
        if (placements.isEmpty()) return

        val slot = findObsidianSlot()
        if (slot == Inventory.INVALID_SLOT) return

        val limited = placements.take(blocksPerTick.value)
        rotateTo(event, limited.first().hit.location)
        placeAll(slot, limited)
    }

    @ANEventHandler
    fun onPacketReceive(event: PacketEvent.Receive) {
        val packet = event.packet
        if (packet is ClientboundAddEntityPacket && packet.type == ANMinecraftRegistries.ENDER_PEARL) {
            if (shouldIgnorePearlPacket(packet)) {
                ignoredPearls += packet.id
                thrownPearls.remove(packet.id)
            } else {
                thrownPearls += packet.id
            }
        }
    }

    private fun shouldIgnorePearlPacket(packet: ClientboundAddEntityPacket): Boolean {
        val owner = mc.level?.getEntity(packet.data) ?: return false
        return shouldIgnoreOwner(owner)
    }

    private fun shouldIgnorePearl(pearl: Entity): Boolean {
        val owner = (pearl as? Projectile)?.owner ?: return false
        return shouldIgnoreOwner(owner)
    }

    private fun shouldIgnoreOwner(owner: Entity): Boolean {
        val player = mc.player
        if (ignoreSelf.value && owner === player) return true
        return ignoreFriends.value && owner is Player && ANFriendManager.isFriend(owner.name.string)
    }

    private fun pearlTrajectory(pearl: Entity): List<Vec3> {
        val points = ArrayList<Vec3>()
        var position = pearl.position()
        var motion = pearl.deltaMovement
        val ticks = extrapolateTicks.value * 2

        repeat(ticks) {
            position = position.add(motion)
            points += position
            motion = motion.scale(0.99).add(0.0, -0.03, 0.0)
        }

        return points
    }

    private fun bestPlacementNear(vec: Vec3): BlockPos? {
        val center = BlockPos.containing(vec)
        val maxOffset = ceil(placeDistance.value).toInt().coerceAtLeast(0)
        var bestPos: BlockPos? = null
        var bestDistance = Double.MAX_VALUE

        for (x in -maxOffset..maxOffset) {
            for (y in -maxOffset..maxOffset) {
                for (z in -maxOffset..maxOffset) {
                    val pos = center.offset(x, y, z)
                    val distance = Vec3.atCenterOf(pos).distanceToSqr(vec)
                    if (distance > placeDistance.value * placeDistance.value || distance >= bestDistance) continue
                    if (!canPlaceAt(pos)) continue
                    bestPos = pos
                    bestDistance = distance
                }
            }
        }

        return bestPos
    }

    private fun canPlaceAt(pos: BlockPos): Boolean {
        val level = mc.level ?: return false
        if (!level.isInWorldBounds(pos)) return false
        val player = mc.player ?: return false
        if (player.eyePosition.distanceToSqr(Vec3.atCenterOf(pos)) > range.value * range.value) return false
        if (!level.getBlockState(pos).canBeReplaced()) return false
        if (hasEntityBlocking(AABB(pos))) return false
        return supportHitResult(pos) != null
    }

    private fun supportHitResult(pos: BlockPos): BlockHitResult? {
        val level = mc.level ?: return null
        for (direction in Direction.entries) {
            val neighbor = pos.relative(direction.opposite)
            val state = level.getBlockState(neighbor)
            if (!canClick(state)) continue
            return BlockHitResult(Vec3.atCenterOf(neighbor), direction, neighbor, false)
        }
        return null
    }

    private fun canClick(state: BlockState): Boolean {
        return !state.isAir && !state.canBeReplaced()
    }

    private fun hasEntityBlocking(box: AABB): Boolean {
        val level = mc.level ?: return false
        val player = mc.player ?: return false
        return level.getEntities(player, box) { entity ->
            !entity.isRemoved &&
                    entity.type != ANMinecraftRegistries.EXPERIENCE_ORB &&
                    entity.type != ANMinecraftRegistries.ENDER_PEARL
        }.isNotEmpty()
    }

    private fun placeAll(slot: Int, placements: List<PlacementData>): Boolean {
        val player = mc.player ?: return false
        val swapped = when {
            slot == player.inventory.selectedSlot -> true
            silentSwap.value -> Inventory.startSwap(slot)
            autoSwap.value -> Inventory.swap(slot, swapBack.value)
            else -> false
        }
        if (!swapped) return false

        var placed = false
        try {
            for (placement in placements) {
                interact(placement.hit)
                placed = true
            }
        } finally {
            if (slot != player.inventory.selectedSlot) {
                if (silentSwap.value) {
                    Inventory.endSwap()
                } else if (autoSwap.value && swapBack.value) {
                    Inventory.swapBack()
                }
            }
        }
        return placed
    }

    private fun interact(hit: BlockHitResult) {
        val player = mc.player ?: return
        val gameMode = mc.gameMode ?: return
        gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit)
        player.swing(InteractionHand.MAIN_HAND)
    }

    private fun rotateTo(event: EventPreSync, vec: Vec3) {
        val player = mc.player ?: return
        val mode = rotate.value
        if (mode == RotateMode.OFF) return

        val rotations = RotationUtil.getRotationsTo(player.eyePosition, vec)
        val oldYaw = player.yRot
        val oldPitch = player.xRot

        when (mode) {
            RotateMode.NORMAL -> {
                player.yRot = rotations[0]
                player.xRot = rotations[1]
                player.yHeadRot = rotations[0]
            }

            RotateMode.SILENT -> {
                player.yRot = rotations[0]
                player.xRot = rotations[1]
                player.yHeadRot = rotations[0]

                val previousPostAction = event.postAction
                event.postAction = Runnable {
                    previousPostAction?.run()
                    player.yRot = oldYaw
                    player.xRot = oldPitch
                    player.yHeadRot = oldYaw
                }
            }

            RotateMode.OFF -> Unit
        }
    }

    private fun findObsidianSlot(): Int {
        val player = mc.player ?: return Inventory.INVALID_SLOT
        for (slot in 0 until Inventory.HOTBAR_SIZE) {
            val stack = player.inventory.getItem(slot)
            if (stack.`is`(Items.OBSIDIAN) || stack.item is BlockItem && (stack.item as BlockItem).block == Blocks.OBSIDIAN) {
                return slot
            }
        }
        return Inventory.INVALID_SLOT
    }

    private fun clearPlan() {
        plannedPlacements = emptyList()
        thrownPearls.clear()
        ignoredPearls.clear()
    }

    enum class RotateMode {
        OFF,
        NORMAL,
        SILENT
    }

    private data class PlacementData(val pos: BlockPos, val hit: BlockHitResult)
}
