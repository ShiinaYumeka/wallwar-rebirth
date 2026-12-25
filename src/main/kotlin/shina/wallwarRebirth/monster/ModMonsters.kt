package shina.wallwarRebirth.monster

import eu.pb4.polymer.core.api.entity.PolymerEntityUtils
import shina.wallwarRebirth.building.BrewedSplash
import net.fabricmc.fabric.api.`object`.builder.v1.entity.FabricDefaultAttributeRegistry
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.MobCategory
import net.minecraft.world.entity.animal.golem.IronGolem
import net.minecraft.world.entity.monster.Creeper
import net.minecraft.world.entity.monster.Ravager
import net.minecraft.world.entity.monster.Vex
import net.minecraft.world.entity.monster.illager.Evoker
import net.minecraft.world.entity.monster.illager.Illusioner
import net.minecraft.world.entity.monster.illager.Pillager
import net.minecraft.world.entity.monster.illager.Vindicator
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton
import net.minecraft.world.entity.monster.spider.Spider
import net.minecraft.world.entity.monster.zombie.Zombie
import net.minecraft.world.entity.npc.villager.Villager
import net.minecraft.world.entity.ai.attributes.Attributes
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.WallwarMod
import shina.wallwarRebirth.building.BuildingHealthLabel
import shina.wallwarRebirth.building.CannonShell
import shina.wallwarRebirth.building.TowerArrow
import shina.wallwarRebirth.building.TowerCrossbow
import shina.wallwarRebirth.tutorial.TutorialRaiderEntity

object ModMonsters {
    lateinit var WITCH: EntityType<SummonedWitch>
        private set
    internal lateinit var BREWED_SPLASH: EntityType<BrewedSplash>
        private set
    lateinit var ZOMBIE: EntityType<SummonedZombie>
        private set
    lateinit var SKELETON: EntityType<SummonedSkeleton>
        private set
    lateinit var GOLEM: EntityType<SummonedGolem>
        private set
    lateinit var SPIDER: EntityType<SummonedSpider>
        private set
    lateinit var MINER: EntityType<SummonedMiner>
        private set
    lateinit var HUSK: EntityType<SummonedHusk>
        private set
    lateinit var ARMORED_HUSK: EntityType<SummonedArmoredHusk>
        private set
    lateinit var DEATH_KNIGHT: EntityType<SummonedDeathknight>
        private set
    lateinit var CREEPER: EntityType<SummonedCreeper>
        private set
    lateinit var WARRIOR: EntityType<SummonedWarrior>
        private set
    lateinit var PILLAGER: EntityType<SummonedPillager>
        private set
    lateinit var VINDICATOR: EntityType<SummonedVindicator>
        private set
    lateinit var EVOKER: EntityType<SummonedEvoker>
        private set
    lateinit var ILLUSIONER: EntityType<SummonedIllusioner>
        private set
    lateinit var RAVAGER: EntityType<SummonedRavager>
        private set
    lateinit var HIVE_BEE: EntityType<HiveBee>
        private set
    lateinit var VEX: EntityType<SummonedVex>
        private set
    lateinit var VILLAGER: EntityType<SummonedVillager>
        private set
    lateinit var SUMMON_ARROW: EntityType<SummonArrow>
        private set
    lateinit var TOWER_ARROW: EntityType<TowerArrow>
        private set
    lateinit var HEALTH_LABEL: EntityType<BuildingHealthLabel>
        private set
    lateinit var TOWER_CROSSBOW: EntityType<TowerCrossbow>
        private set
    lateinit var CANNON_SHELL: EntityType<CannonShell>
        private set
    lateinit var TUTORIAL_RAIDER: EntityType<shina.wallwarRebirth.tutorial.TutorialRaiderEntity>
        private set

