package io.github.mcagent.core;

import io.github.mcagent.registry.SkillRegistry;
import io.github.mcagent.core.skill.FindBlockSkill;
import io.github.mcagent.core.skill.InteractSkill;
import io.github.mcagent.core.skill.InventorySkill;
import io.github.mcagent.core.skill.MineBlockSkill;
import io.github.mcagent.core.skill.NavigateSkill;
import io.github.mcagent.core.skill.ObserveSkill;
import io.github.mcagent.core.skill.PlaceBlockSkill;
import io.github.mcagent.core.skill.ContainerSkill;
import io.github.mcagent.core.skill.ContainerTransferSkill;
import io.github.mcagent.core.skill.CraftSkill;
import io.github.mcagent.core.skill.SmeltSkill;
import io.github.mcagent.core.skill.FindDroppedItemsSkill;
import io.github.mcagent.core.skill.ManageInventorySkill;
import io.github.mcagent.core.skill.FindRecipeSkill;

public final class BuiltinSkills {
    private BuiltinSkills() {
    }

    public static void registerAll(SkillRegistry registry) {
        registry.register(new ObserveSkill());
        registry.register(new NavigateSkill());
        registry.register(new FindBlockSkill());
        registry.register(new InventorySkill());
        registry.register(new ManageInventorySkill());
        registry.register(new InteractSkill());
        registry.register(new MineBlockSkill());
        registry.register(new PlaceBlockSkill());
        registry.register(new ContainerSkill());
        registry.register(new ContainerTransferSkill());
        registry.register(new CraftSkill());
        registry.register(new FindRecipeSkill());
        registry.register(new SmeltSkill());
        registry.register(new FindDroppedItemsSkill());
    }
}
