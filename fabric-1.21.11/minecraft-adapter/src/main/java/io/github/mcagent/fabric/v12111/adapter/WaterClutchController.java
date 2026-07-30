package io.github.mcagent.fabric.v12111.adapter;

import io.github.mcagent.safety.WaterClutchStateMachine;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;

public final class WaterClutchController {
    private static final double INTERACTION_REACH = 5.0D;

    private final MinecraftClient client;
    private final WaterClutchStateMachine machine = new WaterClutchStateMachine();
    private int originalSlot = -1;
    private float originalPitch;
    private Hand clutchHand = Hand.MAIN_HAND;
    private int swappedInventorySlot = -1;
    private boolean completed;
    private boolean failed;

    public WaterClutchController(MinecraftClient client) {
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
        if (player == null || client.world == null) {
            return new WaterClutchStateMachine.Snapshot(
                    aiControlled, manualControl, false, false, false,
                    false, 0D, false, false, false
            );
        }
        return new WaterClutchStateMachine.Snapshot(
                aiControlled,
                manualControl,
                true,
                player.getVelocity().y < -0.08D,
                player.isOnGround(),
                player.isTouchingWater(),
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
        originalPitch = client.player.getPitch();
        Hand available = findWaterBucketHand(true);
        if (available != null) {
            clutchHand = available;
        }
    }

    private Hand findWaterBucketHand(boolean select) {
        if (client.player == null) {
            return null;
        }
        if (client.player.getOffHandStack().isOf(Items.WATER_BUCKET)) {
            return Hand.OFF_HAND;
        }
        var inventory = client.player.getInventory();
        for (int slot = 0; slot < 36; slot++) {
            if (inventory.getStack(slot).isOf(Items.WATER_BUCKET)) {
                if (select) {
                    if (slot < 9) {
                        inventory.setSelectedSlot(slot);
                    } else if (originalSlot >= 0 && client.interactionManager != null
                            && client.player.currentScreenHandler == client.player.playerScreenHandler) {
                        client.interactionManager.clickSlot(
                                client.player.playerScreenHandler.syncId,
                                slot,
                                originalSlot,
                                SlotActionType.SWAP,
                                client.player
                        );
                        inventory.setSelectedSlot(originalSlot);
                        swappedInventorySlot = slot;
                    } else {
                        return null;
                    }
                } else if (slot >= 9
                        && client.player.currentScreenHandler != client.player.playerScreenHandler) {
                    continue;
                }
                return Hand.MAIN_HAND;
            }
        }
        return null;
    }

    private boolean hasEmptyBucketInClutchHand() {
        if (client.player == null) {
            return false;
        }
        return clutchHand == Hand.OFF_HAND
                ? client.player.getOffHandStack().isOf(Items.BUCKET)
                : client.player.getMainHandStack().isOf(Items.BUCKET);
    }

    private BlockHitResult downwardHit() {
        if (client.player == null || !machine.active()) {
            return null;
        }
        aimDown();
        HitResult hit = client.player.raycast(INTERACTION_REACH, 1.0F, false);
        return hit.getType() == HitResult.Type.BLOCK ? (BlockHitResult) hit : null;
    }

    private void aimDown() {
        if (client.player != null) {
            client.player.setPitch(90.0F);
        }
    }

    private void placeWater(BlockHitResult hit) {
        if (client.player == null || client.interactionManager == null || hit == null) {
            machine.placementResult(false);
            return;
        }
        Hand available = findWaterBucketHand(true);
        if (available == null) {
            machine.placementResult(false);
            return;
        }
        clutchHand = available;
        aimDown();
        var result = client.interactionManager.interactBlock(client.player, clutchHand, hit);
        machine.placementResult(result.isAccepted());
    }

    private void collectWater() {
        if (client.player == null || client.interactionManager == null || !hasEmptyBucketInClutchHand()) {
            machine.collectionResult(false);
            return;
        }
        aimDown();
        var result = client.interactionManager.interactItem(client.player, clutchHand);
        machine.collectionResult(result.isAccepted());
    }

    private void restorePlayerState(boolean success) {
        if (client.player != null) {
            if (swappedInventorySlot >= 9 && client.interactionManager != null
                    && client.player.currentScreenHandler == client.player.playerScreenHandler) {
                client.interactionManager.clickSlot(
                        client.player.playerScreenHandler.syncId,
                        swappedInventorySlot,
                        originalSlot,
                        SlotActionType.SWAP,
                        client.player
                );
            }
            if (originalSlot >= 0) {
                client.player.getInventory().setSelectedSlot(originalSlot);
            }
            client.player.setPitch(originalPitch);
        }
        originalSlot = -1;
        swappedInventorySlot = -1;
        completed = success;
        failed = !success;
    }
}
