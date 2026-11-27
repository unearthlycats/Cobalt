package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.pdc.PersistentDataContainer;
import org.allaymc.api.pdc.PersistentDataType;
import org.allaymc.api.player.Player;
import org.allaymc.api.utils.identifier.Identifier;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.allaymc.api.world.physics.EntityPhysicsEngine;
import org.joml.primitives.AABBdc;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code WolfTargetSensorTest} verifies owner retaliation and owner-directed defense targeting.
 */
class WolfTargetSensorTest {

    /**
     * Selects a nearby non-skeleton entity recently damaged by the Wolf's owner.
     * Owner-directed defense takes precedence over passive skeleton prey selection.
     */
    @Test
    void selectsRecentOwnerAttackVictim() {
        var fixture = new Fixture();
        var victim = mock(EntityLiving.class);
        doReturn(EntityTypes.COW).when(victim).getEntityType();
        when(victim.getRuntimeId()).thenReturn(81L);
        when(victim.getDimension()).thenReturn(fixture.dimension);
        when(victim.getLocation()).thenReturn(new Location3d(4, 0, 0, fixture.dimension));
        when(victim.getEyeHeight()).thenReturn(1.0);
        when(victim.isDead()).thenReturn(false);
        when(victim.getTick()).thenReturn(50L);
        when(victim.getLastDamageTime()).thenReturn(45L);
        when(victim.getLastDamage()).thenReturn(DamageContainer.entityAttack(fixture.owner, 2.0f));
        when(fixture.physics.computeCollidingEntities(any(AABBdc.class))).thenReturn(List.of(victim));

        new WolfTargetSensor().sense(fixture.wolf);

        verify(fixture.memory).put(MemoryTypes.ATTACK_TARGET, 81L);
    }

    /**
     * Retaliates against an entity that recently hurt the owner even when Wolf and owner tick counts differ.
     * The damage window must use the victim's clock rather than comparing unrelated entity-local timestamps.
     */
    @Test
    void ownerRetaliationUsesOwnersTickClock() {
        var fixture = new Fixture();
        var attacker = mock(EntityLiving.class);
        doReturn(EntityTypes.ZOMBIE).when(attacker).getEntityType();
        when(fixture.wolf.getTick()).thenReturn(5L);
        when(fixture.owner.getTick()).thenReturn(1_000L);
        when(fixture.owner.getLastDamageTime()).thenReturn(995L);
        when(fixture.owner.getLastDamage()).thenReturn(DamageContainer.entityAttack(attacker, 2.0f));
        when(attacker.getRuntimeId()).thenReturn(82L);
        when(attacker.getDimension()).thenReturn(fixture.dimension);
        when(attacker.getLocation()).thenReturn(new Location3d(3, 0, 0, fixture.dimension));
        when(attacker.isDead()).thenReturn(false);

        new WolfTargetSensor().sense(fixture.wolf);

        verify(fixture.memory).put(MemoryTypes.ATTACK_TARGET, 82L);
    }

    /**
     * {@code Fixture} connects a mocked Wolf, online owner, persistent owner key, and local entity index.
     */
    private static class Fixture {
        /**
         * Shared dimension for the Wolf, owner, and sensed targets.
         */
        private final Dimension dimension = mock(Dimension.class);
        /**
         * Entity manager returning the physics candidate index.
         */
        private final EntityManager manager = mock(EntityManager.class);
        /**
         * Local spatial index used for owner-attack victim discovery.
         */
        private final EntityPhysicsEngine physics = mock(EntityPhysicsEngine.class);
        /**
         * Sensor output storage for the selected combat target.
         */
        private final MemoryStorage memory = mock(MemoryStorage.class);
        /**
         * Intelligent Wolf under observation.
         */
        private final EntityIntelligent wolf = mock(EntityIntelligent.class);
        /**
         * Persistent tame owner identity stored on the Wolf.
         */
        private final PersistentDataContainer persistentData = mock(PersistentDataContainer.class);
        /**
         * Server player entry resolving to the online owner entity.
         */
        private final Player controller = mock(Player.class);
        /**
         * Controlled entity whose damage can trigger Wolf defense.
         */
        private final EntityPlayer owner = mock(EntityPlayer.class);
        /**
         * Stable UUID used to link the stored owner key with the controlled entity.
         */
        private final UUID ownerUuid = UUID.randomUUID();

        /**
         * Binds the Wolf and online owner to one dimension and provides a valid persistent owner mapping.
         */
        private Fixture() {
            doReturn(EntityTypes.WOLF).when(wolf).getEntityType();
            when(wolf.getDimension()).thenReturn(dimension);
            when(wolf.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
            when(wolf.getEyeHeight()).thenReturn(1.0);
            when(wolf.getMemoryStorage()).thenReturn(memory);
            when(wolf.getPersistentDataContainer()).thenReturn(persistentData);
            when(persistentData.get(any(Identifier.class), eq(PersistentDataType.STRING)))
                    .thenReturn(ownerUuid.toString());
            when(dimension.getPlayers()).thenReturn(Set.of(controller));
            when(controller.getControlledEntity()).thenReturn(owner);
            when(owner.getUniqueId()).thenReturn(ownerUuid);
            when(owner.getDimension()).thenReturn(dimension);
            when(owner.getLocation()).thenReturn(new Location3d(1, 0, 0, dimension));
            when(dimension.getEntityManager()).thenReturn(manager);
            when(manager.getPhysicsService()).thenReturn(physics);
        }
    }
}
