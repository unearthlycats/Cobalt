package org.allaymc.server.entity.type;

import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.world.Dimension;
import org.allaymc.server.entity.component.humanlike.EntityHumanLikeContainerHolderComponentImpl;
import org.allaymc.server.entity.component.player.EntityPlayerContainerHolderComponentImpl;
import org.allaymc.server.entity.impl.EntityImpl;
import org.allaymc.server.entity.impl.EntityPlayerImpl;
import org.allaymc.testutils.AllayTestExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;

/**
 * {@code PlayerEntityCreationTest} exercises registered player and mob factories
 * through their compiled component blueprints. It guards inherited owner-field
 * injection in inventory components, where static VarHandles previously failed
 * during entity construction before a player could join.
 */
@ExtendWith(AllayTestExtension.class)
class PlayerEntityCreationTest {

    /**
     * Creates a player and a zombie through {@code EntityType.createEntity} and
     * verifies their inherited inventory components are wired. This covers the
     * registered login factory and a non-player blueprint sharing the same field.
     */
    @Test
    void playerTypeShouldCreateAndWireContainerComponent() {
        var dimension = mock(Dimension.class);
        var initInfo = EntityInitInfo.builder().dimension(dimension).build();

        var player = (EntityPlayerImpl) EntityTypes.PLAYER.createEntity(initInfo);

        var containerComponent = player.getComponent(EntityPlayerContainerHolderComponentImpl.class);
        assertNotNull(containerComponent);
        assertSame(containerComponent, player.getContainerHolderComponent());

        var zombie = EntityTypes.ZOMBIE.createEntity(EntityInitInfo.builder().dimension(dimension).build());
        var zombieComponent = ((EntityImpl) zombie).getComponent(EntityHumanLikeContainerHolderComponentImpl.class);
        assertNotNull(zombieComponent);
    }
}
