package de.laurinhummel.survivalfriend.events;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SaplingDroprateTest {
    @Test
    public void fortuneScalesChangedRatesAndRespectsEndpoints() {
        assertEquals(0, SaplingDroprate.fortuneChance(0, false, false, 3), 0);
        assertEquals(100, SaplingDroprate.fortuneChance(100, true, false, 3), 0);
        assertEquals(100, SaplingDroprate.fortuneChance(75, false, false, 3), 0);
        assertEquals(25, SaplingDroprate.fortuneChance(20, false, false, 1), 0);
        assertEquals(40, SaplingDroprate.fortuneChance(20, false, false, 3), 0);
        assertEquals(25, SaplingDroprate.fortuneChance(20, true, false, 2), 0);
        assertEquals(20, SaplingDroprate.fortuneChance(20, false, true, 3), 0);
        assertEquals(2.5, SaplingDroprate.fortuneChance(2.5, true, false, 0), 0);
    }

    @Test
    public void adjustedRatesPreserveVanillaSuccessesWhenIncreasingDrops() {
        assertEquals(100, SaplingDroprate.adjustedChance(20, 5, true), 0);
        assertEquals(100, SaplingDroprate.adjustedChance(100, 5, false), 0);
        assertEquals(0, SaplingDroprate.adjustedChance(0, 5, true), 0);
        assertEquals(0, SaplingDroprate.adjustedChance(0, 5, false), 0);
        assertEquals(20, SaplingDroprate.adjustedChance(20, 0, false), 0);
        assertEquals(0, SaplingDroprate.adjustedChance(5, 5, false), 0);

        for (double vanilla : new double[]{0, 2.5, 5, 10}) {
            for (double target : new double[]{0, 1, 2.5, 5, 20, 100}) {
                double retain = SaplingDroprate.adjustedChance(target, vanilla, true) / 100;
                double extra = SaplingDroprate.adjustedChance(target, vanilla, false) / 100;
                assertEquals(target, vanilla * retain + (100 - vanilla) * extra, 1e-10);
            }
        }
    }
}
