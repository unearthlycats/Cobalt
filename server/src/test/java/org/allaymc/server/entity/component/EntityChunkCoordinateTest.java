package org.allaymc.server.entity.component;

import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.chunk.Chunk;
import org.allaymc.api.world.manager.ChunkManager;
import org.allaymc.testutils.AllayTestExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code EntityChunkCoordinateTest} checks that entity world helpers select
 * the same negative-side chunks as block and chunk-loader lookup. Correct
 * selection keeps initial viewer registration and loaded-chunk physics aligned
 * near negative chunk boundaries.
 */
@ExtendWith(AllayTestExtension.class)
class EntityChunkCoordinateTest {

    /**
     * Creates an entity just beyond two negative chunk boundaries. Its current
     * chunk and loaded-state queries must both use the floored containing
     * coordinates rather than truncating toward zero.
     */
    @Test
    void entityHelpersUseFloorBasedChunkCoordinates() {
        var dimension = mock(Dimension.class);
        var chunkManager = mock(ChunkManager.class);
        var chunk = mock(Chunk.class);
        when(dimension.getChunkManager()).thenReturn(chunkManager);
        when(chunkManager.getChunk(-2, -1)).thenReturn(chunk);
        when(chunkManager.isChunkLoaded(-2, -1)).thenReturn(true);

        var entity = EntityTypes.VILLAGER_V2.createEntity(
                EntityInitInfo.builder().dimension(dimension).pos(-16.1, 64, -0.1).build()
        );

        assertSame(chunk, entity.getCurrentChunk());
        assertTrue(entity.isCurrentChunkLoaded());
        verify(chunkManager).getChunk(-2, -1);
        verify(chunkManager).isChunkLoaded(-2, -1);
    }
}
