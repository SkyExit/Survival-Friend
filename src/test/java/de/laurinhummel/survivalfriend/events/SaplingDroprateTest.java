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
}
