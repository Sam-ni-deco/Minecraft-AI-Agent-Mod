package io.github.mcagent.fabric.v262.adapter;

import io.github.mcagent.context.GameContext;
import io.github.mcagent.context.Position;
import io.github.mcagent.context.Threat;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;

import java.util.ArrayList;
import java.util.List;

public final class FabricGameContext implements GameContext {
    private static final double THREAT_RADIUS = 16.0;
    private final Minecraft client;

    public FabricGameContext(Minecraft client) {
        this.client = client;
    }

    @Override
    public Position position() {
        var player = client.player;
        return player == null ? new Position(0, 0, 0) : new Position(player.getX(), player.getY(), player.getZ());
    }

    @Override public double health() { return client.player == null ? 0 : client.player.getHealth(); }
    @Override public int food() { return client.player == null ? 0 : client.player.getFoodData().getFoodLevel(); }
    @Override public boolean onFire() { return client.player != null && client.player.isOnFire(); }
    @Override public boolean drowning() {
        return client.player != null
                && client.player.isUnderWater()
                && client.player.getAirSupply() < client.player.getMaxAirSupply() / 4;
    }
    @Override public boolean fallingDangerously() {
        return client.player != null && client.player.fallDistance > 4.0;
    }
    @Override public boolean recentlyAttacked() { return client.player != null && client.player.hurtTime > 0; }

    @Override
    public List<Threat> nearbyThreats() {
        if (client.player == null || client.level == null) return List.of();
        List<Threat> threats = new ArrayList<>();
        for (Entity entity : client.level.entitiesForRendering()) {
            if (entity instanceof Enemy && entity.distanceToSqr(client.player) <= THREAT_RADIUS * THREAT_RADIUS) {
                threats.add(new Threat(
                        net.minecraft.world.entity.EntityType.getKey(entity.getType()).toString(),
                        Math.sqrt(entity.distanceToSqr(client.player)),
                        1
                ));
            }
        }
        return List.copyOf(threats);
    }

    @Override
    public boolean inWorld() {
        return client.player != null && client.level != null;
    }
}
