package de.laurinhummel.survivalfriend.events;

import org.bukkit.block.data.Rail;
import org.bukkit.entity.Entity;
import org.bukkit.util.Vector;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public class MinecartSpeedTest {
    private static Entity dummyEntity(String name) {
        return (Entity) Proxy.newProxyInstance(
                MinecartSpeedTest.class.getClassLoader(),
                new Class<?>[]{Entity.class},
                (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "toString" -> name;
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        default -> null;
                    };
                }
        );
    }

    @Test
    public void parsesNormalizesAndCyclesModes() {
        assertEquals(MinecartSpeed.Mode.OFF, MinecartSpeed.Mode.parseOrNull("off"));
        assertEquals(MinecartSpeed.Mode.OFF, MinecartSpeed.Mode.parseOrNull(" OFF "));
        assertEquals(MinecartSpeed.Mode.OFF, MinecartSpeed.Mode.parseOrNull(Boolean.FALSE));
        assertEquals(MinecartSpeed.Mode.ONLY_PLAYERS, MinecartSpeed.Mode.parseOrNull("only-players"));
        assertEquals(MinecartSpeed.Mode.ONLY_PLAYERS, MinecartSpeed.Mode.parseOrNull("ONLY_PLAYERS"));
        assertEquals(MinecartSpeed.Mode.ONLY_PLAYERS, MinecartSpeed.Mode.parseOrNull("Only Players"));
        assertEquals(MinecartSpeed.Mode.ALL, MinecartSpeed.Mode.parseOrNull("all"));
        assertEquals(MinecartSpeed.Mode.ALL, MinecartSpeed.Mode.parseOrNull(" ALL "));
        assertNull(MinecartSpeed.Mode.parseOrNull(Boolean.TRUE));
        assertNull(MinecartSpeed.Mode.parseOrNull(2));
        assertNull(MinecartSpeed.Mode.parseOrNull("fast"));

        assertEquals(MinecartSpeed.Mode.OFF, MinecartSpeed.Mode.parse("unknown"));
        assertEquals(MinecartSpeed.Mode.ONLY_PLAYERS, MinecartSpeed.Mode.OFF.next());
        assertEquals(MinecartSpeed.Mode.ALL, MinecartSpeed.Mode.ONLY_PLAYERS.next());
        assertEquals(MinecartSpeed.Mode.OFF, MinecartSpeed.Mode.ALL.next());
    }

    @Test
    public void computesTargetAndNormalSpeeds() {
        assertEquals(0.4, MinecartSpeed.targetMaxSpeed(1.00), 1e-9);
        assertEquals(1.0, MinecartSpeed.targetMaxSpeed(2.50), 1e-9);
        assertEquals(50.0, MinecartSpeed.targetMaxSpeed(999.0), 1e-9);
        assertEquals(0.004, MinecartSpeed.targetMaxSpeed(-5.0), 1e-9);
        assertEquals(0.4, MinecartSpeed.targetMaxSpeed(Double.NaN), 1e-9);

        assertEquals(0.4, MinecartSpeed.normalEffectiveMaxSpeed(false, false), 1e-9);
        assertEquals(0.2, MinecartSpeed.normalEffectiveMaxSpeed(true, false), 1e-9);
        assertEquals(0.2, MinecartSpeed.normalEffectiveMaxSpeed(false, true), 1e-9);
        assertEquals(0.15, MinecartSpeed.normalEffectiveMaxSpeed(true, true), 1e-9);

        // Custom world gamerule base speed (e.g. minecartMaxSpeed = 20 -> 1.0 b/t)
        assertEquals(1.0, MinecartSpeed.normalEffectiveMaxSpeed(1.0, false, false), 1e-9);
        assertEquals(0.5, MinecartSpeed.normalEffectiveMaxSpeed(1.0, true, false), 1e-9);
        assertEquals(0.5, MinecartSpeed.normalEffectiveMaxSpeed(1.0, false, true), 1e-9);
        assertEquals(0.375, MinecartSpeed.normalEffectiveMaxSpeed(1.0, true, true), 1e-9);
    }

    @Test
    public void sanitizesAccelerationMultiplierAndComputesBoostCaps() {
        assertEquals(0.0, MinecartSpeed.sanitizeAccelerationMultiplier(-1.0, 2.0), 1e-9);
        assertEquals(10.0, MinecartSpeed.sanitizeAccelerationMultiplier(25.0, 2.0), 1e-9);
        assertEquals(2.35, MinecartSpeed.sanitizeAccelerationMultiplier(2.346, 2.0), 1e-9);
        assertEquals(2.0, MinecartSpeed.sanitizeAccelerationMultiplier(Double.NaN, 2.0), 1e-9);

        // Standard physics caps at 2.0 b/t internally (occupied gets multiplied by 0.75 afterward)
        assertEquals(2.0, MinecartSpeed.effectiveBoostCap(4.8, false, false, false, true), 1e-9);
        assertEquals(2.0, MinecartSpeed.effectiveBoostCap(4.8, false, false, false, false), 1e-9);
        // Standard 3x occupied (1.2 b/t) needs pre-0.75 velocity of 1.6 b/t to reach 24 B/s
        assertEquals(1.6, MinecartSpeed.effectiveBoostCap(1.2, false, false, false, true), 1e-9);
        assertEquals(1.2, MinecartSpeed.effectiveBoostCap(1.2, false, false, false, false), 1e-9);

        // Experimental physics keeps full target cap scaled by water/powered minecart factors
        assertEquals(4.8, MinecartSpeed.effectiveBoostCap(4.8, false, false, true, true), 1e-9);
        assertEquals(2.4, MinecartSpeed.effectiveBoostCap(4.8, true, false, true, true), 1e-9);
        assertEquals(2.4, MinecartSpeed.effectiveBoostCap(4.8, false, true, true, true), 1e-9);
        assertEquals(1.8, MinecartSpeed.effectiveBoostCap(4.8, true, true, true, true), 1e-9);
    }

    @Test
    public void appliesPoweredRailBoostWithCapAndPreservesDirection() {
        Vector slow = new Vector(0.005, 0.0, 0.0);
        assertSame(slow, MinecartSpeed.applyPoweredRailBoost(slow, 12.0, 2.0, 2, 4.8));

        Vector moving = new Vector(0.3, -0.1, 0.4); // horiz = 0.5
        assertSame(moving, MinecartSpeed.applyPoweredRailBoost(moving, 1.0, 2.0, 2, 0.4));
        assertSame(moving, MinecartSpeed.applyPoweredRailBoost(moving, 12.0, 0.0, 2, 4.8));
        assertSame(moving, MinecartSpeed.applyPoweredRailBoost(moving, 12.0, 2.0, 0, 4.8));

        // 0.06 * (12 - 1) * 2.0 * 1 = 1.32 -> new horiz = 0.5 + 1.32 = 1.82
        Vector boostedOne = MinecartSpeed.applyPoweredRailBoost(moving, 12.0, 2.0, 1, 4.8);
        assertEquals(1.82, Math.hypot(boostedOne.getX(), boostedOne.getZ()), 1e-9);
        assertEquals(-0.1, boostedOne.getY(), 1e-9);
        assertEquals(0.3 / 0.5 * 1.82, boostedOne.getX(), 1e-9);
        assertEquals(0.4 / 0.5 * 1.82, boostedOne.getZ(), 1e-9);

        // Two powered rails clamp cleanly to velocityCap
        Vector boostedClamped = MinecartSpeed.applyPoweredRailBoost(new Vector(4.0, 0.0, 0.0), 12.0, 2.0, 2, 4.8);
        assertEquals(4.8, boostedClamped.getX(), 1e-9);
        assertEquals(0.0, boostedClamped.getZ(), 1e-9);

        // Already at cap -> no-op
        Vector atCap = new Vector(4.8, 0.0, 0.0);
        assertSame(atCap, MinecartSpeed.applyPoweredRailBoost(atCap, 12.0, 2.0, 2, 4.8));
    }

    @Test
    public void clampsHorizontalVelocityPreservingDirectionAndY() {
        Vector zero = new Vector(0, -0.1, 0);
        assertSame(zero, MinecartSpeed.clampHorizontalVelocity(zero, 0.4));

        Vector within = new Vector(0.2, 0.3, 0.2);
        assertSame(within, MinecartSpeed.clampHorizontalVelocity(within, 0.4));

        Vector fast = new Vector(3.0, -0.25, 4.0);
        Vector clamped = MinecartSpeed.clampHorizontalVelocity(fast, 0.4);
        assertEquals(0.24, clamped.getX(), 1e-9);
        assertEquals(-0.25, clamped.getY(), 1e-9);
        assertEquals(0.32, clamped.getZ(), 1e-9);
        assertEquals(0.4, Math.hypot(clamped.getX(), clamped.getZ()), 1e-9);

        Vector waterClamped = MinecartSpeed.clampHorizontalVelocity(new Vector(2.0, 0.0, 0.0), 0.2);
        assertEquals(0.2, waterClamped.getX(), 1e-9);
        assertEquals(0.0, waterClamped.getZ(), 1e-9);
    }

    @Test
    public void evaluatesEligibilityAcrossAllModesAndTransitions() {
        Entity realPlayer = dummyEntity("player");
        Entity mob = dummyEntity("mob");
        Entity npc = dummyEntity("npc");
        Entity stacked = dummyEntity("stacked");
        Set<Entity> realPlayers = Set.of(realPlayer);

        // Disabled or OFF
        assertFalse(MinecartSpeed.shouldBoost(false, MinecartSpeed.Mode.ALL, List.of(), null, null, null, realPlayers::contains, ignored -> false));
        assertFalse(MinecartSpeed.shouldBoost(true, MinecartSpeed.Mode.OFF, List.of(realPlayer), null, null, null, realPlayers::contains, ignored -> false));

        // ALL
        assertTrue(MinecartSpeed.shouldBoost(true, MinecartSpeed.Mode.ALL, List.of(), null, null, null, realPlayers::contains, ignored -> false));
        assertTrue(MinecartSpeed.shouldBoost(true, MinecartSpeed.Mode.ALL, List.of(mob), null, null, null, realPlayers::contains, ignored -> false));

        // ONLY_PLAYERS: static passenger combinations
        assertFalse(MinecartSpeed.shouldBoost(true, MinecartSpeed.Mode.ONLY_PLAYERS, List.of(), null, null, null, realPlayers::contains, ignored -> false));
        assertTrue(MinecartSpeed.shouldBoost(true, MinecartSpeed.Mode.ONLY_PLAYERS, List.of(realPlayer), null, null, null, realPlayers::contains, ignored -> false));
        assertFalse(MinecartSpeed.shouldBoost(true, MinecartSpeed.Mode.ONLY_PLAYERS, List.of(mob), null, null, null, realPlayers::contains, ignored -> false));
        assertFalse(MinecartSpeed.shouldBoost(true, MinecartSpeed.Mode.ONLY_PLAYERS, List.of(npc), null, null, null, realPlayers::contains, ignored -> false));
        assertFalse(MinecartSpeed.shouldBoost(true, MinecartSpeed.Mode.ONLY_PLAYERS, List.of(realPlayer, mob), null, null, null, realPlayers::contains, ignored -> false));
        assertFalse(MinecartSpeed.shouldBoost(true, MinecartSpeed.Mode.ONLY_PLAYERS, List.of(realPlayer), null, null, null, realPlayers::contains, ignored -> true));

        // ONLY_PLAYERS: enter/exit transitions
        assertTrue(MinecartSpeed.shouldBoost(true, MinecartSpeed.Mode.ONLY_PLAYERS, List.of(), realPlayer, null, null, realPlayers::contains, ignored -> false));
        assertFalse(MinecartSpeed.shouldBoost(true, MinecartSpeed.Mode.ONLY_PLAYERS, List.of(realPlayer), mob, null, null, realPlayers::contains, ignored -> false));
        assertFalse(MinecartSpeed.shouldBoost(true, MinecartSpeed.Mode.ONLY_PLAYERS, List.of(realPlayer), null, realPlayer, null, realPlayers::contains, ignored -> false));
        assertTrue(MinecartSpeed.shouldBoost(true, MinecartSpeed.Mode.ONLY_PLAYERS, List.of(realPlayer, mob), null, mob, null, realPlayers::contains, ignored -> false));
        assertTrue(MinecartSpeed.shouldBoost(true, MinecartSpeed.Mode.ONLY_PLAYERS, List.of(realPlayer), null, null, stacked, realPlayers::contains, ignored -> ignored != stacked));
    }

    @Test
    public void identifiesHazardRailShapes() {
        assertFalse(MinecartSpeed.isHazardRailShape(Rail.Shape.NORTH_SOUTH));
        assertFalse(MinecartSpeed.isHazardRailShape(Rail.Shape.EAST_WEST));
        for (Rail.Shape shape : Rail.Shape.values()) {
            if (shape != Rail.Shape.NORTH_SOUTH && shape != Rail.Shape.EAST_WEST) {
                assertTrue(shape.name(), MinecartSpeed.isHazardRailShape(shape));
            }
        }
    }
}
