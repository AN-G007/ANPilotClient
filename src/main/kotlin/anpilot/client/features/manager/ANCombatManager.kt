package anpilot.client.features.manager

import anpilot.client.features.event.ANEventHandler
import anpilot.client.features.event.ANEventPriority
import anpilot.client.features.event.impl.GameLeftEvent
import anpilot.client.features.event.impl.PlayerUpdateEvent
import anpilot.client.features.manager.rotation.Rotation
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.NeutralMob
import net.minecraft.world.entity.animal.Animal
import net.minecraft.world.entity.monster.Enemy
import net.minecraft.world.entity.monster.Monster
import net.minecraft.world.entity.monster.Shulker
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.phys.Vec3
import kotlin.math.atan2
import kotlin.math.hypot

class ANCombatManager {
    private val mc: Minecraft = Minecraft.getInstance()
    private val lockedTargets = HashMap<String, LockedTarget>()
    private val lastTargets = HashMap<String, LastTarget>()
    private val sharedTargets = HashMap<String, Int>()
    private val reservations = HashMap<Int, TargetReservation>()
    private var candidatesTick = Int.MIN_VALUE
    private var candidates = emptyList<CombatTarget>()
    private var tick = 0

    @ANEventHandler(priority = ANEventPriority.HIGHEST)
    fun onPlayerUpdatePre(event: PlayerUpdateEvent.Pre) {
        tick++
        candidatesTick = Int.MIN_VALUE
        reservations.entries.removeIf { it.value.expiresAt <= tick }
        lockedTargets.entries.removeIf { it.value.expiresAt <= tick }
    }

    @ANEventHandler
    fun onGameLeft(event: GameLeftEvent) {
        clear()
    }

    fun findTarget(profile: CombatTargetProfile): CombatTarget? {
        val player = mc.player ?: return null
        val sharedTarget = profile.sharedGroup?.let { group ->
            sharedTargets[group]?.let { entityId ->
                findCurrentTarget(entityId, profile)
            }
        }
        if (sharedTarget != null) return sharedTarget

        val lockedTarget = lockedTargets[profile.owner]?.let { lock ->
            findCurrentTarget(lock.entityId, profile)
        }
        if (lockedTarget != null) return lockedTarget

        val previousTarget = lastTargets[profile.owner]
        val targets = currentCandidates()
            .asSequence()
            .filter { isValidTarget(it.entity, profile) }
            .filter { it.distanceSq <= profile.range * profile.range }
            .filter { it.fov <= profile.fov }
            .filter { !isReservedByOther(profile.owner, it.entity) || profile.allowReservedTargets }
            .filter { profile.predicate(it) }
            .toList()

        val selected = targets.minByOrNull { scoreTarget(it, profile) } ?: return null
        val delayedTarget = previousTarget
            ?.takeIf { it.switchCooldownUntil > tick && it.entityId != selected.entity.id }
            ?.let { findCurrentTarget(it.entityId, profile) }

        val target = delayedTarget ?: selected
        if (profile.lockTicks > 0) {
            lockedTargets[profile.owner] = LockedTarget(target.entity.id, tick + profile.lockTicks)
        }
        if (profile.switchDelayTicks > 0 && previousTarget?.entityId != target.entity.id) {
            lastTargets[profile.owner] = LastTarget(target.entity.id, tick + profile.switchDelayTicks)
        } else {
            lastTargets[profile.owner] = LastTarget(target.entity.id, tick)
        }
        profile.sharedGroup?.let { sharedTargets[it] = target.entity.id }

        return target
    }

    fun isValidTarget(entity: Entity, profile: CombatTargetProfile): Boolean {
        val player = mc.player ?: return false
        if (entity === player || !entity.isAlive) return false
        if (profile.additionalEntityPredicate(entity)) return true

        val type = classify(entity, profile.onlyAngryHostiles)
        return when (type) {
            CombatTargetType.PLAYER -> profile.players && isValidPlayer(entity as Player)
            CombatTargetType.HOSTILE -> profile.hostiles
            CombatTargetType.ANIMAL -> profile.animals
            CombatTargetType.PROJECTILE -> profile.projectiles && isValidProjectile(entity as Projectile)
            CombatTargetType.OTHER -> false
        }
    }

    fun reserveTarget(owner: String, entity: Entity, ticks: Int = 1) {
        reservations[entity.id] = TargetReservation(owner, tick + ticks.coerceAtLeast(1))
    }

    fun releaseReservations(owner: String) {
        reservations.entries.removeIf { it.value.owner == owner }
    }

    fun clearTarget(owner: String) {
        lockedTargets.remove(owner)
        lastTargets.remove(owner)
        releaseReservations(owner)
    }

    fun clear() {
        candidates = emptyList()
        candidatesTick = Int.MIN_VALUE
        lockedTargets.clear()
        lastTargets.clear()
        sharedTargets.clear()
        reservations.clear()
        tick = 0
    }

