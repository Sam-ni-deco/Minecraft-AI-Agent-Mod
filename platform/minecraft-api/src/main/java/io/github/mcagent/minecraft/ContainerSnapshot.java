package io.github.mcagent.minecraft;

import java.util.List;

public record ContainerSnapshot(String type, int containerSlots, List<ContainerSlot> slots) {
}
