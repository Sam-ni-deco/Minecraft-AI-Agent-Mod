package io.github.mcagent;

import io.github.mcagent.navigation.Target;
import io.github.mcagent.navigation.path.BaritonePathfinder;
import io.github.mcagent.navigation.path.PathPosition;
import io.github.mcagent.navigation.path.PathSearchResult;
import io.github.mcagent.navigation.path.PathWorld;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BaritonePathfinderTest {
    @Test
    void routesAroundAWallInsteadOfWalkingInAStraightLine() {
        TestWorld world = new TestWorld();
        world.block(1, 64, -1);
        world.block(1, 65, -1);
        world.block(1, 64, 0);
        world.block(1, 65, 0);
        world.block(1, 64, 1);
        world.block(1, 65, 1);

        PathSearchResult result = complete(world, new PathPosition(0, 64, 0), new Target(3, 64D, 0));

        assertEquals(PathSearchResult.Status.COMPLETE, result.status());
        assertFalse(result.positions().contains(new PathPosition(1, 64, 0)));
        assertTrue(result.positions().stream().anyMatch(position -> Math.abs(position.z()) >= 2));
    }

    @Test
    void includesAOneBlockStepUpMovement() {
        TestWorld world = new TestWorld();
        world.block(1, 64, 0);
        world.block(2, 64, 0);

        PathSearchResult result = complete(world, new PathPosition(0, 64, 0), new Target(2, 65D, 0));

        assertEquals(PathSearchResult.Status.COMPLETE, result.status());
        assertTrue(result.positions().stream().anyMatch(position -> position.y() == 65));
    }

    @Test
    void routesAroundAJumpBlockedByLowCeiling() {
        TestWorld world = new TestWorld();
        world.block(0, 66, 0);
        world.block(1, 64, 0);
        world.block(2, 64, 0);

        PathSearchResult result = complete(world, new PathPosition(0, 64, 0), new Target(2, 65D, 0));

        assertEquals(PathSearchResult.Status.COMPLETE, result.status());
        assertTrue(result.positions().stream().anyMatch(position -> position.z() != 0));
        assertFalse(result.positions().size() > 1
                && result.positions().get(1).equals(new PathPosition(1, 65, 0)));
    }

    @Test
    void completesAtReachableNeighborWhenExactTargetIsSolid() {
        TestWorld world = new TestWorld();
        world.block(2, 64, 0);

        PathSearchResult result = complete(world, new PathPosition(0, 64, 0), new Target(2, 64D, 0));

        assertEquals(PathSearchResult.Status.COMPLETE, result.status());
        PathPosition end = result.positions().getLast();
        assertFalse(end.equals(new PathPosition(2, 64, 0)));
        assertTrue(Math.abs(end.x() - 2) <= 1 && Math.abs(end.z()) <= 1);
    }

    @Test
    void avoidsUnsupportedCliffBlocks() {
        TestWorld world = new TestWorld();
        world.removeSupport(1, 0);

        PathSearchResult result = complete(world, new PathPosition(0, 64, 0), new Target(3, 64D, 0));

        assertEquals(PathSearchResult.Status.COMPLETE, result.status());
        assertFalse(result.positions().contains(new PathPosition(1, 64, 0)));
    }

    @Test
    void descendsOneToThreeBlocksButNotFour() {
        for (int drop = 1; drop <= 3; drop++) {
            TestWorld world = new TestWorld();
            world.removeSupport(1, 0);
            int destinationY = 64 - drop;
            world.block(1, destinationY - 1, 0);

            PathSearchResult result = complete(
                    world,
                    new PathPosition(0, 64, 0),
                    new Target(1, (double) destinationY, 0)
            );

            assertEquals(PathSearchResult.Status.COMPLETE, result.status());
            assertEquals(new PathPosition(1, destinationY, 0), result.positions().getLast());
        }

        TestWorld tooDeep = new TestWorld();
        tooDeep.removeSupport(1, 0);
        tooDeep.block(1, 59, 0);
        PathSearchResult result = complete(
                tooDeep,
                new PathPosition(0, 64, 0),
                new Target(1, 60D, 0)
        );
        assertFalse(result.status() == PathSearchResult.Status.COMPLETE);
    }

    @Test
    void avoidsHazardousPassableBlocksSuchAsPowderSnow() {
        TestWorld world = new TestWorld();
        world.hazard(1, 64, 0);

        PathSearchResult result = complete(world, new PathPosition(0, 64, 0), new Target(2, 64D, 0));

        assertEquals(PathSearchResult.Status.COMPLETE, result.status());
        assertFalse(result.positions().contains(new PathPosition(1, 64, 0)));
    }

    @Test
    void returnsUsefulSegmentForDistantGoal() {
        TestWorld world = new TestWorld();

        PathSearchResult result = complete(world, new PathPosition(0, 64, 0), new Target(100, 64D, 0));

        assertEquals(PathSearchResult.Status.SEGMENT, result.status());
        assertTrue(result.positions().getLast().x() >= 5);
        assertTrue(result.positions().getLast().x() <= 48);
    }

    private static PathSearchResult complete(PathWorld world, PathPosition start, Target target) {
        BaritonePathfinder pathfinder = new BaritonePathfinder(world, start, target);
        PathSearchResult result;
        do {
            result = pathfinder.advance(200);
        } while (result.status() == PathSearchResult.Status.SEARCHING);
        return result;
    }

    private static final class TestWorld implements PathWorld {
        private final Set<PathPosition> blocks = new HashSet<>();
        private final Set<PathPosition> hazards = new HashSet<>();
        private final Set<String> missingSupport = new HashSet<>();

        private void block(int x, int y, int z) {
            blocks.add(new PathPosition(x, y, z));
        }

        private void removeSupport(int x, int z) {
            missingSupport.add(x + ":" + z);
        }

        private void hazard(int x, int y, int z) {
            hazards.add(new PathPosition(x, y, z));
        }

        @Override
        public boolean isLoaded(int x, int z) {
            return Math.abs(x) <= 128 && Math.abs(z) <= 128;
        }

        @Override
        public boolean isPassable(int x, int y, int z) {
            return !blocks.contains(new PathPosition(x, y, z));
        }

        @Override
        public boolean isSafeSupport(int x, int y, int z) {
            if (blocks.contains(new PathPosition(x, y, z))) {
                return true;
            }
            return y == 63 && !missingSupport.contains(x + ":" + z);
        }

        @Override
        public boolean isHazard(int x, int y, int z) {
            return hazards.contains(new PathPosition(x, y, z));
        }
    }
}
