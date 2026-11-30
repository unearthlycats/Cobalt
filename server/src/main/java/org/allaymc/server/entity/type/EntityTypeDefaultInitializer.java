package org.allaymc.server.entity.type;

import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.server.entity.component.EntityBabyComponentImpl;
import org.allaymc.server.entity.data.EntityId;
import org.allaymc.server.entity.impl.EntityAreaEffectCloudImpl;
import org.allaymc.server.entity.impl.EntityArmorStandImpl;
import org.allaymc.server.entity.impl.EntityArrowImpl;
import org.allaymc.server.entity.impl.EntityBoggedImpl;
import org.allaymc.server.entity.impl.EntityBreezeWindChargeProjectileImpl;
import org.allaymc.server.entity.impl.EntityChickenImpl;
import org.allaymc.server.entity.impl.EntityCowImpl;
import org.allaymc.server.entity.impl.EntityDrownedImpl;
import org.allaymc.server.entity.impl.EntityEggImpl;
import org.allaymc.server.entity.impl.EntityEnderCrystalImpl;
import org.allaymc.server.entity.impl.EntityEnderDragonImpl;
import org.allaymc.server.entity.impl.EntityEnderPearlImpl;
import org.allaymc.server.entity.impl.EntityFallingBlockImpl;
import org.allaymc.server.entity.impl.EntityFireworksRocketImpl;
import org.allaymc.server.entity.impl.EntityFishingHookImpl;
import org.allaymc.server.entity.impl.EntityHuskImpl;
import org.allaymc.server.entity.impl.EntityItemImpl;
import org.allaymc.server.entity.impl.EntityLightningBoltImpl;
import org.allaymc.server.entity.impl.EntityLingeringPotionImpl;
import org.allaymc.server.entity.impl.EntityPaintingImpl;
import org.allaymc.server.entity.impl.EntityPhantomImpl;
import org.allaymc.server.entity.impl.EntityPigImpl;
import org.allaymc.server.entity.impl.EntityPlayerImpl;
import org.allaymc.server.entity.impl.EntitySheepImpl;
import org.allaymc.server.entity.impl.EntitySkeletonHorseImpl;
import org.allaymc.server.entity.impl.EntitySkeletonImpl;
import org.allaymc.server.entity.impl.EntitySmallFireballImpl;
import org.allaymc.server.entity.impl.EntitySnowballImpl;
import org.allaymc.server.entity.impl.EntitySplashPotionImpl;
import org.allaymc.server.entity.impl.EntityStrayImpl;
import org.allaymc.server.entity.impl.EntityThrownTridentImpl;
import org.allaymc.server.entity.impl.EntityTntImpl;
import org.allaymc.server.entity.impl.EntityVillagerV2Impl;
import org.allaymc.server.entity.impl.EntityWardenImpl;
import org.allaymc.server.entity.impl.EntityWindChargeProjectileImpl;
import org.allaymc.server.entity.impl.EntityWitherImpl;
import org.allaymc.server.entity.impl.EntityWitherSkeletonImpl;
import org.allaymc.server.entity.impl.EntityXpBottleImpl;
import org.allaymc.server.entity.impl.EntityXpOrbImpl;
import org.allaymc.server.entity.impl.EntityZoglinImpl;
import org.allaymc.server.entity.impl.EntityZombieHorseImpl;
import org.allaymc.server.entity.impl.EntityZombieImpl;
import org.allaymc.server.entity.impl.EntityZombiePigmanImpl;
import org.allaymc.server.entity.impl.EntityZombieVillagerImpl;
import org.allaymc.server.entity.impl.EntityZombieVillagerV2Impl;

/**
 * {@code EntityTypeDefaultInitializer} fills entity-type references that specialized registration did not assign.
 * It installs reusable land and spatial AI compositions for supported unassigned types during registry startup,
 * before inert base-entity fallbacks are registered.
 *
 * <p>
 * {@code EntityTypeRegistryPopulator} runs specialized initialization first, so these defaults must preserve every
 * reference that already has a species-specific implementation. Ambient land-mob defaults therefore check each
 * reference before assigning a component-backed type, and the remaining fallback entries retain their original
 * generic implementations. Each ambient type delegates health, movement, ticking, and orientation to standard
 * components while its profile supplies species-specific pacing. Spatial defaults use a 3D route finder with
 * full-volume collision checks; only aerial types disable gravity, and aquatic types keep their water validation.
 * Specialized profiles add known species behavior such as Bat resting, Ghast distance keeping, Phantom pursuit, and
 * Guardian ranged attacks. Other combat or special abilities remain owned by specialized registrations rather than
 * being guessed in this fallback layer.
 */
