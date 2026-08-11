package anpilot.client.features.module.misc

import anpilot.client.api.module.ANModuleCategory
import anpilot.client.bootstrap.ANServiceRegistry
import anpilot.client.features.ai.utils.BaritoneHelper
import anpilot.client.features.manager.rotation.Rotation
import anpilot.client.features.manager.rotation.RotationUtil
import anpilot.client.features.module.ANBaseModule
import anpilot.client.features.module.ANWorldRenderModule
import anpilot.client.features.setting.ANSetting
import anpilot.client.features.setting.impl.DisplayNamedEnum
import anpilot.client.features.setting.impl.ItemSelectSetting
import anpilot.client.renderer.ANColor
import anpilot.client.renderer.render.ANRender3DEngine
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.npc.villager.Villager
import net.minecraft.world.entity.npc.villager.VillagerProfession
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.inventory.MerchantMenu
import net.minecraft.world.inventory.ShulkerBoxMenu
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.trading.MerchantOffer
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.ShulkerBoxBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.ChestType
import net.minecraft.world.level.entity.EntityTypeTest
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.resources.ResourceKey
import java.util.UUID

class ANAutoTrader : ANBaseModule(
    name = "AutoTrader",
    description = "自动与指定职业村民交易，可使用Baritone逐个寻路并从绑定箱子补货",
    category = ANModuleCategory.MISC,
    chineseName = "自动村民交易"
), ANWorldRenderModule {
    enum class TradeMode {
        BUY,
        SELL,
        BOTH
    }

    enum class TargetProfession(
        val key: ResourceKey<VillagerProfession>,
        override val displayName: String
    ) : DisplayNamedEnum {
        ARMORER(VillagerProfession.ARMORER, "盔甲匠"),
        BUTCHER(VillagerProfession.BUTCHER, "屠夫"),
        CARTOGRAPHER(VillagerProfession.CARTOGRAPHER, "制图师"),
        CLERIC(VillagerProfession.CLERIC, "牧师"),
        FARMER(VillagerProfession.FARMER, "农民"),
        FISHERMAN(VillagerProfession.FISHERMAN, "渔夫"),
        FLETCHER(VillagerProfession.FLETCHER, "制箭师"),
        LEATHERWORKER(VillagerProfession.LEATHERWORKER, "皮匠"),
        LIBRARIAN(VillagerProfession.LIBRARIAN, "图书管理员"),
        MASON(VillagerProfession.MASON, "石匠"),
        SHEPHERD(VillagerProfession.SHEPHERD, "牧羊人"),
        TOOLSMITH(VillagerProfession.TOOLSMITH, "工具匠"),
        WEAPONSMITH(VillagerProfession.WEAPONSMITH, "武器匠")
    }

    val mode = addSetting(ANSetting("Mode", TradeMode.SELL))
    val profession = addSetting(ANSetting("Profession", TargetProfession.LIBRARIAN))
    val buyItem = addSetting(ANSetting("BuyItem", ItemSelectSetting(listOf(""))) { isBuyMode() })
    val sellItem = addSetting(ANSetting("SellItem", ItemSelectSetting(listOf(""))) { isSellMode() })
    val useBaritone = addSetting(ANSetting("Baritone", false))

    private val villagerTargets = ArrayList<VillagerTarget>()
    private val completedVillagers = HashSet<UUID>()
    private val storageChests = ArrayList<ChestBinding>()
    private var targetIndex = 0
    private var stage = Stage.IDLE
    private var cooldown = 0
    private var interactCooldown = 0
    private var storageChestIndex = 0
    private var interactedStorage = false
    private var baritoneStarted = false
    private var lastTradeResult = TradeResult.NO_MATCH

    override fun onEnable() {
        resetRuntime()
        if (useBaritone.value) {
            BaritoneHelper.configure()
           // sendClientMessage("等待手动打开一次村民交易界面以开始自动交易")
        }
    }

    override fun onDisable() {
        resetRuntime()
        BaritoneHelper.cancel()
        BaritoneHelper.restore()
        ANServiceRegistry.runtime.rotationManager.resetSilentRotation()
        mc.options.keyUse.isDown = false
    }

    override fun onMousePressed(button: Int) {
        if (!enabled || !useBaritone.value || button != MIDDLE_MOUSE_BUTTON) return
        val hit = mc.hitResult as? BlockHitResult ?: return
        if (hit.type != HitResult.Type.BLOCK) return
        val state = mc.level?.getBlockState(hit.blockPos) ?: return
        if (!isStorageBlock(state)) return
        bindChest(hit.blockPos, state)
    }

    override fun onTick() {
        if (fullNullCheck()) return
        if (cooldown > 0) {
            cooldown--
            return
        }
        if (interactCooldown > 0) interactCooldown--

        val menu = mc.player?.containerMenu
        if (menu is MerchantMenu) {
            if (useBaritone.value && !baritoneStarted) {
                startBaritoneTrading()
                mc.player?.closeContainer()
                return
            }
            handleMerchantMenu(menu)
            return
        }

        if (!useBaritone.value) return

        when (stage) {
            Stage.IDLE -> Unit
            Stage.WALK_TO_VILLAGER -> tickWalkToVillager()
            Stage.OPEN_VILLAGER -> tickOpenVillager()
            Stage.WALK_TO_STORAGE -> tickWalkToStorage()
            Stage.OPEN_STORAGE -> tickOpenStorage()
            Stage.TAKE_STORAGE -> tickTakeStorage(currentStorageMenu())
        }
    }

    override fun renderWorld(context: LevelRenderContext) {
        if (!useBaritone.value) return
        val villagerLine = ANColor(255, 180, 80, 255)
        val villagerFill = ANColor(255, 180, 80, 45)
        val chestLine = ANColor(80, 180, 255, 255)
        val chestFill = ANColor(80, 180, 255, 45)

        villagerTargets.forEachIndexed { index, target ->
            val line = if (index == targetIndex) ANColor(255, 90, 160, 255) else villagerLine
            ANRender3DEngine.box(context, AABB(target.pos), line, villagerFill)
        }
        storageChests.forEach { chest ->
            ANRender3DEngine.box(context, AABB(chest.pos), chestLine, chestFill)
            chest.secondary?.let { ANRender3DEngine.box(context, AABB(it), chestLine, chestFill) }
        }
    }

    private fun handleMerchantMenu(menu: MerchantMenu) {
        when (trade(menu)) {
            TradeResult.TRADED -> {
                lastTradeResult = TradeResult.TRADED
                cooldown = TRADE_COOLDOWN_TICKS
            }
            TradeResult.NEED_ITEMS -> {
                lastTradeResult = TradeResult.NEED_ITEMS
                if (!useBaritone.value) return
                if (!canRestockSellItems()) {
                    mc.player?.closeContainer()
                    markCurrentVillagerDone()
                    stage = if (targetIndex >= villagerTargets.size) Stage.IDLE else Stage.WALK_TO_VILLAGER
                    if (stage == Stage.IDLE) disable("缺少交易材料，且没有可补货的卖出物品")
                    return
                }
                mc.player?.closeContainer()
                removeEmptyStorageChests()
                if (storageChests.isEmpty()) {
                    disable("没有绑定物资箱，无法补充 ${selectedSellItemsText()}")
                    return
                }
                storageChestIndex = nearestChestIndex()
                interactedStorage = false
                stage = Stage.WALK_TO_STORAGE
            }
            TradeResult.NO_MATCH -> {
                lastTradeResult = TradeResult.NO_MATCH
                if (!useBaritone.value) return
                mc.player?.closeContainer()
                markCurrentVillagerDone()
                stage = if (targetIndex >= villagerTargets.size) Stage.IDLE else Stage.WALK_TO_VILLAGER
                if (stage == Stage.IDLE) disable("全部目标村民交易完成")
            }
        }
    }

    private fun trade(menu: MerchantMenu): TradeResult {
        val player = mc.player ?: return TradeResult.NO_MATCH
        var needsItems = false
        for ((index, offer) in menu.offers.withIndex()) {
            val result = classifyOffer(offer)
            if (result == TradeResult.NO_MATCH) continue
            if (result == TradeResult.NEED_ITEMS) {
                needsItems = true
                continue
            }

            menu.setSelectionHint(index)
            menu.tryMoveItems(index)
            mc.connection?.send(ServerboundSelectTradePacket(index))
            mc.gameMode?.handleContainerInput(menu.containerId, RESULT_SLOT, 0, ContainerInput.QUICK_MOVE, player)
            return TradeResult.TRADED
        }
        return if (needsItems) TradeResult.NEED_ITEMS else TradeResult.NO_MATCH
    }

    private fun classifyOffer(offer: MerchantOffer): TradeResult {
        if (offer.isOutOfStock) return TradeResult.NO_MATCH

        val canBuy = isBuyMode() && matchesSelectedItem(offer.result, buyItem.value)
        val canSell = isSellMode() && matchesSelectedItem(offer.costA, sellItem.value)
        if (!canBuy && !canSell) return TradeResult.NO_MATCH

        if (!hasCostItems(offer)) return TradeResult.NEED_ITEMS
        return TradeResult.TRADED
    }

    private fun hasCostItems(offer: MerchantOffer): Boolean {
        val costA = offer.costA
        val costB = offer.costB
        if (!hasItemCount(costA.item, costA.count)) return false
        if (!costB.isEmpty && !hasItemCount(costB.item, costB.count)) return false
        return true
    }

    private fun tickWalkToVillager() {
        val player = mc.player ?: return
        val target = currentTarget() ?: return disable("全部目标村民交易完成")
        if (player.distanceToSqr(Vec3.atCenterOf(target.pos)) > 3.5 * 3.5) {
            BaritoneHelper.pathNear(target.pos, 2)
            return
        }
        BaritoneHelper.cancel()
        stage = Stage.OPEN_VILLAGER
    }

    private fun tickOpenVillager() {
        val villager = currentLiveVillager() ?: run {
            markCurrentVillagerDone()
            stage = if (targetIndex >= villagerTargets.size) Stage.IDLE else Stage.WALK_TO_VILLAGER
            if (stage == Stage.IDLE) disable("全部目标村民交易完成")
            return
        }
        if (interactCooldown > 0) return

        val player = mc.player ?: return
        val rotations = RotationUtil.getRotationsTo(player.eyePosition, villager.eyePosition)
        ANServiceRegistry.runtime.rotationManager.setSilentRotation(Rotation(rotations[0], rotations[1]))
        mc.gameMode?.interact(player, villager, EntityHitResult(villager), InteractionHand.MAIN_HAND)
        player.swing(InteractionHand.MAIN_HAND)
        interactCooldown = INTERACT_COOLDOWN_TICKS
    }

    private fun tickWalkToStorage() {
        val player = mc.player ?: return
        val chest = storageChests.getOrNull(storageChestIndex) ?: run {
            stage = Stage.WALK_TO_VILLAGER
            return
        }
        if (player.distanceToSqr(Vec3.atCenterOf(chest.pos)) > STORAGE_REACH_DISTANCE * STORAGE_REACH_DISTANCE) {
            BaritoneHelper.pathNear(chest.pos, 1)
            return
        }
        BaritoneHelper.cancel()
        interactedStorage = false
        stage = Stage.OPEN_STORAGE
    }

    private fun tickOpenStorage() {
        if (currentStorageMenu() != null) {
            stage = Stage.TAKE_STORAGE
            return
        }
        if (interactedStorage) return
        val chest = storageChests.getOrNull(storageChestIndex) ?: return
        openChest(chest.pos)
        interactedStorage = true
        cooldown = CHEST_OPEN_COOLDOWN_TICKS
    }

    private fun tickTakeStorage(menu: AbstractContainerMenu?) {
        val storageMenu = menu ?: currentStorageMenu() ?: run {
            stage = Stage.OPEN_STORAGE
            interactedStorage = false
            return
        }
        if (!takeSellItems(storageMenu)) {
            val chest = storageChests.getOrNull(storageChestIndex)
            val currentChestHasItems = storageHasSellItem(storageMenu)
            mc.player?.closeContainer()
            if (!currentChestHasItems && chest != null) {
                storageChests.removeAt(storageChestIndex)
                if (storageChestIndex >= storageChests.size) storageChestIndex = storageChests.lastIndex.coerceAtLeast(0)
            }
            if (inventoryCannotAcceptSelectedSellItems()) {
                if (hasSellItemsForAnyTrade()) {
                    stage = Stage.WALK_TO_VILLAGER
                } else {
                    disable("背包没有空间补充 ${selectedSellItemsText()}")
                }
                return
            }
            if (storageChestIndex >= storageChests.size) {
                disable("所有绑定物资箱都没有足够的 ${selectedSellItemsText()}")
            } else {
                interactedStorage = false
                stage = Stage.WALK_TO_STORAGE
            }
        }
    }

    private fun startBaritoneTrading() {
        baritoneStarted = true
        scanVillagers()
        if (villagerTargets.isEmpty()) {
            disable("没有找到职业为 ${profession.value} 的村民")
            return
        }
        stage = Stage.WALK_TO_VILLAGER
        sendClientMessage("已扫描到 ${villagerTargets.size} 个 ${profession.value} 村民，开始自动交易")
    }

    private fun scanVillagers() {
        val player = mc.player ?: return
        val level = mc.level ?: return
        villagerTargets.clear()
        level.entitiesForRendering()
            .asSequence()
            .filterIsInstance<Villager>()
            .filter { it.villagerData.profession().`is`(profession.value.key) }
            .sortedBy { player.distanceToSqr(it) }
            .forEach { villager ->
                villagerTargets += VillagerTarget(villager.uuid, villager.blockPosition())
            }
    }

    private fun currentTarget(): VillagerTarget? {
        while (targetIndex < villagerTargets.size && completedVillagers.contains(villagerTargets[targetIndex].uuid)) {
            targetIndex++
        }
        return villagerTargets.getOrNull(targetIndex)
    }

    private fun currentLiveVillager(): Villager? {
        val target = currentTarget() ?: return null
        val level = mc.level ?: return null
        val box = AABB.ofSize(Vec3.atCenterOf(target.pos), 8.0, 6.0, 8.0)
        return level.getEntities(EntityTypeTest.forClass(Villager::class.java), box) { villager ->
            villager.uuid == target.uuid || (
                villager.blockPosition().distSqr(target.pos) <= 16.0 &&
                    villager.villagerData.profession().`is`(profession.value.key)
                )
        }.minByOrNull { it.blockPosition().distSqr(target.pos) }
    }

    private fun markCurrentVillagerDone() {
        currentTarget()?.let { completedVillagers += it.uuid }
        targetIndex++
    }

    private fun bindChest(pos: BlockPos, state: BlockState) {
        val secondary = if (state.block is ChestBlock && state.hasProperty(ChestBlock.TYPE)) {
            val type = state.getValue(ChestBlock.TYPE)
            val facing = state.getValue(ChestBlock.FACING)
            when (type) {
                ChestType.RIGHT -> pos.relative(facing.counterClockWise)
                ChestType.LEFT -> pos.relative(facing.clockWise)
                ChestType.SINGLE -> null
            }
        } else {
            null
        }

        if (storageChests.any { it.pos == pos || it.secondary == pos || (secondary != null && (it.pos == secondary || it.secondary == secondary)) }) {
            return
        }
        storageChests += ChestBinding(pos, secondary)
        sendClientMessage("已绑定物资箱：$pos")
    }

    private fun openChest(pos: BlockPos) {
        val player = mc.player ?: return
        val targetVec = Vec3.atCenterOf(pos)
        val rotations = RotationUtil.getRotationsTo(player.eyePosition, targetVec)
        ANServiceRegistry.runtime.rotationManager.setSilentRotation(Rotation(rotations[0], rotations[1]))
        val hit = BlockHitResult(targetVec, Direction.UP, pos, false)
        mc.gameMode?.useItemOn(player, InteractionHand.MAIN_HAND, hit)
        player.swing(InteractionHand.MAIN_HAND)
    }

    private fun takeSellItems(menu: AbstractContainerMenu): Boolean {
        val player = mc.player ?: return false
        val storageSize = (menu.slots.size - PLAYER_INVENTORY_MENU_SLOTS).coerceAtLeast(0)
        if (inventoryCannotAcceptSelectedSellItems()) return false

        for (slot in 0 until storageSize) {
            val stack = menu.slots[slot].item
            if (stack.isEmpty || !sellItem.value.contains(stack.item) || !inventoryCanAcceptItem(stack.item)) continue
            mc.gameMode?.handleContainerInput(menu.containerId, slot, 0, ContainerInput.QUICK_MOVE, player)
            cooldown = TRANSFER_COOLDOWN_TICKS
            return true
        }
        return false
    }

    private fun storageHasSellItem(menu: AbstractContainerMenu): Boolean {
        val storageSize = (menu.slots.size - PLAYER_INVENTORY_MENU_SLOTS).coerceAtLeast(0)
        for (slot in 0 until storageSize) {
            val stack = menu.slots[slot].item
            if (!stack.isEmpty && sellItem.value.contains(stack.item)) return true
        }
        return false
    }

    private fun removeEmptyStorageChests() {
        val level = mc.level ?: return
        storageChests.removeAll { chest ->
            val primaryAir = level.getBlockState(chest.pos).isAir
            val secondaryAir = chest.secondary?.let { level.getBlockState(it).isAir } ?: true
            primaryAir && secondaryAir
        }
    }

    private fun hasSellItemsForAnyTrade(): Boolean {
        val player = mc.player ?: return false
        for (slot in 0 until player.inventory.containerSize) {
            val stack = player.inventory.getItem(slot)
            if (!stack.isEmpty && sellItem.value.contains(stack.item)) return true
        }
        return false
    }

    private fun inventoryCannotAcceptSelectedSellItems(): Boolean {
        val player = mc.player ?: return true
        for (slot in 0 until player.inventory.containerSize) {
            val stack = player.inventory.getItem(slot)
            if (stack.isEmpty) return false
            if (sellItem.value.contains(stack.item) && stack.count < stack.maxStackSize) return false
        }
        return true
    }

    private fun inventoryCanAcceptItem(item: Item): Boolean {
        val player = mc.player ?: return false
        for (slot in 0 until player.inventory.containerSize) {
            val stack = player.inventory.getItem(slot)
            if (stack.isEmpty) return true
            if (stack.item == item && stack.count < stack.maxStackSize) return true
        }
        return false
    }

    private fun currentStorageMenu(): AbstractContainerMenu? {
        val menu = mc.player?.containerMenu ?: return null
        return if (menu is ChestMenu || menu is ShulkerBoxMenu) menu else null
    }

    private fun nearestChestIndex(): Int {
        val player = mc.player ?: return 0
        return storageChests.indices.minByOrNull { index -> player.distanceToSqr(Vec3.atCenterOf(storageChests[index].pos)) } ?: 0
    }

    private fun isStorageBlock(state: BlockState): Boolean {
        return state.block is ChestBlock || state.block is ShulkerBoxBlock
    }

    private fun matchesSelectedItem(stack: ItemStack, setting: ItemSelectSetting): Boolean {
        return !stack.isEmpty && setting.contains(stack.item)
    }

    private fun isBuyMode(): Boolean = mode.value == TradeMode.BUY || mode.value == TradeMode.BOTH

    private fun isSellMode(): Boolean = mode.value == TradeMode.SELL || mode.value == TradeMode.BOTH

    private fun canRestockSellItems(): Boolean = isSellMode() && sellItem.value.getItemsById().isNotEmpty()

    private fun selectedSellItemsText(): String = sellItem.value.getItemsById().joinToString(", ").ifBlank { "选中的卖出物品" }

    private fun hasItemCount(item: Item, count: Int): Boolean {
        return countInventoryItem(item) >= count
    }

    private fun countInventoryItem(item: Item): Int {
        val player = mc.player ?: return 0
        var count = 0
        for (slot in 0 until player.inventory.containerSize) {
            val stack = player.inventory.getItem(slot)
            if (!stack.isEmpty && stack.item == item) {
                count += stack.count
            }
        }
        return count
    }

    private fun resetRuntime() {
        villagerTargets.clear()
        completedVillagers.clear()
        targetIndex = 0
        stage = Stage.IDLE
        cooldown = 0
        interactCooldown = 0
        storageChestIndex = 0
        interactedStorage = false
        baritoneStarted = false
        lastTradeResult = TradeResult.NO_MATCH
    }

    private data class VillagerTarget(val uuid: UUID, val pos: BlockPos)
    private data class ChestBinding(val pos: BlockPos, val secondary: BlockPos?)

    private enum class Stage {
        IDLE,
        WALK_TO_VILLAGER,
        OPEN_VILLAGER,
        WALK_TO_STORAGE,
        OPEN_STORAGE,
        TAKE_STORAGE
    }

    private enum class TradeResult {
        TRADED,
        NEED_ITEMS,
        NO_MATCH
    }

    private companion object {
        const val MIDDLE_MOUSE_BUTTON = 2
        const val RESULT_SLOT = 2
        const val PLAYER_INVENTORY_MENU_SLOTS = 36
        const val TRADE_COOLDOWN_TICKS = 3
        const val INTERACT_COOLDOWN_TICKS = 12
        const val CHEST_OPEN_COOLDOWN_TICKS = 8
        const val TRANSFER_COOLDOWN_TICKS = 4
        const val STORAGE_REACH_DISTANCE = 3.0
    }
}
