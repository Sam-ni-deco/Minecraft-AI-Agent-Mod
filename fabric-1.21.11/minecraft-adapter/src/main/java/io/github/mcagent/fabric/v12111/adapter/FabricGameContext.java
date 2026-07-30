package io.github.mcagent.fabric.v12111.adapter;

import io.github.mcagent.context.GameContext;
import io.github.mcagent.context.Position;
import io.github.mcagent.context.Threat;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.HostileEntity;

import java.util.ArrayList;
import java.util.List;

public final class FabricGameContext implements GameContext {
    private static final double THREAT_RADIUS = 16.0;
    private final MinecraftClient client;

    public FabricGameContext(MinecraftClient client) {
        this.client = client;
    }

    @Override
    public Position position() {
        var player = client.player;
        return player == null ? new Position(0, 0, 0) : new Position(player.getX(), player.getY(), player.getZ());
    }

    @Override public double health() { return client.player == null ? 0 : client.player.getHealth(); }
    @Override public int food() { return client.player == null ? 0 : client.player.getHungerManager().getFoodLevel(); }
    @Override public boolean onFire() { return client.player != null && client.player.isOnFire(); }
    @Override public boolean drowning() {
        return client.player != null
                && client.player.isSubmergedInWater()
                && client.player.getAir() < client.player.getMaxAir() / 4;
    }
    @Override public boolean fallingDangerously() {
        return client.player != null && client.player.fallDistance > 4.0F;
    }
    @Override public boolean recentlyAttacked() { return client.player != null && client.player.hurtTime > 0; }

    @Override
    public List<Threat> nearbyThreats() {
        if (client.player == null || client.world == null) return List.of();
        List<Threat> threats = new ArrayList<>();
        for (Entity entity : client.world.getEntities()) {
            if (entity instanceof HostileEntity && entity.squaredDistanceTo(client.player) <= THREAT_RADIUS * THREAT_RADIUS) {
                threats.add(new Threat(
                        net.minecraft.entity.EntityType.getId(entity.getType()).toString(),
                        Math.sqrt(entity.squaredDistanceTo(client.player)),
                        1
                ));
            }
        }
        return List.copyOf(threats);
    }

    @Override
    public boolean inWorld() {
        return client.player != null && client.world != null;
    }
}