public final class EntityTypeDefaultInitializer {
    /**
     * Initializes ambient land-mob types first, then fills every remaining null entity reference.
     * Specialized registrations are retained, and unresolved non-mob types keep their existing base or projectile
     * implementations.
     */
    public static void init() {
        initAmbientSpatialTypes();
        initAmbientLandMobTypes();
        initSkeletonFamilyTypes();
        if (EntityTypes.AGENT == null) {
            EntityTypes.AGENT = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.AGENT)
                            .build();
        }
        if (EntityTypes.ALLAY == null) {
            EntityTypes.ALLAY = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.ALLAY)
                            .build();
        }
        if (EntityTypes.AREA_EFFECT_CLOUD == null) {
            EntityTypes.AREA_EFFECT_CLOUD = AllayEntityType
                            .builder(EntityAreaEffectCloudImpl.class)
                            .vanillaEntity(EntityId.AREA_EFFECT_CLOUD)
                            .build();
        }
        if (EntityTypes.ARMADILLO == null) {
            EntityTypes.ARMADILLO = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.ARMADILLO)
                            .build();
        }
        if (EntityTypes.ARMOR_STAND == null) {
            EntityTypes.ARMOR_STAND = AllayEntityType
                            .builder(EntityArmorStandImpl.class)
                            .vanillaEntity(EntityId.ARMOR_STAND)
                            .build();
        }
        if (EntityTypes.ARROW == null) {
            EntityTypes.ARROW = AllayEntityType
                            .builder(EntityArrowImpl.class)
                            .vanillaEntity(EntityId.ARROW)
                            .build();
        }
        if (EntityTypes.AXOLOTL == null) {
            EntityTypes.AXOLOTL = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.AXOLOTL)
                            .build();
        }
        if (EntityTypes.BALLOON == null) {
            EntityTypes.BALLOON = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.BALLOON)
                            .build();
        }
        if (EntityTypes.BAT == null) {
            EntityTypes.BAT = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.BAT)
                            .build();
        }
        if (EntityTypes.BEE == null) {
            EntityTypes.BEE = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.BEE)
                            .build();
        }
        if (EntityTypes.BLAZE == null) {
            EntityTypes.BLAZE = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.BLAZE)
                            .build();
        }
        if (EntityTypes.BOAT == null) {
            EntityTypes.BOAT = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.BOAT)
                            .build();
        }
        if (EntityTypes.BOGGED == null) {
            EntityTypes.BOGGED = AllayEntityType
                            .builder(EntityBoggedImpl.class)
                            .vanillaEntity(EntityId.BOGGED)
                            .build();
        }
        if (EntityTypes.BREEZE == null) {
            EntityTypes.BREEZE = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.BREEZE)
                            .build();
        }
        if (EntityTypes.BREEZE_WIND_CHARGE_PROJECTILE == null) {
            EntityTypes.BREEZE_WIND_CHARGE_PROJECTILE = AllayEntityType
                            .builder(EntityBreezeWindChargeProjectileImpl.class)
                            .vanillaEntity(EntityId.BREEZE_WIND_CHARGE_PROJECTILE)
                            .build();
        }
        if (EntityTypes.CAMEL == null) {
            EntityTypes.CAMEL = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.CAMEL)
                            .build();
        }
        if (EntityTypes.CAMEL_HUSK == null) {
            EntityTypes.CAMEL_HUSK = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.CAMEL_HUSK)
                            .build();
        }
        if (EntityTypes.CAT == null) {
            EntityTypes.CAT = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.CAT)
                            .build();
        }
        if (EntityTypes.CAVE_SPIDER == null) {
            EntityTypes.CAVE_SPIDER = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.CAVE_SPIDER)
                            .build();
        }
        if (EntityTypes.CHEST_BOAT == null) {
            EntityTypes.CHEST_BOAT = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.CHEST_BOAT)
                            .build();
        }
        if (EntityTypes.CHEST_MINECART == null) {
            EntityTypes.CHEST_MINECART = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.CHEST_MINECART)
                            .build();
        }
        if (EntityTypes.CHICKEN == null) {
            EntityTypes.CHICKEN = AllayEntityType
                            .builder(EntityChickenImpl.class)
                            .vanillaEntity(EntityId.CHICKEN)
                            .build();
        }
        if (EntityTypes.COD == null) {
            EntityTypes.COD = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.COD)
                            .build();
        }
        if (EntityTypes.COMMAND_BLOCK_MINECART == null) {
            EntityTypes.COMMAND_BLOCK_MINECART = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.COMMAND_BLOCK_MINECART)
                            .build();
        }
        if (EntityTypes.COPPER_GOLEM == null) {
            EntityTypes.COPPER_GOLEM = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.COPPER_GOLEM)
                            .build();
        }
        if (EntityTypes.COW == null) {
            EntityTypes.COW = AllayEntityType
                            .builder(EntityCowImpl.class)
                            .vanillaEntity(EntityId.COW)
                            .build();
        }
        if (EntityTypes.CREAKING == null) {
            EntityTypes.CREAKING = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.CREAKING)
                            .build();
        }
        if (EntityTypes.CREEPER == null) {
            EntityTypes.CREEPER = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.CREEPER)
                            .build();
        }
        if (EntityTypes.DOLPHIN == null) {
            EntityTypes.DOLPHIN = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.DOLPHIN)
                            .build();
        }
        if (EntityTypes.DONKEY == null) {
            EntityTypes.DONKEY = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.DONKEY)
                            .build();
        }
        if (EntityTypes.DRAGON_FIREBALL == null) {
            EntityTypes.DRAGON_FIREBALL = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.DRAGON_FIREBALL)
                            .build();
        }
        if (EntityTypes.DROWNED == null) {
            EntityTypes.DROWNED = AllayEntityType
                            .builder(EntityDrownedImpl.class)
                            .vanillaEntity(EntityId.DROWNED)
                            .build();
        }
        if (EntityTypes.EGG == null) {
            EntityTypes.EGG = AllayEntityType
                            .builder(EntityEggImpl.class)
                            .vanillaEntity(EntityId.EGG)
                            .build();
        }
        if (EntityTypes.ELDER_GUARDIAN == null) {
            EntityTypes.ELDER_GUARDIAN = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.ELDER_GUARDIAN)
                            .build();
        }
        if (EntityTypes.ELDER_GUARDIAN_GHOST == null) {
            EntityTypes.ELDER_GUARDIAN_GHOST = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.ELDER_GUARDIAN_GHOST)
                            .build();
        }
        if (EntityTypes.ENDER_CRYSTAL == null) {
            EntityTypes.ENDER_CRYSTAL = AllayEntityType
                            .builder(EntityEnderCrystalImpl.class)
                            .vanillaEntity(EntityId.ENDER_CRYSTAL)
                            .build();
        }
        if (EntityTypes.ENDER_DRAGON == null) {
            EntityTypes.ENDER_DRAGON = AllayEntityType
                            .builder(EntityEnderDragonImpl.class)
                            .vanillaEntity(EntityId.ENDER_DRAGON)
                            .build();
        }
        if (EntityTypes.ENDER_PEARL == null) {
            EntityTypes.ENDER_PEARL = AllayEntityType
                            .builder(EntityEnderPearlImpl.class)
                            .vanillaEntity(EntityId.ENDER_PEARL)
                            .build();
        }
        if (EntityTypes.ENDERMAN == null) {
            EntityTypes.ENDERMAN = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.ENDERMAN)
                            .build();
        }
        if (EntityTypes.ENDERMITE == null) {
            EntityTypes.ENDERMITE = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.ENDERMITE)
                            .build();
        }
        if (EntityTypes.EVOCATION_FANG == null) {
            EntityTypes.EVOCATION_FANG = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.EVOCATION_FANG)
                            .build();
        }
        if (EntityTypes.EVOCATION_ILLAGER == null) {
            EntityTypes.EVOCATION_ILLAGER = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.EVOCATION_ILLAGER)
                            .build();
        }
        if (EntityTypes.EYE_OF_ENDER_SIGNAL == null) {
            EntityTypes.EYE_OF_ENDER_SIGNAL = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.EYE_OF_ENDER_SIGNAL)
                            .build();
        }
        if (EntityTypes.FALLING_BLOCK == null) {
            EntityTypes.FALLING_BLOCK = AllayEntityType
                            .builder(EntityFallingBlockImpl.class)
                            .vanillaEntity(EntityId.FALLING_BLOCK)
                            .build();
        }
        if (EntityTypes.FIREBALL == null) {
            EntityTypes.FIREBALL = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.FIREBALL)
                            .build();
        }
        if (EntityTypes.FIREWORKS_ROCKET == null) {
            EntityTypes.FIREWORKS_ROCKET = AllayEntityType
                            .builder(EntityFireworksRocketImpl.class)
                            .vanillaEntity(EntityId.FIREWORKS_ROCKET)
                            .build();
        }
        if (EntityTypes.FISHING_HOOK == null) {
            EntityTypes.FISHING_HOOK = AllayEntityType
                            .builder(EntityFishingHookImpl.class)
                            .vanillaEntity(EntityId.FISHING_HOOK)
                            .build();
        }
        if (EntityTypes.FOX == null) {
            EntityTypes.FOX = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.FOX)
                            .build();
        }
        if (EntityTypes.FROG == null) {
            EntityTypes.FROG = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.FROG)
                            .build();
        }
        if (EntityTypes.GHAST == null) {
            EntityTypes.GHAST = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.GHAST)
                            .build();
        }
        if (EntityTypes.GLOW_SQUID == null) {
            EntityTypes.GLOW_SQUID = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.GLOW_SQUID)
                            .build();
        }
        if (EntityTypes.GOAT == null) {
            EntityTypes.GOAT = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.GOAT)
                            .build();
        }
        if (EntityTypes.GUARDIAN == null) {
            EntityTypes.GUARDIAN = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.GUARDIAN)
                            .build();
        }
        if (EntityTypes.HAPPY_GHAST == null) {
            EntityTypes.HAPPY_GHAST = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.HAPPY_GHAST)
                            .build();
        }
        if (EntityTypes.HOGLIN == null) {
            EntityTypes.HOGLIN = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.HOGLIN)
                            .build();
        }
        if (EntityTypes.HOPPER_MINECART == null) {
            EntityTypes.HOPPER_MINECART = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.HOPPER_MINECART)
                            .build();
        }
        if (EntityTypes.HORSE == null) {
            EntityTypes.HORSE = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.HORSE)
                            .build();
        }
        if (EntityTypes.HUSK == null) {
            EntityTypes.HUSK = AllayEntityType
                            .builder(EntityHuskImpl.class)
                            .vanillaEntity(EntityId.HUSK)
                            .build();
        }
        if (EntityTypes.ICE_BOMB == null) {
            EntityTypes.ICE_BOMB = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.ICE_BOMB)
                            .build();
        }
        if (EntityTypes.IRON_GOLEM == null) {
            EntityTypes.IRON_GOLEM = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.IRON_GOLEM)
                            .build();
        }
        if (EntityTypes.ITEM == null) {
            EntityTypes.ITEM = AllayEntityType
                            .builder(EntityItemImpl.class)
                            .vanillaEntity(EntityId.ITEM)
                            .build();
        }
        if (EntityTypes.LEASH_KNOT == null) {
            EntityTypes.LEASH_KNOT = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.LEASH_KNOT)
                            .build();
        }
        if (EntityTypes.LIGHTNING_BOLT == null) {
            EntityTypes.LIGHTNING_BOLT = AllayEntityType
                            .builder(EntityLightningBoltImpl.class)
                            .vanillaEntity(EntityId.LIGHTNING_BOLT)
                            .build();
        }
        if (EntityTypes.LINGERING_POTION == null) {
            EntityTypes.LINGERING_POTION = AllayEntityType
                            .builder(EntityLingeringPotionImpl.class)
                            .vanillaEntity(EntityId.LINGERING_POTION)
                            .build();
        }
        if (EntityTypes.LLAMA == null) {
            EntityTypes.LLAMA = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.LLAMA)
                            .build();
        }
        if (EntityTypes.LLAMA_SPIT == null) {
            EntityTypes.LLAMA_SPIT = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.LLAMA_SPIT)
                            .build();
        }
        if (EntityTypes.MAGMA_CUBE == null) {
            EntityTypes.MAGMA_CUBE = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.MAGMA_CUBE)
                            .build();
        }
        if (EntityTypes.MINECART == null) {
            EntityTypes.MINECART = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.MINECART)
                            .build();
        }
        if (EntityTypes.MOOSHROOM == null) {
            EntityTypes.MOOSHROOM = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.MOOSHROOM)
                            .build();
        }
        if (EntityTypes.MULE == null) {
            EntityTypes.MULE = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.MULE)
                            .build();
        }
        if (EntityTypes.NAUTILUS == null) {
            EntityTypes.NAUTILUS = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.NAUTILUS)
                            .build();
        }
        if (EntityTypes.NPC == null) {
            EntityTypes.NPC = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.NPC)
                            .build();
        }
        if (EntityTypes.OCELOT == null) {
            EntityTypes.OCELOT = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.OCELOT)
                            .build();
        }
        if (EntityTypes.OMINOUS_ITEM_SPAWNER == null) {
            EntityTypes.OMINOUS_ITEM_SPAWNER = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.OMINOUS_ITEM_SPAWNER)
                            .build();
        }
        if (EntityTypes.PAINTING == null) {
            EntityTypes.PAINTING = AllayEntityType
                            .builder(EntityPaintingImpl.class)
                            .vanillaEntity(EntityId.PAINTING)
                            .build();
        }
        if (EntityTypes.PANDA == null) {
            EntityTypes.PANDA = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.PANDA)
                            .build();
        }
        if (EntityTypes.PARCHED == null) {
            EntityTypes.PARCHED = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.PARCHED)
                            .build();
        }
        if (EntityTypes.PARROT == null) {
            EntityTypes.PARROT = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.PARROT)
                            .build();
        }
        if (EntityTypes.PHANTOM == null) {
            EntityTypes.PHANTOM = AllayEntityType
                            .builder(EntityPhantomImpl.class)
                            .vanillaEntity(EntityId.PHANTOM)
                            .build();
        }
        if (EntityTypes.PIG == null) {
            EntityTypes.PIG = AllayEntityType
                            .builder(EntityPigImpl.class)
                            .vanillaEntity(EntityId.PIG)
                            .build();
        }
        if (EntityTypes.PIGLIN == null) {
            EntityTypes.PIGLIN = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.PIGLIN)
                            .build();
        }
        if (EntityTypes.PIGLIN_BRUTE == null) {
            EntityTypes.PIGLIN_BRUTE = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.PIGLIN_BRUTE)
                            .build();
        }
        if (EntityTypes.PILLAGER == null) {
            EntityTypes.PILLAGER = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.PILLAGER)
                            .build();
        }
        if (EntityTypes.PLAYER == null) {
            EntityTypes.PLAYER = AllayEntityType
                            .builder(EntityPlayerImpl.class)
                            .vanillaEntity(EntityId.PLAYER)
                            .build();
        }
        if (EntityTypes.POLAR_BEAR == null) {
            EntityTypes.POLAR_BEAR = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.POLAR_BEAR)
                            .build();
        }
        if (EntityTypes.PUFFERFISH == null) {
            EntityTypes.PUFFERFISH = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.PUFFERFISH)
                            .build();
        }
        if (EntityTypes.RABBIT == null) {
            EntityTypes.RABBIT = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.RABBIT)
                            .build();
        }
        if (EntityTypes.RAVAGER == null) {
            EntityTypes.RAVAGER = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.RAVAGER)
                            .build();
        }
        if (EntityTypes.SALMON == null) {
            EntityTypes.SALMON = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.SALMON)
                            .build();
        }
        if (EntityTypes.SHEEP == null) {
            EntityTypes.SHEEP = AllayEntityType
                            .builder(EntitySheepImpl.class)
                            .vanillaEntity(EntityId.SHEEP)
                            .build();
        }
        if (EntityTypes.SHULKER == null) {
            EntityTypes.SHULKER = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.SHULKER)
                            .build();
        }
        if (EntityTypes.SHULKER_BULLET == null) {
            EntityTypes.SHULKER_BULLET = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.SHULKER_BULLET)
                            .build();
        }
        if (EntityTypes.SILVERFISH == null) {
            EntityTypes.SILVERFISH = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.SILVERFISH)
                            .build();
        }
        if (EntityTypes.SKELETON == null) {
            EntityTypes.SKELETON = AllayEntityType
                            .builder(EntitySkeletonImpl.class)
                            .vanillaEntity(EntityId.SKELETON)
                            .build();
        }
        if (EntityTypes.SKELETON_HORSE == null) {
            EntityTypes.SKELETON_HORSE = AllayEntityType
                            .builder(EntitySkeletonHorseImpl.class)
                            .vanillaEntity(EntityId.SKELETON_HORSE)
                            .build();
        }
        if (EntityTypes.SLIME == null) {
            EntityTypes.SLIME = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.SLIME)
                            .build();
        }
        if (EntityTypes.SMALL_FIREBALL == null) {
            EntityTypes.SMALL_FIREBALL = AllayEntityType
                            .builder(EntitySmallFireballImpl.class)
                            .vanillaEntity(EntityId.SMALL_FIREBALL)
                            .build();
        }
        if (EntityTypes.SNIFFER == null) {
            EntityTypes.SNIFFER = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.SNIFFER)
                            .build();
        }
        if (EntityTypes.SNOW_GOLEM == null) {
            EntityTypes.SNOW_GOLEM = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.SNOW_GOLEM)
                            .build();
        }
        if (EntityTypes.SNOWBALL == null) {
            EntityTypes.SNOWBALL = AllayEntityType
                            .builder(EntitySnowballImpl.class)
                            .vanillaEntity(EntityId.SNOWBALL)
                            .build();
        }
        if (EntityTypes.SPIDER == null) {
            EntityTypes.SPIDER = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.SPIDER)
                            .build();
        }
        if (EntityTypes.SPLASH_POTION == null) {
            EntityTypes.SPLASH_POTION = AllayEntityType
                            .builder(EntitySplashPotionImpl.class)
                            .vanillaEntity(EntityId.SPLASH_POTION)
                            .build();
        }
        if (EntityTypes.SQUID == null) {
            EntityTypes.SQUID = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.SQUID)
                            .build();
        }
        if (EntityTypes.STRAY == null) {
            EntityTypes.STRAY = AllayEntityType
                            .builder(EntityStrayImpl.class)
                            .vanillaEntity(EntityId.STRAY)
                            .build();
        }
        if (EntityTypes.STRIDER == null) {
            EntityTypes.STRIDER = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.STRIDER)
                            .build();
        }
        if (EntityTypes.SULFUR_CUBE == null) {
            EntityTypes.SULFUR_CUBE = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.SULFUR_CUBE)
                            .build();
        }
        if (EntityTypes.TADPOLE == null) {
            EntityTypes.TADPOLE = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.TADPOLE)
                            .build();
        }
        if (EntityTypes.THROWN_TRIDENT == null) {
            EntityTypes.THROWN_TRIDENT = AllayEntityType
                            .builder(EntityThrownTridentImpl.class)
                            .vanillaEntity(EntityId.THROWN_TRIDENT)
                            .build();
        }
        if (EntityTypes.TNT == null) {
            EntityTypes.TNT = AllayEntityType
                            .builder(EntityTntImpl.class)
                            .vanillaEntity(EntityId.TNT)
                            .build();
        }
        if (EntityTypes.TNT_MINECART == null) {
            EntityTypes.TNT_MINECART = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.TNT_MINECART)
                            .build();
        }
        if (EntityTypes.TRADER_LLAMA == null) {
            EntityTypes.TRADER_LLAMA = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.TRADER_LLAMA)
                            .build();
        }
        if (EntityTypes.TRIPOD_CAMERA == null) {
            EntityTypes.TRIPOD_CAMERA = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.TRIPOD_CAMERA)
                            .build();
        }
        if (EntityTypes.TROPICALFISH == null) {
            EntityTypes.TROPICALFISH = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.TROPICALFISH)
                            .build();
        }
        if (EntityTypes.TURTLE == null) {
            EntityTypes.TURTLE = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.TURTLE)
                            .build();
        }
        if (EntityTypes.VEX == null) {
            EntityTypes.VEX = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.VEX)
                            .build();
        }
        if (EntityTypes.VILLAGER == null) {
            EntityTypes.VILLAGER = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.VILLAGER)
                            .build();
        }
        if (EntityTypes.VILLAGER_V2 == null) {
            EntityTypes.VILLAGER_V2 = AllayEntityType
                            .builder(EntityVillagerV2Impl.class)
                            .vanillaEntity(EntityId.VILLAGER_V2)
                            .addComponent(EntityBabyComponentImpl::new, EntityBabyComponentImpl.class)
                            .build();
        }
        if (EntityTypes.VINDICATOR == null) {
            EntityTypes.VINDICATOR = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.VINDICATOR)
                            .build();
        }
        if (EntityTypes.WANDERING_TRADER == null) {
            EntityTypes.WANDERING_TRADER = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.WANDERING_TRADER)
                            .build();
        }
        if (EntityTypes.WARDEN == null) {
            EntityTypes.WARDEN = AllayEntityType
                            .builder(EntityWardenImpl.class)
                            .vanillaEntity(EntityId.WARDEN)
                            .build();
        }
        if (EntityTypes.WIND_CHARGE_PROJECTILE == null) {
            EntityTypes.WIND_CHARGE_PROJECTILE = AllayEntityType
                            .builder(EntityWindChargeProjectileImpl.class)
                            .vanillaEntity(EntityId.WIND_CHARGE_PROJECTILE)
                            .build();
        }
        if (EntityTypes.WITCH == null) {
            EntityTypes.WITCH = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.WITCH)
                            .build();
        }
        if (EntityTypes.WITHER == null) {
            EntityTypes.WITHER = AllayEntityType
                            .builder(EntityWitherImpl.class)
                            .vanillaEntity(EntityId.WITHER)
                            .build();
        }
        if (EntityTypes.WITHER_SKELETON == null) {
            EntityTypes.WITHER_SKELETON = AllayEntityType
                            .builder(EntityWitherSkeletonImpl.class)
                            .vanillaEntity(EntityId.WITHER_SKELETON)
                            .build();
        }
        if (EntityTypes.WITHER_SKULL == null) {
            EntityTypes.WITHER_SKULL = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.WITHER_SKULL)
                            .build();
        }
        if (EntityTypes.WITHER_SKULL_DANGEROUS == null) {
            EntityTypes.WITHER_SKULL_DANGEROUS = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.WITHER_SKULL_DANGEROUS)
                            .build();
        }
        if (EntityTypes.WOLF == null) {
            EntityTypes.WOLF = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.WOLF)
                            .build();
        }
        if (EntityTypes.XP_BOTTLE == null) {
            EntityTypes.XP_BOTTLE = AllayEntityType
                            .builder(EntityXpBottleImpl.class)
                            .vanillaEntity(EntityId.XP_BOTTLE)
                            .build();
        }
        if (EntityTypes.XP_ORB == null) {
            EntityTypes.XP_ORB = AllayEntityType
                            .builder(EntityXpOrbImpl.class)
                            .vanillaEntity(EntityId.XP_ORB)
                            .build();
        }
        if (EntityTypes.ZOGLIN == null) {
            EntityTypes.ZOGLIN = AllayEntityType
                            .builder(EntityZoglinImpl.class)
                            .vanillaEntity(EntityId.ZOGLIN)
                            .build();
        }
        if (EntityTypes.ZOMBIE == null) {
            EntityTypes.ZOMBIE = AllayEntityType
                            .builder(EntityZombieImpl.class)
                            .vanillaEntity(EntityId.ZOMBIE)
                            .build();
        }
        if (EntityTypes.ZOMBIE_HORSE == null) {
            EntityTypes.ZOMBIE_HORSE = AllayEntityType
                            .builder(EntityZombieHorseImpl.class)
                            .vanillaEntity(EntityId.ZOMBIE_HORSE)
                            .build();
        }
        if (EntityTypes.ZOMBIE_NAUTILUS == null) {
            EntityTypes.ZOMBIE_NAUTILUS = AllayEntityType
                            .builder()
                            .vanillaEntity(EntityId.ZOMBIE_NAUTILUS)
                            .build();
        }
        if (EntityTypes.ZOMBIE_PIGMAN == null) {
            EntityTypes.ZOMBIE_PIGMAN = AllayEntityType
                            .builder(EntityZombiePigmanImpl.class)
                            .vanillaEntity(EntityId.ZOMBIE_PIGMAN)
                            .build();
        }
        if (EntityTypes.ZOMBIE_VILLAGER == null) {
            EntityTypes.ZOMBIE_VILLAGER = AllayEntityType
                            .builder(EntityZombieVillagerImpl.class)
                            .vanillaEntity(EntityId.ZOMBIE_VILLAGER)
                            .build();
        }
        if (EntityTypes.ZOMBIE_VILLAGER_V2 == null) {
            EntityTypes.ZOMBIE_VILLAGER_V2 = AllayEntityType
                            .builder(EntityZombieVillagerV2Impl.class)
                            .vanillaEntity(EntityId.ZOMBIE_VILLAGER_V2)
                            .build();
        }
    }

    /**
     * Creates typed skeleton-family entities that preserve their public API
     * interfaces while adding living, undead, physics, and ranged AI components.
     */
    private static void initSkeletonFamilyTypes() {
        if (EntityTypes.SKELETON != null
                && EntityTypes.STRAY != null
                && EntityTypes.BOGGED != null
                && EntityTypes.WITHER_SKELETON != null) {
            return;
        }
        var types = SkeletonFamilyTypeFactory.createTypes();
        if (EntityTypes.SKELETON == null) {
            EntityTypes.SKELETON = types.skeleton();
        }
        if (EntityTypes.STRAY == null) {
            EntityTypes.STRAY = types.stray();
        }
        if (EntityTypes.BOGGED == null) {
            EntityTypes.BOGGED = types.bogged();
        }
        if (EntityTypes.WITHER_SKELETON == null) {
            EntityTypes.WITHER_SKELETON = types.witherSkeleton();
        }
    }

    /**
     * Assigns three-dimensional AI to aquatic and aerial mob references that
     * specialized registration leaves unset. Each assignment preserves any
     * existing type and selects only the species behavior supported here.
     */
    private static void initAmbientSpatialTypes() {
        if (EntityTypes.ALLAY == null) {
            EntityTypes.ALLAY = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.ALLAY, AmbientLandMobTypeFactory.SpatialDomain.AERIAL,
                    20, 0.10f, 10, 5, 130);
        }
        if (EntityTypes.AXOLOTL == null) {
            EntityTypes.AXOLOTL = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.AXOLOTL, AmbientLandMobTypeFactory.SpatialDomain.AQUATIC,
                    14, 0.10f, 8, 3, 110);
        }
        if (EntityTypes.BAT == null) {
            EntityTypes.BAT = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.BAT, AmbientLandMobTypeFactory.SpatialDomain.AERIAL,
                    AmbientLandMobTypeFactory.SpatialProfile.BAT,
                    6, 0.07f, 8, 4, 150);
        }
        if (EntityTypes.BEE == null) {
            EntityTypes.BEE = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.BEE, AmbientLandMobTypeFactory.SpatialDomain.AERIAL,
                    10, 0.12f, 12, 5, 95);
        }
        if (EntityTypes.BLAZE == null) {
            EntityTypes.BLAZE = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.BLAZE, AmbientLandMobTypeFactory.SpatialDomain.AERIAL,
                    20, 0.10f, 9, 4, 120);
        }
        if (EntityTypes.COD == null) {
            EntityTypes.COD = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.COD, AmbientLandMobTypeFactory.SpatialDomain.AQUATIC,
                    3, 0.10f, 8, 3, 80);
        }
        if (EntityTypes.DOLPHIN == null) {
            EntityTypes.DOLPHIN = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.DOLPHIN, AmbientLandMobTypeFactory.SpatialDomain.AQUATIC,
                    10, 0.14f, 12, 4, 100);
        }
        if (EntityTypes.ELDER_GUARDIAN == null) {
            EntityTypes.ELDER_GUARDIAN = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.ELDER_GUARDIAN, AmbientLandMobTypeFactory.SpatialDomain.AQUATIC,
                    AmbientLandMobTypeFactory.SpatialProfile.ELDER_GUARDIAN,
                    80, 0.08f, 10, 3, 150);
        }
        if (EntityTypes.GHAST == null) {
            EntityTypes.GHAST = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.GHAST, AmbientLandMobTypeFactory.SpatialDomain.AERIAL,
                    AmbientLandMobTypeFactory.SpatialProfile.GHAST,
                    10, 0.08f, 14, 7, 160);
        }
        if (EntityTypes.GLOW_SQUID == null) {
            EntityTypes.GLOW_SQUID = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.GLOW_SQUID, AmbientLandMobTypeFactory.SpatialDomain.AQUATIC,
                    10, 0.08f, 7, 3, 140);
        }
        if (EntityTypes.GUARDIAN == null) {
            EntityTypes.GUARDIAN = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.GUARDIAN, AmbientLandMobTypeFactory.SpatialDomain.AQUATIC,
                    AmbientLandMobTypeFactory.SpatialProfile.GUARDIAN,
                    30, 0.09f, 9, 3, 130);
        }
        if (EntityTypes.HAPPY_GHAST == null) {
            EntityTypes.HAPPY_GHAST = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.HAPPY_GHAST, AmbientLandMobTypeFactory.SpatialDomain.AERIAL,
                    40, 0.08f, 12, 5, 150);
        }
        if (EntityTypes.NAUTILUS == null) {
            EntityTypes.NAUTILUS = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.NAUTILUS, AmbientLandMobTypeFactory.SpatialDomain.AQUATIC,
                    15, 0.09f, 8, 3, 120);
        }
        if (EntityTypes.PARROT == null) {
            EntityTypes.PARROT = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.PARROT, AmbientLandMobTypeFactory.SpatialDomain.AERIAL,
                    6, 0.11f, 8, 4, 100);
        }
        if (EntityTypes.PHANTOM == null) {
            EntityTypes.PHANTOM = AmbientLandMobTypeFactory.createPhantom();
        }
        if (EntityTypes.PUFFERFISH == null) {
            EntityTypes.PUFFERFISH = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.PUFFERFISH, AmbientLandMobTypeFactory.SpatialDomain.AQUATIC,
                    3, 0.07f, 6, 2, 140);
        }
        if (EntityTypes.SALMON == null) {
            EntityTypes.SALMON = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.SALMON, AmbientLandMobTypeFactory.SpatialDomain.AQUATIC,
                    3, 0.11f, 8, 3, 85);
        }
        if (EntityTypes.SQUID == null) {
            EntityTypes.SQUID = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.SQUID, AmbientLandMobTypeFactory.SpatialDomain.AQUATIC,
                    10, 0.08f, 7, 3, 140);
        }
        if (EntityTypes.TROPICALFISH == null) {
            EntityTypes.TROPICALFISH = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.TROPICALFISH, AmbientLandMobTypeFactory.SpatialDomain.AQUATIC,
                    3, 0.10f, 6, 2, 80);
        }
        if (EntityTypes.TADPOLE == null) {
            EntityTypes.TADPOLE = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.TADPOLE, AmbientLandMobTypeFactory.SpatialDomain.AQUATIC,
                    6, 0.08f, 5, 2, 120);
        }
        if (EntityTypes.VEX == null) {
            EntityTypes.VEX = AmbientLandMobTypeFactory.createSpatial(
                    EntityId.VEX, AmbientLandMobTypeFactory.SpatialDomain.AERIAL,
                    14, 0.13f, 9, 5, 100);
        }
    }

    /**
     * Assigns ambient AI only to generic land-mob references that have no specialized registration.
     * Each profile creates a fresh component-backed type, while already initialized types retain their existing
     * component set, behavior group, and public entity implementation.
     */
    private static void initAmbientLandMobTypes() {
        if (EntityTypes.ARMADILLO == null) {
            EntityTypes.ARMADILLO = AmbientLandMobTypeFactory.create(EntityId.ARMADILLO, AmbientLandMobTypeFactory.Profile.ARMADILLO);
        }
        if (EntityTypes.CAT == null) {
            EntityTypes.CAT = AmbientLandMobTypeFactory.create(EntityId.CAT, AmbientLandMobTypeFactory.Profile.CAT);
        }
        if (EntityTypes.FOX == null) {
            EntityTypes.FOX = AmbientLandMobTypeFactory.create(EntityId.FOX, AmbientLandMobTypeFactory.Profile.FOX);
        }
        if (EntityTypes.MOOSHROOM == null) {
            EntityTypes.MOOSHROOM = AmbientLandMobTypeFactory.create(EntityId.MOOSHROOM, AmbientLandMobTypeFactory.Profile.MOOSHROOM);
        }
        if (EntityTypes.OCELOT == null) {
            EntityTypes.OCELOT = AmbientLandMobTypeFactory.create(EntityId.OCELOT, AmbientLandMobTypeFactory.Profile.OCELOT);
        }
        if (EntityTypes.RABBIT == null) {
            EntityTypes.RABBIT = AmbientLandMobTypeFactory.create(EntityId.RABBIT, AmbientLandMobTypeFactory.Profile.RABBIT);
        }
        if (EntityTypes.SNIFFER == null) {
            EntityTypes.SNIFFER = AmbientLandMobTypeFactory.create(EntityId.SNIFFER, AmbientLandMobTypeFactory.Profile.SNIFFER);
        }
        if (EntityTypes.ENDERMAN == null) {
            EntityTypes.ENDERMAN = AmbientLandMobTypeFactory.create(EntityId.ENDERMAN, AmbientLandMobTypeFactory.Profile.ENDERMAN);
        }
        if (EntityTypes.GOAT == null) {
            EntityTypes.GOAT = AmbientLandMobTypeFactory.create(EntityId.GOAT, AmbientLandMobTypeFactory.Profile.GOAT);
        }
        if (EntityTypes.PANDA == null) {
            EntityTypes.PANDA = AmbientLandMobTypeFactory.create(EntityId.PANDA, AmbientLandMobTypeFactory.Profile.PANDA);
        }
        if (EntityTypes.PIGLIN == null) {
            EntityTypes.PIGLIN = AmbientLandMobTypeFactory.create(EntityId.PIGLIN, AmbientLandMobTypeFactory.Profile.PIGLIN);
        }
        if (EntityTypes.POLAR_BEAR == null) {
            EntityTypes.POLAR_BEAR = AmbientLandMobTypeFactory.create(EntityId.POLAR_BEAR, AmbientLandMobTypeFactory.Profile.POLAR_BEAR);
        }
        if (EntityTypes.SPIDER == null) {
            EntityTypes.SPIDER = AmbientLandMobTypeFactory.create(EntityId.SPIDER, AmbientLandMobTypeFactory.Profile.SPIDER);
        }
        if (EntityTypes.WOLF == null) {
            EntityTypes.WOLF = AmbientLandMobTypeFactory.create(EntityId.WOLF, AmbientLandMobTypeFactory.Profile.WOLF);
        }
        if (EntityTypes.CAMEL_HUSK == null) {
            EntityTypes.CAMEL_HUSK = AmbientLandMobTypeFactory.create(EntityId.CAMEL_HUSK, AmbientLandMobTypeFactory.Profile.CAMEL_HUSK);
        }
        if (EntityTypes.CAVE_SPIDER == null) {
            EntityTypes.CAVE_SPIDER = AmbientLandMobTypeFactory.create(EntityId.CAVE_SPIDER, AmbientLandMobTypeFactory.Profile.CAVE_SPIDER);
        }
        if (EntityTypes.CREEPER == null) {
            EntityTypes.CREEPER = AmbientLandMobTypeFactory.create(EntityId.CREEPER, AmbientLandMobTypeFactory.Profile.CREEPER);
        }
        if (EntityTypes.ENDERMITE == null) {
            EntityTypes.ENDERMITE = AmbientLandMobTypeFactory.create(EntityId.ENDERMITE, AmbientLandMobTypeFactory.Profile.ENDERMITE);
        }
        if (EntityTypes.EVOCATION_ILLAGER == null) {
            EntityTypes.EVOCATION_ILLAGER = AmbientLandMobTypeFactory.create(EntityId.EVOCATION_ILLAGER, AmbientLandMobTypeFactory.Profile.EVOKER);
        }
        if (EntityTypes.HOGLIN == null) {
            EntityTypes.HOGLIN = AmbientLandMobTypeFactory.create(EntityId.HOGLIN, AmbientLandMobTypeFactory.Profile.HOGLIN);
        }
        if (EntityTypes.PARCHED == null) {
            EntityTypes.PARCHED = AmbientLandMobTypeFactory.create(EntityId.PARCHED, AmbientLandMobTypeFactory.Profile.PARCHED);
        }
        if (EntityTypes.PIGLIN_BRUTE == null) {
            EntityTypes.PIGLIN_BRUTE = AmbientLandMobTypeFactory.create(EntityId.PIGLIN_BRUTE, AmbientLandMobTypeFactory.Profile.PIGLIN_BRUTE);
        }
        if (EntityTypes.PILLAGER == null) {
            EntityTypes.PILLAGER = AmbientLandMobTypeFactory.create(EntityId.PILLAGER, AmbientLandMobTypeFactory.Profile.PILLAGER);
        }
        if (EntityTypes.RAVAGER == null) {
            EntityTypes.RAVAGER = AmbientLandMobTypeFactory.create(EntityId.RAVAGER, AmbientLandMobTypeFactory.Profile.RAVAGER);
        }
        if (EntityTypes.SILVERFISH == null) {
            EntityTypes.SILVERFISH = AmbientLandMobTypeFactory.create(EntityId.SILVERFISH, AmbientLandMobTypeFactory.Profile.SILVERFISH);
        }
        if (EntityTypes.VINDICATOR == null) {
            EntityTypes.VINDICATOR = AmbientLandMobTypeFactory.create(EntityId.VINDICATOR, AmbientLandMobTypeFactory.Profile.VINDICATOR);
        }
        if (EntityTypes.WITCH == null) {
            EntityTypes.WITCH = AmbientLandMobTypeFactory.create(EntityId.WITCH, AmbientLandMobTypeFactory.Profile.WITCH);
        }
        if (EntityTypes.COPPER_GOLEM == null) {
            EntityTypes.COPPER_GOLEM = AmbientLandMobTypeFactory.create(EntityId.COPPER_GOLEM, AmbientLandMobTypeFactory.Profile.COPPER_GOLEM);
        }
        if (EntityTypes.IRON_GOLEM == null) {
            EntityTypes.IRON_GOLEM = AmbientLandMobTypeFactory.create(EntityId.IRON_GOLEM, AmbientLandMobTypeFactory.Profile.IRON_GOLEM);
        }
        if (EntityTypes.SNOW_GOLEM == null) {
            EntityTypes.SNOW_GOLEM = AmbientLandMobTypeFactory.create(EntityId.SNOW_GOLEM, AmbientLandMobTypeFactory.Profile.SNOW_GOLEM);
        }
        if (EntityTypes.VILLAGER == null) {
            EntityTypes.VILLAGER = AmbientLandMobTypeFactory.create(EntityId.VILLAGER, AmbientLandMobTypeFactory.Profile.VILLAGER);
        }
        if (EntityTypes.WANDERING_TRADER == null) {
            EntityTypes.WANDERING_TRADER = AmbientLandMobTypeFactory.create(EntityId.WANDERING_TRADER, AmbientLandMobTypeFactory.Profile.WANDERING_TRADER);
        }
    }
}
