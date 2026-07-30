package io.github.mcagent.fabric.v262.skills;

import io.github.mcagent.core.BuiltinSkills;
import io.github.mcagent.registry.DefaultSkillRegistry;
import io.github.mcagent.registry.SkillRegistry;

public final class VersionSkillBundle {
    private static final SkillRegistry REGISTRY = createRegistry();

    private VersionSkillBundle() {
    }

    public static void initialize() {
        REGISTRY.all();
    }

    public static SkillRegistry registry() {
        return REGISTRY;
    }

    private static SkillRegistry createRegistry() {
        SkillRegistry registry = new DefaultSkillRegistry();
        BuiltinSkills.registerAll(registry);
        return registry;
    }
}
