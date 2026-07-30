package io.github.mcagent.minecraft;

public record ItemActionResult(
        boolean success,
        String status,
        String reason,
        String itemId,
        int count
) {
}