    private fun currentCandidates(): List<CombatTarget> {
        val player = mc.player ?: return emptyList()
        val level = mc.level ?: return emptyList()
        if (candidatesTick == tick) return candidates

        val eye = player.eyePosition
        candidates = level.entitiesForRendering()
            .asSequence()
            .filter { it !== player && it.isAlive }
            .map { entity ->
                CombatTarget(
                    entity = entity,
                    type = classify(entity, onlyAngryHostiles = false),
                    distanceSq = entity.boundingBox.distanceToSqr(eye),
                    fov = fovToEntity(player, entity),
                    visiblePoint = defaultAimPoint(entity)
                )
            }
            .toList()
        candidatesTick = tick
        return candidates
    }

    private fun findCurrentTarget(entityId: Int, profile: CombatTargetProfile): CombatTarget? {
        return currentCandidates()
            .firstOrNull { it.entity.id == entityId && isValidTarget(it.entity, profile) }
            ?.takeIf {
                it.distanceSq <= profile.range * profile.range &&
                    it.fov <= profile.fov &&
                    (!isReservedByOther(profile.owner, it.entity) || profile.allowReservedTargets) &&
                    profile.predicate(it)
            }
    }

    private fun scoreTarget(target: CombatTarget, profile: CombatTargetProfile): Double {
        profile.score?.let { return it(target) }
        return when (profile.sortMode) {
            CombatTargetSortMode.DISTANCE -> target.distanceSq
            CombatTargetSortMode.FOV -> target.fov.toDouble()
            CombatTargetSortMode.HEALTH -> (target.entity as? LivingEntity)?.health?.toDouble() ?: Double.MAX_VALUE
        }
    }

    private fun classify(entity: Entity, onlyAngryHostiles: Boolean): CombatTargetType {
        if (entity is Player) return CombatTargetType.PLAYER
        if (entity is Projectile) return CombatTargetType.PROJECTILE
        if (entity !is LivingEntity) return CombatTargetType.OTHER
        if (entity is Shulker) return CombatTargetType.HOSTILE
        if (entity is Monster || entity is Enemy) {
            return if (isHostileTarget(entity, onlyAngryHostiles)) CombatTargetType.HOSTILE else CombatTargetType.OTHER
        }
        if (entity is Animal) return CombatTargetType.ANIMAL
        return CombatTargetType.OTHER
    }

    private fun isValidPlayer(player: Player): Boolean {
        return !player.isSpectator && !player.isCreative && !ANFriendManager.isFriend(player.name.string)
    }

    private fun isHostileTarget(entity: LivingEntity, onlyAngry: Boolean): Boolean {
        if (!onlyAngry) return true
        val player = mc.player ?: return false
        if (entity is NeutralMob && entity.isAngry) {
            val target = entity.target
            return target == null || target === player
        }
        val mob = entity as? Mob ?: return false
        return mob.target === player || mob.lastHurtByMob === player || mob.isAggressive
    }

    private fun isValidProjectile(projectile: Projectile): Boolean {
        if (!projectile.isPickable || !projectile.isAttackable) return false
        val owner = projectile.owner
        val player = mc.player
        if (owner === player) return false
        if (owner is Player && ANFriendManager.isFriend(owner.name.string)) return false
        return true
    }

    private fun fovToEntity(player: Player, entity: Entity): Float {
        val point = defaultAimPoint(entity)
        val diff = point.subtract(player.eyePosition)
        val yaw = Math.toDegrees(atan2(diff.z, diff.x)).toFloat() - 90.0f
        val pitch = -Math.toDegrees(atan2(diff.y, hypot(diff.x, diff.z))).toFloat()
        return Rotation(player).fov(Rotation(yaw, pitch))
    }

    private fun defaultAimPoint(entity: Entity): Vec3 {
        val box = entity.boundingBox
        return Vec3(entity.x, entity.y + box.ysize * 0.5, entity.z)
    }

    private fun isReservedByOther(owner: String, entity: Entity): Boolean {
        val reservation = reservations[entity.id] ?: return false
        return reservation.owner != owner && reservation.expiresAt > tick
    }

    private data class LockedTarget(val entityId: Int, val expiresAt: Int)
    private data class LastTarget(val entityId: Int, val switchCooldownUntil: Int)
    private data class TargetReservation(val owner: String, val expiresAt: Int)
}

data class CombatTarget(
    val entity: Entity,
    val type: CombatTargetType,
    val distanceSq: Double,
    val fov: Float,
    val visiblePoint: Vec3
)

data class CombatTargetProfile(
    val owner: String,
    val range: Double,
    val fov: Float = 180.0f,
    val players: Boolean = true,
    val hostiles: Boolean = true,
    val onlyAngryHostiles: Boolean = true,
    val animals: Boolean = false,
    val projectiles: Boolean = false,
    val sortMode: CombatTargetSortMode = CombatTargetSortMode.DISTANCE,
    val lockTicks: Int = 0,
    val switchDelayTicks: Int = 0,
    val sharedGroup: String? = null,
    val allowReservedTargets: Boolean = false,
    val additionalEntityPredicate: (Entity) -> Boolean = { false },
    val predicate: (CombatTarget) -> Boolean = { true },
    val score: ((CombatTarget) -> Double)? = null
)

enum class CombatTargetType {
    PLAYER,
    HOSTILE,
    ANIMAL,
    PROJECTILE,
    OTHER
}

enum class CombatTargetSortMode {
    DISTANCE,
    FOV,
    HEALTH
}
