package com.kuronami.musicdiscmaker.audio.local;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import net.minecraft.server.MinecraftServer;

/**
 * 認可失敗した FETCH/CHECK の (player, hash) 単位クールダウンを固定する。
 * 正規の連続ダウンロード (成功) や別 hash の要求は間引かないことも併せて確かめる。
 */
class LocalAudioServerCooldownTest {

    private static final String HASH_A = "a".repeat(64);
    private static final String HASH_B = "b".repeat(64);

    private final List<Object> states = new ArrayList<>();

    @AfterEach
    void shutdownStates() throws Exception {
        for (final Object state : states) {
            final Field field = state.getClass().getDeclaredField("io");
            field.setAccessible(true);
            ((ExecutorService) field.get(state)).shutdownNow();
        }
        states.clear();
    }

    @Test
    void failureBlocksSameHashOnly() throws Exception {
        final Object state = newState();
        final UUID player = UUID.randomUUID();
        assertFalse(coolingDown(state, player, HASH_A));

        recordFailure(state, player, HASH_A);

        assertTrue(coolingDown(state, player, HASH_A));
        assertFalse(coolingDown(state, player, HASH_B));
        assertFalse(coolingDown(state, UUID.randomUUID(), HASH_A));
    }

    @Test
    void grantClearsCooldownImmediately() throws Exception {
        final Object state = newState();
        final UUID playerId = UUID.randomUUID();
        recordFailure(state, playerId, HASH_A);
        assertTrue(coolingDown(state, playerId, HASH_A));

        grant(state, playerWithUuid(playerId), HASH_A);

        // grant はクールダウン記録を消すため、直後の FETCH が missing で弾かれない。
        assertFalse(coolingDown(state, playerId, HASH_A));
        final Field grantsField = state.getClass().getDeclaredField("grants");
        grantsField.setAccessible(true);
        @SuppressWarnings("unchecked")
        final Map<UUID, Map<String, Long>> grants =
                (Map<UUID, Map<String, Long>>) grantsField.get(state);
        assertTrue(grants.get(playerId).containsKey(HASH_A));
    }

    @Test
    void failureExpiresAfterCooldown() throws Exception {
        final Object state = newState();
        final UUID player = UUID.randomUUID();
        recordFailure(state, player, HASH_A);
        assertTrue(coolingDown(state, player, HASH_A));

        Thread.sleep(600L);

        assertFalse(coolingDown(state, player, HASH_A));
    }

    @Test
    void failuresAreCappedPerPlayer() throws Exception {
        final Object state = newState();
        final UUID player = UUID.randomUUID();
        for (int i = 0; i < 70; i++) {
            recordFailure(state, player, String.format("%064x", i));
        }
        final Field field = state.getClass().getDeclaredField("fetchFailures");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        final Map<UUID, Map<String, Long>> failures =
                (Map<UUID, Map<String, Long>>) field.get(state);
        assertEquals(64, failures.get(player).size());
    }

    private Object newState() throws Exception {
        final Class<?> stateClass =
                Class.forName("com.kuronami.musicdiscmaker.audio.local.LocalAudioServer$State");
        final Constructor<?> constructor = stateClass.getDeclaredConstructor(MinecraftServer.class);
        constructor.setAccessible(true);
        final Object state = constructor.newInstance((Object) null);
        states.add(state);
        return state;
    }

    private static boolean coolingDown(Object state, UUID playerId, String hash) throws Exception {
        final Method method = LocalAudioServer.class.getDeclaredMethod("fetchCoolingDown",
                state.getClass(), UUID.class, String.class);
        method.setAccessible(true);
        return (Boolean) method.invoke(null, state, playerId, hash);
    }

    private static void recordFailure(Object state, UUID playerId, String hash) throws Exception {
        final Method method = LocalAudioServer.class.getDeclaredMethod("recordFetchFailure",
                state.getClass(), UUID.class, String.class);
        method.setAccessible(true);
        method.invoke(null, state, playerId, hash);
    }

    private static void grant(Object state, Object player, String hash) throws Exception {
        final Method method = LocalAudioServer.class.getDeclaredMethod("grant",
                state.getClass(), Class.forName("net.minecraft.server.level.ServerPlayer"), String.class);
        method.setAccessible(true);
        method.invoke(null, state, player, hash);
    }

    /** コンストラクタ無しで ServerPlayer を作り、getUUID が返す id を揃える。 */
    private static Object playerWithUuid(UUID id) throws Exception {
        // ServerPlayer のクラス初期化はレジストリを要求するため、先にブートストラップする (冪等)。
        // bootStrap は System.out/err を LoggedPrintStream で包み、後続テストのログが再帰するため戻す。
        final java.io.PrintStream origOut = System.out;
        final java.io.PrintStream origErr = System.err;
        try {
            Class.forName("net.minecraft.SharedConstants").getMethod("tryDetectVersion").invoke(null);
            Class.forName("net.minecraft.server.Bootstrap").getMethod("bootStrap").invoke(null);
        } finally {
            System.setOut(origOut);
            System.setErr(origErr);
        }
        final Class<?> playerClass = Class.forName("net.minecraft.server.level.ServerPlayer");
        final Field unsafeField = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        final Object unsafe = unsafeField.get(null);
        final Object player = unsafe.getClass().getMethod("allocateInstance", Class.class)
                .invoke(unsafe, playerClass);
        for (Class<?> type = playerClass; type != null; type = type.getSuperclass()) {
            for (final Field field : type.getDeclaredFields()) {
                if (field.getType() == UUID.class) {
                    field.setAccessible(true);
                    field.set(player, id);
                }
            }
        }
        for (Class<?> type = playerClass; type != null; type = type.getSuperclass()) {
            for (final Field field : type.getDeclaredFields()) {
                if (field.getType().getSimpleName().equals("GameProfile")) {
                    try {
                        final Object profile = field.getType()
                                .getConstructor(UUID.class, String.class)
                                .newInstance(id, "test");
                        field.setAccessible(true);
                        field.set(player, profile);
                    } catch (final Exception ignored) {
                        // uuid フィールド側で足りる版はここを飛ばす。
                    }
                }
            }
        }
        assertEquals(id, playerClass.getMethod("getUUID").invoke(player));
        return player;
    }
}
