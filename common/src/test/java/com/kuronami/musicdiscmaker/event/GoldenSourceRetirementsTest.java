package com.kuronami.musicdiscmaker.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import net.minecraft.core.BlockPos;

/** 撤去記録の空時応答と A -> B -> C の引継ぎ解決を固定する。 */
class GoldenSourceRetirementsTest {

    private static final BlockPos POS_A = new BlockPos(1, 64, 2);
    private static final BlockPos POS_B = new BlockPos(3, 64, 4);

    @Test
    void emptyQueriesReturnEmptySets() {
        final GoldenSourceRetirements retirements = new GoldenSourceRetirements();
        assertTrue(retirements.unclaimedAt(POS_A).isEmpty());
        assertTrue(retirements.removedAt(POS_A).isEmpty());
        assertTrue(retirements.predecessorsOf(UUID.randomUUID()).isEmpty());
    }

    @Test
    void predecessorChainResolvesThroughEveryGeneration() {
        final GoldenSourceRetirements retirements = new GoldenSourceRetirements();
        final UUID a = UUID.randomUUID();
        final UUID b = UUID.randomUUID();
        final UUID c = UUID.randomUUID();
        retirements.recordRemoval(a, POS_A);
        retirements.recordRemoval(b, POS_B);
        assertEquals(Set.of(a), retirements.unclaimedAt(POS_A));

        retirements.claimReplacement(a, b);
        assertTrue(retirements.unclaimedAt(POS_A).isEmpty());
        assertEquals(Set.of(a), retirements.predecessorsOf(b));

        retirements.claimReplacement(b, c);
        assertEquals(Set.of(a, b), retirements.predecessorsOf(c));
    }

    @Test
    void selfClaimAndForgetBehave() {
        final GoldenSourceRetirements retirements = new GoldenSourceRetirements();
        final UUID a = UUID.randomUUID();
        retirements.recordRemoval(a, POS_A);
        retirements.claimReplacement(a, a);
        assertEquals(Set.of(a), retirements.unclaimedAt(POS_A));
        assertTrue(retirements.predecessorsOf(a).isEmpty());

        retirements.forget(a);
        assertTrue(retirements.unclaimedAt(POS_A).isEmpty());
        assertTrue(retirements.removedAt(POS_A).isEmpty());
    }
}
