package com.kuronami.musicdiscmaker.event;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * server 停止時に {@link ActiveDiscPersistence#clear} が静的参照と hydrate 済み集合を解放する。
 * MinecraftServer の実体は unit test では作れないため、server 参照なし (null) の一致分岐を検証する。
 */
class ActiveDiscPersistenceTest {

    @Test
    @SuppressWarnings("unchecked")
    void clearWithMatchingServerReleasesState() throws Exception {
        final Field serverField = ActiveDiscPersistence.class.getDeclaredField("server");
        serverField.setAccessible(true);
        final Field hydratedField = ActiveDiscPersistence.class.getDeclaredField("HYDRATED");
        hydratedField.setAccessible(true);
        final Set<Object> hydrated = (Set<Object>) hydratedField.get(null);

        serverField.set(null, null);
        hydrated.clear();
        hydrated.add(null);

        ActiveDiscPersistence.clear(null);

        assertNull(serverField.get(null));
        assertTrue(hydrated.isEmpty());
    }
}
