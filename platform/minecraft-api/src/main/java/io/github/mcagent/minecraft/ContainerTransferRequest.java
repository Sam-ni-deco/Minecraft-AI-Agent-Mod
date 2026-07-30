package io.github.mcagent.minecraft;

public record ContainerTransferRequest(
        String direction,
        String itemId,
        int count,
        Integer sourceSlot,
        Integer targetSlot
) {
    public ContainerTransferRequest(String direction, String itemId, int count) {
        this(direction, itemId, count, null, null);
    }
}
