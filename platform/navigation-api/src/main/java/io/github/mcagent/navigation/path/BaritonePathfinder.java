package io.github.mcagent.navigation.path;

import io.github.mcagent.navigation.Target;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Incremental, segmented A* pathfinder derived from Baritone's pathing model.
 *
 * <p>This is an independent adapter over {@link PathWorld}; it intentionally
 * contains no Minecraft or Baritone classes. Like Baritone, it tracks actual
 * movement cost plus a goal heuristic and can return the best useful segment
 * when the complete goal is outside the loaded/searchable area.</p>
 */
public final class BaritonePathfinder {
    private static final double MIN_IMPROVEMENT = 0.01D;
    private static final int MIN_SEGMENT_DISTANCE_SQUARED = 25;
    private static final int MAX_SEGMENT_DISTANCE = 48;
    private static final int MAX_VISITED_NODES = 30_000;
    private static final int MAX_SAFE_DROP = 3;
    private static final double[] BEST_PATH_COEFFICIENTS = {1.5D, 2D, 2.5D, 3D, 4D, 5D, 10D};
    private static final int[][] DIRECTIONS = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1},
            {1, 1}, {1, -1}, {-1, 1}, {-1, -1}
    };

    private final PathWorld world;
    private final PathPosition start;
    private final Target target;
    private final PriorityQueue<Node> open = new PriorityQueue<>();
    private final Map<PathPosition, Node> nodes = new HashMap<>();
    private final Node[] best = new Node[BEST_PATH_COEFFICIENTS.length];
    private final double[] bestScores = new double[BEST_PATH_COEFFICIENTS.length];
    private int visited;
    private boolean finished;

    public BaritonePathfinder(PathWorld world, PathPosition start, Target target) {
        this.world = world;
        this.start = start;
        this.target = target;
        Node first = node(start);
        first.cost = 0D;
        first.estimatedCost = heuristic(start);
        first.combinedCost = first.estimatedCost;
        first.version++;
        open.add(first.copyForQueue());
        for (int index = 0; index < best.length; index++) {
            best[index] = first;
            bestScores[index] = first.estimatedCost;
        }
    }

    public PathSearchResult advance(int expansionBudget) {
        if (finished) {
            throw new IllegalStateException("Path search cannot be reused after completion");
        }
        int expanded = 0;
        while (expanded < expansionBudget && !open.isEmpty() && visited < MAX_VISITED_NODES) {
            Node queued = open.poll();
            Node current = nodes.get(queued.position);
            if (current == null || queued.version != current.version || current.closed) {
                continue;
            }
            current.closed = true;
            expanded++;
            visited++;

            if (isGoal(current.position)) {
                finished = true;
                return new PathSearchResult(PathSearchResult.Status.COMPLETE, buildPath(current));
            }
            if (distanceFromStartSquared(current.position) >= MAX_SEGMENT_DISTANCE * MAX_SEGMENT_DISTANCE) {
                continue;
            }
            expand(current);
        }
        if (!open.isEmpty() && visited < MAX_VISITED_NODES) {
            return PathSearchResult.searching();
        }
        finished = true;
        Node segmentEnd = bestUsefulNode();
        if (segmentEnd == null) {
            return PathSearchResult.failed();
        }
        return new PathSearchResult(PathSearchResult.Status.SEGMENT, buildPath(segmentEnd));
    }

    private void expand(Node current) {
        for (int[] direction : DIRECTIONS) {
            int dx = direction[0];
            int dz = direction[1];
            int x = current.position.x() + dx;
            int z = current.position.z() + dz;
            if (!world.isLoaded(x, z)) {
                continue;
            }
            Integer destinationY = resolveWalkableY(x, current.position.y(), z);
            if (destinationY == null
                    || destinationY > current.position.y() && !stepUpClear(current.position)
                    || isDiagonal(dx, dz)
                    && !diagonalClear(current.position, destinationY, dx, dz)) {
                continue;
            }
            PathPosition destination = new PathPosition(x, destinationY, z);
            double moveCost = movementCost(current.position, destination, isDiagonal(dx, dz));
            updateNeighbor(current, destination, moveCost);
        }
    }

    private Integer resolveWalkableY(int x, int sourceY, int z) {
        if (canStandAt(x, sourceY, z)) {
            return sourceY;
        }
        if (canStandAt(x, sourceY + 1, z)
                && world.isPassable(x, sourceY + 2, z)) {
            return sourceY + 1;
        }
        for (int drop = 1; drop <= MAX_SAFE_DROP; drop++) {
            int destinationY = sourceY - drop;
            if (canStandAt(x, destinationY, z)
                    && dropColumnClear(x, destinationY, sourceY, z)) {
                return destinationY;
            }
        }
        return null;
    }

    private boolean dropColumnClear(int x, int destinationY, int sourceY, int z) {
        for (int y = destinationY; y <= sourceY + 1; y++) {
            if (!world.isPassable(x, y, z) || world.isHazard(x, y, z)) {
                return false;
            }
        }
        return true;
    }

    private boolean stepUpClear(PathPosition source) {
        return world.isPassable(source.x(), source.y() + 2, source.z())
                && !world.isHazard(source.x(), source.y() + 2, source.z());
    }

    private boolean diagonalClear(PathPosition source, int destinationY, int dx, int dz) {
        int checkY = Math.max(source.y(), destinationY);
        return world.isPassable(source.x() + dx, checkY, source.z())
                && world.isPassable(source.x() + dx, checkY + 1, source.z())
                && world.isPassable(source.x(), checkY, source.z() + dz)
                && world.isPassable(source.x(), checkY + 1, source.z() + dz);
    }

    private boolean canStandAt(int x, int y, int z) {
        return world.isPassable(x, y, z)
                && world.isPassable(x, y + 1, z)
                && world.isSafeSupport(x, y - 1, z)
                && !world.isHazard(x, y, z)
                && !world.isHazard(x, y - 1, z);
    }

    private void updateNeighbor(Node previous, PathPosition destination, double actionCost) {
        Node neighbor = node(destination);
        double tentativeCost = previous.cost + actionCost;
        if (neighbor.cost - tentativeCost <= MIN_IMPROVEMENT) {
            return;
        }
        neighbor.previous = previous;
        neighbor.cost = tentativeCost;
        neighbor.estimatedCost = heuristic(destination);
        neighbor.combinedCost = tentativeCost + neighbor.estimatedCost;
        neighbor.closed = false;
        neighbor.version++;
        open.add(neighbor.copyForQueue());

        for (int index = 0; index < best.length; index++) {
            double score = neighbor.estimatedCost + neighbor.cost / BEST_PATH_COEFFICIENTS[index];
            if (bestScores[index] - score > MIN_IMPROVEMENT) {
                bestScores[index] = score;
                best[index] = neighbor;
            }
        }
    }

    private Node bestUsefulNode() {
        for (Node candidate : best) {
            if (candidate != null
                    && distanceFromStartSquared(candidate.position) >= MIN_SEGMENT_DISTANCE_SQUARED) {
                return candidate;
            }
        }
        return null;
    }

    private List<PathPosition> buildPath(Node end) {
        List<PathPosition> reversed = new ArrayList<>();
        for (Node current = end; current != null; current = current.previous) {
            reversed.add(current.position);
        }
        Collections.reverse(reversed);
        return simplify(reversed);
    }

    private List<PathPosition> simplify(List<PathPosition> path) {
        if (path.size() < 3) {
            return path;
        }
        List<PathPosition> result = new ArrayList<>();
        result.add(path.getFirst());
        int previousDx = Integer.MIN_VALUE;
        int previousDy = Integer.MIN_VALUE;
        int previousDz = Integer.MIN_VALUE;
        for (int index = 1; index < path.size(); index++) {
            PathPosition before = path.get(index - 1);
            PathPosition current = path.get(index);
            int dx = Integer.signum(current.x() - before.x());
            int dy = Integer.signum(current.y() - before.y());
            int dz = Integer.signum(current.z() - before.z());
            if (index > 1 && (dx != previousDx || dy != previousDy || dz != previousDz)) {
                result.add(before);
            }
            previousDx = dx;
            previousDy = dy;
            previousDz = dz;
        }
        result.add(path.getLast());
        return result;
    }

    private boolean isGoal(PathPosition position) {
        double dx = Math.abs(position.x() - target.x());
        double dz = Math.abs(position.z() - target.z());
        if (dx <= 0.5D && dz <= 0.5D) {
            return target.y() == null || Math.abs(position.y() - target.y()) <= 0.5D;
        }
        if (dx > 1.5D || dz > 1.5D || exactTargetStandableFrom(position)) {
            return false;
        }
        return target.y() == null || Math.abs(position.y() - target.y()) <= 1.5D;
    }

    private boolean exactTargetStandableFrom(PathPosition position) {
        int x = (int) Math.floor(target.x());
        int z = (int) Math.floor(target.z());
        if (target.y() == null) {
            return resolveWalkableY(x, position.y(), z) != null;
        }
        return canStandAt(x, (int) Math.floor(target.y()), z);
    }

    private double heuristic(PathPosition position) {
        double dx = position.x() - target.x();
        double dz = position.z() - target.z();
        double horizontal = Math.hypot(dx, dz);
        double vertical = target.y() == null ? 0D : Math.abs(position.y() - target.y()) * 1.35D;
        return horizontal + vertical;
    }

    private double movementCost(PathPosition from, PathPosition to, boolean diagonal) {
        double cost = diagonal ? Math.sqrt(2D) : 1D;
        int dy = to.y() - from.y();
        if (dy > 0) {
            cost += 0.85D;
        } else if (dy < 0) {
            cost += 0.25D * Math.abs(dy);
        }
        return cost;
    }

    private int distanceFromStartSquared(PathPosition position) {
        int dx = position.x() - start.x();
        int dy = position.y() - start.y();
        int dz = position.z() - start.z();
        return dx * dx + dy * dy + dz * dz;
    }

    private Node node(PathPosition position) {
        return nodes.computeIfAbsent(position, Node::new);
    }

    private static boolean isDiagonal(int dx, int dz) {
        return dx != 0 && dz != 0;
    }

    private static final class Node implements Comparable<Node> {
        private final PathPosition position;
        private Node previous;
        private double cost = Double.POSITIVE_INFINITY;
        private double estimatedCost;
        private double combinedCost = Double.POSITIVE_INFINITY;
        private int version;
        private boolean closed;

        private Node(PathPosition position) {
            this.position = position;
        }

        private Node copyForQueue() {
            Node copy = new Node(position);
            copy.combinedCost = combinedCost;
            copy.estimatedCost = estimatedCost;
            copy.version = version;
            return copy;
        }

        @Override
        public int compareTo(Node other) {
            int byCombined = Double.compare(combinedCost, other.combinedCost);
            return byCombined != 0 ? byCombined : Double.compare(estimatedCost, other.estimatedCost);
        }
    }
}
