package io.github.mcagent.fabric.v12111.adapter;

import io.github.mcagent.navigation.NavigationResult;
import io.github.mcagent.navigation.NavigationService;
import io.github.mcagent.navigation.NavigationStatus;
import io.github.mcagent.navigation.Target;
import io.github.mcagent.navigation.path.BaritonePathfinder;
import io.github.mcagent.navigation.path.PathPosition;
import io.github.mcagent.navigation.path.PathSearchResult;
import io.github.mcagent.navigation.path.PathWorld;
import net.minecraft.client.MinecraftClient;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

public final class BaritoneNavigationService implements NavigationService {
    private static final int TIMEOUT_TICKS = 20 * 60 * 5;
    private static final int SEARCH_EXPANSIONS_PER_TICK = 350;
    private static final int STUCK_TICKS_BEFORE_REPLAN = 60;
    private static final int MAX_REPLANS = 8;

    private final MinecraftClient client;
    private ActiveNavigation active;

    public BaritoneNavigationService(MinecraftClient client) {
        this.client = client;
    }

    @Override
    public CompletionStage<NavigationResult> navigate(Target target) {
        CompletableFuture<NavigationResult> future = new CompletableFuture<>();
        client.execute(() -> {
            cancelActive("replaced");
            if (client.player == null || client.world == null) {
                future.complete(NavigationResult.failed(NavigationStatus.FAILED, "not_in_world"));
                return;
            }
            active = new ActiveNavigation(target, future, client.world);
        });
        return future;
    }

    public void tick() {
        if (active == null || active.paused || client.player == null || client.world == null) {
            if (active != null && active.paused) {
                releaseKeys();
            }
            return;
        }
        if (client.world != active.worldIdentity) {
            finish(NavigationResult.failed(NavigationStatus.FAILED, "world_changed"));
            return;
        }
        if (++active.ticks > TIMEOUT_TICKS) {
            finish(NavigationResult.failed(NavigationStatus.UNREACHABLE, "timeout"));
            return;
        }
        if (atTarget()) {
            finish(NavigationResult.arrived());
            return;
        }
        if (active.search == null && active.path.isEmpty()) {
            beginSearch();
        }
        if (active.search != null) {
            calculatePathSlice();
            return;
        }
        followPath();
    }

    private void beginSearch() {
        var player = client.player;
        PathPosition start = new PathPosition(
                player.getBlockX(),
                player.getBlockY(),
                player.getBlockZ()
        );
        active.search = new BaritonePathfinder(pathWorld(), start, active.target);
        active.path = List.of();
        active.pathIndex = 0;
        releaseKeys();
    }

    private void calculatePathSlice() {
        PathSearchResult result = active.search.advance(SEARCH_EXPANSIONS_PER_TICK);
        if (result.status() == PathSearchResult.Status.SEARCHING) {
            releaseKeys();
            return;
        }
        active.search = null;
        if (result.status() == PathSearchResult.Status.COMPLETE && result.positions().size() == 1) {
            finish(NavigationResult.arrived());
            return;
        }
        if (result.status() == PathSearchResult.Status.FAILED || result.positions().size() < 2) {
            finish(NavigationResult.failed(NavigationStatus.UNREACHABLE, "no_safe_path"));
            return;
        }
        active.path = result.positions();
        active.pathIndex = 1;
        active.completePath = result.status() == PathSearchResult.Status.COMPLETE;
        active.lastWaypointDistance = Double.POSITIVE_INFINITY;
        active.stuckTicks = 0;
    }

    private void followPath() {
        if (active.pathIndex >= active.path.size()) {
            if (active.completePath && atPlannedEndpoint()) {
                finish(NavigationResult.arrived());
            } else {
                continueSegment();
            }
            return;
        }

        var player = client.player;
        PathPosition waypoint = active.path.get(active.pathIndex);
        if (!canStandAt(waypoint)) {
            replan();
            return;
        }
        double distance = waypoint.horizontalDistanceTo(player.getX(), player.getZ());
        if (distance < 0.55D && Math.abs(waypoint.y() - player.getY()) < 1.35D) {
            active.pathIndex++;
            active.lastWaypointDistance = Double.POSITIVE_INFINITY;
            active.stuckTicks = 0;
            active.replans = 0;
            return;
        }
        if (distance + 0.05D < active.lastWaypointDistance) {
            active.lastWaypointDistance = distance;
            active.stuckTicks = 0;
        } else if (++active.stuckTicks > STUCK_TICKS_BEFORE_REPLAN) {
            replan();
            return;
        }

        double dx = waypoint.x() + 0.5D - player.getX();
        double dz = waypoint.z() + 0.5D - player.getZ();
        player.setYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
        client.options.forwardKey.setPressed(true);
        client.options.sprintKey.setPressed(waypoint.y() <= player.getBlockY());
        client.options.jumpKey.setPressed(waypoint.y() > player.getBlockY() || player.horizontalCollision);
    }

