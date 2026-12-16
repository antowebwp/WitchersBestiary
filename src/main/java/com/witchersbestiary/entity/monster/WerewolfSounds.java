package com.witchersbestiary.entity.monster;

import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

public final class WerewolfSounds {
    private WerewolfSounds() {}

    static final SoundEvent BREATH = register("breath");
    static final SoundEvent SNIFF = register("sniff");
    static final SoundEvent GROWL = register("growl");
    static final SoundEvent HOWL = register("howl");
    static final SoundEvent RAGE = register("rage");
    static final SoundEvent HURT = register("hurt");
    static final SoundEvent DEATH = register("death");
    static final SoundEvent CLAW = register("claw");
    static final SoundEvent LEAP = register("leap");
    static final SoundEvent LAND = register("land");
    static final SoundEvent FOOT = register("foot");
    static final SoundEvent GALLOP = register("gallop");

    private static SoundEvent register(String name) {
        var id = Identifier.of("witchersbestiary", "werewolf." + name);
        return Registry.register(Registries.SOUND_EVENT, id, SoundEvent.of(id));
    }

    public static void initialize() {}
}

