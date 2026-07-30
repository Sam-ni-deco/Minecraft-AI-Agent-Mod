package io.github.mcagent.core;

import io.github.mcagent.skill.PermissionLevel;

@FunctionalInterface
public interface PermissionPolicy {
    boolean allows(PermissionLevel level);

    static PermissionPolicy allowThrough(PermissionLevel maximum) {
        return requested -> requested.ordinal() <= maximum.ordinal();
    }
}
