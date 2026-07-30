package io.github.mcagent.fabric.v262.adapter;

import io.github.mcagent.safety.WaterClutchStateMachine;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public final class WaterClutchController {
    private static final double INTERACTION_REACH = 5.0D;

    private final Minecraft client;
    private final WaterClutchStateMachine machine = new WaterClutchStateMachine();
    private int originalSlot = -1;
    private float originalPitch;
    private InteractionHand clutchHand = InteractionHand.MAIN_HAND;
    private int swappedInventorySlot = -1;
    private boolean completed;
    private boolean failed;

    public WaterClutchController(Minecraft client) {
        this.client = client;
    }

    public void tick(boolean aiControlled, boolean manualControl) {
        boolean wasActive = machine.active();
        BlockHitResult landing = downwardHit();
        WaterClutchStateMachine.Action action = machine.tick(snapshot(
                aiControlled,
                manualControl,
                landing != null
        ));
        if (!wasActive && machine.active()) {
            capturePlayerState();
        }
        switch (action) {
            case AIM_DOWN -> aimDown();
            case PLACE_WATER -> placeWater(landing);
            case COLLECT_WATER -> collectWater();
            case RESTORE_COMPLETE -> restorePlayerState(true);
            case RESTORE_FAILED -> restorePlayerState(false);
            case NONE -> {
            }
        }
    }

    public boolean isActive() {
        return machine.active();
    }

    public String phase() {
        return machine.phase().name().toLowerCase();
    }

    public boolean consumeCompleted() {
        boolean value = completed;
        completed = false;
        return value;
    }

    public boolean consumeFailed() {
        boolean value = failed;
        failed = false;
        return value;
    }

    private WaterClutchStateMachine.Snapshot snapshot(
            boolean aiControlled,
            boolean manualControl,
            boolean landingInReach
    ) {
        var player = client.player;
        if (player == null || client.level == null) {
            return new WaterClutchStateMachine.Snapshot(
                    aiControlled, manualControl, false, false, false,
                    false, 0D, false, false, false
            );
        }
        return new WaterClutchStateMachine.Snapshot(
                aiControlled,
                manualControl,
                true,
                player.getDeltaMovement().y < -0.08D,
                player.onGround(),
                player.isInWater(),
                player.fallDistance,
                findWaterBucketHand(false) != null,
                hasEmptyBucketInClutchHand(),
                landingInReach
        );
    }

    private void capturePlayerState() {
        if (client.player == null) {
            return;
        }
        originalSlot = client.player.getInventory().getSelectedSlot();
        originalPitch = client.player.getXRot();
        InteractionHand available = findWaterBucketHand(true);
        if (available != null) {
            clutchHand = available;
        }
    }

    private InteractionHand findWaterBucketHand(boolean select) {
        if (client.player == null) {
            return null;
        }
        if (client.player.getOffhandItem().is(Items.WATER_BUCKET)) {
            return InteractionHand.OFF_HAND;
        }
        var inventory = client.player.getInventory();
        for (int slot = 0; slot < 36; slot++) {
            if (inventory.getItem(slot).is(Items.WATER_BUCKET)) {
                if (select) {
                    if (slot < 9) {
                        inventory.setSelectedSlot(slot);
                    } else if (originalSlot >= 0 && client.gameMode != null
                            && client.player.containerMenu == client.player.inventoryMenu) {
                        client.gameMode.handleContainerInput(
                                client.player.inventoryMenu.containerId,
                                slot,
                                originalSlot,
                                ContainerInput.SWAP,
                                client.player
                        );
                        inventory.setSelectedSlot(originalSlot);
                        swappedInventorySlot = slot;
                    } else {
                        return null;
                    }
                } else if (slot >= 9 && client.player.containerMenu != client.player.inventoryMenu) {
                    continue;
                }
                return InteractionHand.MAIN_HAND;
            }
        }
        return null;
    }

    private boolean hasEmptyBucketInClutchHand() {
        if (client.player == null) {
            return false;
        }
        return clutchHand == InteractionHand.OFF_HAND
                ? client.player.getOffhandItem().is(Items.BUCKET)
                : client.player.getMainHandItem().is(Items.BUCKET);
    }

    private BlockHitResult downwardHit() {
        if (client.player == null || !machine.active()) {
            return null;
        }
        aimDown();
        HitResult hit = client.player.pick(INTERACTION_REACH, 1.0F, false);
        return hit.getType() == HitResult.Type.BLOCK ? (BlockHitResult) hit : null;
    }

    private void aimDown() {
        if (client.player != null) {
            client.player.setXRot(90.0F);
        }
    }

    private void placeWater(BlockHitResult hit) {
        if (client.player == null || client.gameMode == null || hit == null) {
            machine.placementResult(false);
            return;
        }
        InteractionHand available = findWaterBucketHand(true);
        if (available == null) {
            machine.placementResult(false);
            return;
        }
        clutchHand = available;
        aimDown();
        var result = client.gameMode.useItemOn(client.player, clutchHand, hit);
        machine.placementResult(result.consumesAction());
    }

    private void collectWater() {
        if (client.player == null || client.gameMode == null || !hasEmptyBucketInClutchHand()) {
            machine.collectionResult(false);
            return;
        }
        aimDown();
        var result = client.gameMode.useItem(client.player, clutchHand);
        machine.collectionResult(result.consumesAction());
    }

    private void restorePlayerState(boolean success) {
        if (client.player != null) {
            if (swappedInventorySlot >= 9 && client.gameMode != null
                    && client.player.containerMenu == client.player.inventoryMenu) {
                client.gameMode.handleContainerInput(
                        client.player.inventoryMenu.containerId,
                        swappedInventorySlot,
                        originalSlot,
                        ContainerInput.SWAP,
                        client.player
                );
            }
            if (originalSlot >= 0) {
                client.player.getInventory().setSelectedSlot(originalSlot);
            }
            client.player.setXRot(originalPitch);
        }
        originalSlot = -1;
        swappedInventorySlot = -1;
        completed = success;
        failed = !success;
    }
}
