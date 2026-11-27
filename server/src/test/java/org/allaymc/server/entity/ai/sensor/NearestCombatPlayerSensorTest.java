package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.player.Player;
import org.allaymc.api.world.Dimension;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code NearestCombatPlayerSensorTest} verifies that hostile target acquisition excludes Creative players while
 * retaining valid nearby survival players from the same dimension.
 */
class NearestCombatPlayerSensorTest {

    /**
     * Keeps a farther survival player eligible when a nearer Creative player must remain a passive observation only.
     */
    @Test
    void creativePlayerDoesNotMaskSurvivalCombatTarget() {
        var dimension = mock(Dimension.class);
        var memory = mock(MemoryStorage.class);
        var mob = mock(EntityIntelligent.class);
        when(mob.getDimension()).thenReturn(dimension);
        when(mob.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(mob.getMemoryStorage()).thenReturn(memory);

        var creative = mock(EntityPlayer.class);
        when(creative.getGameMode()).thenReturn(GameMode.CREATIVE);
        when(creative.isDead()).thenReturn(false);
        when(creative.isPhantom()).thenReturn(false);
        when(creative.getLocation()).thenReturn(new Location3d(1, 0, 0, dimension));

        var survival = mock(EntityPlayer.class);
        when(survival.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(survival.isDead()).thenReturn(false);
        when(survival.isPhantom()).thenReturn(false);
        when(survival.getRuntimeId()).thenReturn(27L);
        when(survival.getLocation()).thenReturn(new Location3d(3, 0, 0, dimension));

        var creativeController = mock(Player.class);
        var survivalController = mock(Player.class);
        when(creativeController.getControlledEntity()).thenReturn(creative);
        when(survivalController.getControlledEntity()).thenReturn(survival);
        when(dimension.getPlayers()).thenReturn(Set.of(creativeController, survivalController));

        new NearestCombatPlayerSensor(12, 10).sense(mob);

        verify(memory).put(MemoryTypes.ATTACK_TARGET, 27L);
    }
}
