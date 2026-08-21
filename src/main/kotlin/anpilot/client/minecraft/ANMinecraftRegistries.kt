package anpilot.client.minecraft

import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.block.Block

object ANMinecraftRegistries {
    val EXPERIENCE_ORB: EntityType<*> by lazy { entityType("experience_orb") }
    val ENDER_PEARL: EntityType<*> by lazy { entityType("ender_pearl") }
    val END_CRYSTAL: EntityType<*> by lazy { entityType("end_crystal") }
    val ITEM: EntityType<*> by lazy { entityType("item") }
    val PLAYER: EntityType<*> by lazy { entityType("player") }

    val COPPER_BLOCKS: Set<Block> by lazy {
        setOf(
            block("copper_block"),
            block("cut_copper"),
            block("exposed_copper"),
            block("weathered_copper"),
            block("oxidized_copper"),
            block("waxed_copper_block"),
            block("waxed_cut_copper"),
            block("waxed_exposed_copper"),
            block("waxed_weathered_copper"),
            block("waxed_oxidized_copper")
        )
    }

    private fun entityType(path: String): EntityType<*> =
        BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(path))

    private fun block(path: String): Block =
        BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(path))
}
