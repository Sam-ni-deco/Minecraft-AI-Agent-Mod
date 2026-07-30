package io.github.mcagent.registry;

import io.github.mcagent.skill.Skill;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public final class DefaultSkillRegistry implements SkillRegistry {
    private final ConcurrentMap<String, Skill> skills = new ConcurrentHashMap<>();

    @Override
    public void register(Skill skill) {
        Skill previous = skills.putIfAbsent(skill.name(), skill);
        if (previous != null) {
            throw new IllegalArgumentException("Skill already registered: " + skill.name());
        }
    }

    @Override
    public Optional<Skill> find(String name) {
        return Optional.ofNullable(skills.get(name));
    }

    @Override
    public Collection<Skill> all() {
        return List.copyOf(skills.values());
    }
}