    private void replan() {
        releaseKeys();
        active.path = List.of();
        active.search = null;
        active.pathIndex = 0;
        active.stuckTicks = 0;
        if (++active.replans > MAX_REPLANS) {
            finish(NavigationResult.failed(NavigationStatus.UNREACHABLE, "path_invalidated"));
        }
    }

    private void continueSegment() {
        releaseKeys();
        active.path = List.of();
        active.search = null;
        active.pathIndex = 0;
        active.stuckTicks = 0;
    }

    private boolean atTarget() {
        var player = client.player;
        double horizontal = Math.hypot(active.target.x() + 0.5D - player.getX(),
                active.target.z() + 0.5D - player.getZ());
        double vertical = active.target.y() == null ? 0D : Math.abs(active.target.y() - player.getY());
        return horizontal <= 0.7D && vertical <= 0.75D;
    }

    private boolean atPlannedEndpoint() {
        if (active.path.isEmpty()) return false;
        PathPosition endpoint = active.path.getLast();
        var player = client.player;
        return endpoint.horizontalDistanceTo(player.getX(), player.getZ()) <= 0.75D
                && Math.abs(endpoint.y() - player.getY()) <= 1.35D;
    }

    private PathWorld pathWorld() {
        return new PathWorld() {
            @Override
            public boolean isLoaded(int x, int z) {
                return client.world.isChunkLoaded(x >> 4, z >> 4);
            }

            @Override
            public boolean isPassable(int x, int y, int z) {
                var state = client.world.getBlockState(new BlockPos(x, y, z));
                return !state.blocksMovement() && state.getFluidState().isEmpty();
            }

            @Override
            public boolean isSafeSupport(int x, int y, int z) {
                var state = client.world.getBlockState(new BlockPos(x, y, z));
                return state.blocksMovement()
                        && state.getFluidState().isEmpty()
                        && !state.isOf(Blocks.POWDER_SNOW);
            }

            @Override
            public boolean isHazard(int x, int y, int z) {
                return client.world.getBlockState(new BlockPos(x, y, z)).isOf(Blocks.POWDER_SNOW);
            }
        };
    }

    private boolean canStandAt(PathPosition position) {
        PathWorld world = pathWorld();
        return world.isLoaded(position.x(), position.z())
                && world.isPassable(position.x(), position.y(), position.z())
                && world.isPassable(position.x(), position.y() + 1, position.z())
                && world.isSafeSupport(position.x(), position.y() - 1, position.z())
                && !world.isHazard(position.x(), position.y(), position.z())
                && !world.isHazard(position.x(), position.y() - 1, position.z());
    }

    @Override
    public void pause() {
        client.execute(() -> {
            if (active != null) {
                active.paused = true;
            }
            releaseKeys();
        });
    }

    @Override
    public void resume() {
        client.execute(() -> {
            if (active != null) {
                active.paused = false;
            }
        });
    }

    @Override
    public void cancel() {
        client.execute(() -> cancelActive("cancelled"));
    }

    public boolean isActive() {
        return active != null;
    }

    private void cancelActive(String reason) {
        if (active != null) {
            active.future.complete(NavigationResult.failed(NavigationStatus.CANCELLED, reason));
            active = null;
        }
        releaseKeys();
    }

    private void finish(NavigationResult result) {
        ActiveNavigation completed = active;
        active = null;
        releaseKeys();
        if (completed != null) {
            completed.future.complete(result);
        }
    }

    private void releaseKeys() {
        client.options.forwardKey.setPressed(false);
        client.options.sprintKey.setPressed(false);
        client.options.jumpKey.setPressed(false);
    }

    private static final class ActiveNavigation {
        private final Target target;
        private final CompletableFuture<NavigationResult> future;
        private final Object worldIdentity;
        private BaritonePathfinder search;
        private List<PathPosition> path = List.of();
        private int pathIndex;
        private int ticks;
        private int stuckTicks;
        private int replans;
        private double lastWaypointDistance = Double.POSITIVE_INFINITY;
        private boolean completePath;
        private boolean paused;

        private ActiveNavigation(Target target, CompletableFuture<NavigationResult> future, Object worldIdentity) {
            this.target = target;
            this.future = future;
            this.worldIdentity = worldIdentity;
        }
    }
}