    fun init() {
        ZOMBIE = register("summoned_zombie", ::SummonedZombie, MobCategory.MONSTER, 0.6f, 1.95f, 8)
        FabricDefaultAttributeRegistry.register(ZOMBIE, Zombie.createAttributes())
        SKELETON = register("summoned_skeleton", ::SummonedSkeleton, MobCategory.MONSTER, 0.6f, 1.99f, 8)
        FabricDefaultAttributeRegistry.register(SKELETON, AbstractSkeleton.createAttributes())
        GOLEM = register("summoned_golem", ::SummonedGolem, MobCategory.MISC, 1.4f, 2.7f, 10)
        FabricDefaultAttributeRegistry.register(GOLEM, IronGolem.createAttributes())
        SPIDER = register("summoned_spider", ::SummonedSpider, MobCategory.MONSTER, 1.4f, 0.9f, 8)
        FabricDefaultAttributeRegistry.register(SPIDER, Spider.createAttributes())
        MINER = register("summoned_miner", ::SummonedMiner, MobCategory.MONSTER, 0.6f, 1.95f, 8)
        FabricDefaultAttributeRegistry.register(MINER, Zombie.createAttributes())
        HUSK = register("summoned_husk", ::SummonedHusk, MobCategory.MONSTER, 0.6f, 1.95f, 8)
        FabricDefaultAttributeRegistry.register(HUSK, Zombie.createAttributes())
        ARMORED_HUSK = register("summoned_armored_husk", ::SummonedArmoredHusk, MobCategory.MONSTER, 0.6f, 1.95f, 8)
        FabricDefaultAttributeRegistry.register(ARMORED_HUSK, Zombie.createAttributes())
        DEATH_KNIGHT = register("summoned_death_knight", ::SummonedDeathknight, MobCategory.MONSTER, 0.6f, 1.99f, 8)
        FabricDefaultAttributeRegistry.register(DEATH_KNIGHT, AbstractSkeleton.createAttributes())
        CREEPER = register("summoned_creeper", ::SummonedCreeper, MobCategory.MONSTER, 0.6f, 1.7f, 8)
        FabricDefaultAttributeRegistry.register(CREEPER, Creeper.createAttributes())
        WARRIOR = register("summoned_zombie_warrior", ::SummonedWarrior, MobCategory.MONSTER, 0.6f, 1.95f, 8)
        FabricDefaultAttributeRegistry.register(WARRIOR, Zombie.createAttributes())
        PILLAGER = register("summoned_pillager", ::SummonedPillager, MobCategory.MONSTER, 0.6f, 1.95f, 8)
        FabricDefaultAttributeRegistry.register(PILLAGER, Pillager.createAttributes())
        VINDICATOR = register("summoned_vindicator", ::SummonedVindicator, MobCategory.MONSTER, 0.6f, 1.95f, 8)
        FabricDefaultAttributeRegistry.register(VINDICATOR, Vindicator.createAttributes())
        EVOKER = register("summoned_evoker", ::SummonedEvoker, MobCategory.MONSTER, 0.6f, 1.95f, 8)
        FabricDefaultAttributeRegistry.register(EVOKER, Evoker.createAttributes())
        ILLUSIONER = register("summoned_illusioner", ::SummonedIllusioner, MobCategory.MONSTER, 0.6f, 1.95f, 8)
        FabricDefaultAttributeRegistry.register(ILLUSIONER, Illusioner.createAttributes())
        RAVAGER = register("summoned_ravager", ::SummonedRavager, MobCategory.MONSTER, 1.95f, 2.2f, 10)
        FabricDefaultAttributeRegistry.register(RAVAGER, Ravager.createAttributes())
        // Register only successful spawns, including restored expedition bees.
        ServerEntityEvents.ENTITY_LOAD.register { entity, _ ->
            if (entity is HiveBee) entity.showTeam()
        }
        ServerEntityEvents.ENTITY_UNLOAD.register { entity, level ->
            if (entity is HiveBee) level.scoreboard.removePlayerFromTeam(entity.scoreboardName)
        }
        HIVE_BEE = register("hive_bee", ::HiveBee, MobCategory.MISC, 0.7f, 0.6f, 6)
        FabricDefaultAttributeRegistry.register(HIVE_BEE, net.minecraft.world.entity.animal.bee.Bee.createAttributes()
            .add(Attributes.MAX_HEALTH, MatchRules.HIVE_BEE_HEALTH))

        VEX = register("summoned_vex", ::SummonedVex, MobCategory.MONSTER, 0.4f, 0.8f, 8)
        FabricDefaultAttributeRegistry.register(VEX, Vex.createAttributes())
        VILLAGER = register("summoned_villager", ::SummonedVillager, MobCategory.MISC, 0.6f, 1.95f, 8)
        FabricDefaultAttributeRegistry.register(VILLAGER, Villager.createAttributes())
        val arrowId = WallwarMod.idOf("summon_arrow")
        WITCH = register("summoned_witch", ::SummonedWitch, MobCategory.MONSTER, 0.6f, 1.95f, 8)
        FabricDefaultAttributeRegistry.register(WITCH, net.minecraft.world.entity.monster.Witch.createAttributes())
        val potionId = WallwarMod.idOf("brewed_splash")
        val potionKey = ResourceKey.create(Registries.ENTITY_TYPE, potionId)
        BREWED_SPLASH = Registry.register(
            BuiltInRegistries.ENTITY_TYPE, potionId,
            EntityType.Builder.of(::BrewedSplash, MobCategory.MISC)
                .sized(0.25f, 0.25f)
                .clientTrackingRange(4)
                .updateInterval(10)
                .build(potionKey),
        )
        PolymerEntityUtils.registerType(BREWED_SPLASH)
        val arrowKey = ResourceKey.create(Registries.ENTITY_TYPE, arrowId)
        SUMMON_ARROW = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            arrowId,
            EntityType.Builder.of(::SummonArrow, MobCategory.MISC)
                .sized(0.5f, 0.5f)
                .clientTrackingRange(4)
                .updateInterval(2)
                .build(arrowKey),
        )
        PolymerEntityUtils.registerType(SUMMON_ARROW)
        val towerId = WallwarMod.idOf("tower_arrow")
        val towerKey = ResourceKey.create(Registries.ENTITY_TYPE, towerId)
        TOWER_ARROW = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            towerId,
            EntityType.Builder.of(::TowerArrow, MobCategory.MISC)
                .sized(0.5f, 0.5f)
                .clientTrackingRange(4)
                .updateInterval(2)
                .build(towerKey),
        )
        PolymerEntityUtils.registerType(TOWER_ARROW)
        val labelId = WallwarMod.idOf("building_health")
        val labelKey = ResourceKey.create(Registries.ENTITY_TYPE, labelId)
        HEALTH_LABEL = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            labelId,
            EntityType.Builder.of(::BuildingHealthLabel, MobCategory.MISC)
                .sized(0.0f, 0.0f)
                .clientTrackingRange(4)
                .updateInterval(20)
                .build(labelKey),
        )
        PolymerEntityUtils.registerType(HEALTH_LABEL)
        val crossbowId = WallwarMod.idOf("tower_crossbow")
        val crossbowKey = ResourceKey.create(Registries.ENTITY_TYPE, crossbowId)
        TOWER_CROSSBOW = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            crossbowId,
            EntityType.Builder.of(::TowerCrossbow, MobCategory.MISC)
                .sized(0f, 0f)
                .clientTrackingRange(8)
                .updateInterval(2)
                .build(crossbowKey),
        )
        PolymerEntityUtils.registerType(TOWER_CROSSBOW)
        TowerCrossbow.bind(TOWER_CROSSBOW)
        val shellId = WallwarMod.idOf("cannon_shell")
        val shellKey = ResourceKey.create(Registries.ENTITY_TYPE, shellId)
        CANNON_SHELL = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            shellId,
            EntityType.Builder.of(::CannonShell, MobCategory.MISC)
                .sized(0.98f, 0.98f)
                .clientTrackingRange(16)
                .updateInterval(1)
                .build(shellKey),
        )
        PolymerEntityUtils.registerType(CANNON_SHELL)
        TUTORIAL_RAIDER = register(
            "tutorial_raider",
            ::TutorialRaiderEntity,
            MobCategory.MISC,
            0.6f,
            1.8f,
            8,
        )
        FabricDefaultAttributeRegistry.register(TUTORIAL_RAIDER, shina.wallwarRebirth.tutorial.TutorialRaiderEntity.createAttributes())
    }

    private fun <T : net.minecraft.world.entity.Mob> register(
        path: String,
        factory: EntityType.EntityFactory<T>,
        category: MobCategory,
        width: Float,
        height: Float,
        tracking: Int,
    ): EntityType<T> {
        val id = WallwarMod.idOf(path)
        val key = ResourceKey.create(Registries.ENTITY_TYPE, id)
        val type = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            id,
            EntityType.Builder.of(factory, category)
                .sized(width, height)
                .clientTrackingRange(tracking)
                .noLootTable()
                .build(key),
        )
        PolymerEntityUtils.registerType(type)
        return type
    }
}
