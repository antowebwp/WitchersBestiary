package com.witchersbestiary.signs;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

final class SignProgression {
    static final int INTENSITY = 1, CONCENTRATION = 2, REACH = 4, RECOVERY = 8, SUSTAINED = 16;
    static final boolean INSTALLED = FabricLoader.getInstance().getModContainer("puffish_skills")
        .map(mod -> mod.getMetadata().getVersion().getFriendlyString().equals("0.17.3"))
        .orElse(false);

    private SignProgression() {}

    static boolean active(ServerPlayerEntity player) {
        return INSTALLED && Puffish.category(player).isPresent();
    }

    static int shared(ServerPlayerEntity player) {
        return INSTALLED ? Puffish.shared(player) : 0;
    }

    static boolean unlocked(ServerPlayerEntity player, String node) {
        return INSTALLED && Puffish.unlocked(player, node);
    }

    static boolean open(ServerPlayerEntity player) {
        if (!active(player)) return false;
        Puffish.category(player).ifPresent(category -> category.openScreen(player));
        return true;
    }

    private static final class Puffish {
        private static final Identifier ID = Identifier.of("witchersbestiary", "mastery_of_signs");
        private static final String[] SHARED = {"intensity", "concentration", "reach", "recovery", "sustained"};

        static java.util.Optional<net.puffish.skillsmod.api.Category> category(ServerPlayerEntity player) {
            return net.puffish.skillsmod.api.SkillsAPI.getCategory(ID).filter(tree -> tree.isUnlocked(player));
        }

        static boolean unlocked(ServerPlayerEntity player, String node) {
            return category(player).flatMap(tree -> tree.getSkill(node))
                .map(skill -> skill.getState(player) == net.puffish.skillsmod.api.Skill.State.UNLOCKED)
                .orElse(false);
        }

        static int shared(ServerPlayerEntity player) {
            int flags = 0;
            for (int index = 0; index < SHARED.length; index++) {
                if (unlocked(player, SHARED[index])) flags |= 1 << index;
            }
            return flags;
        }
    }
}
