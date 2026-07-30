package io.github.mcagent.registry;

import io.github.mcagent.skill.Skill;

import java.util.Collection;
import java.util.Optional;

public interface SkillRegistry {
    void register(Skill skill);

    Optional<Skill> find(String name);

    Collection<Skill> all();
}
