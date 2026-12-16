package com.witchersbestiary.test;

import com.witchersbestiary.combat.ProgressiveDifficulty;
import com.witchersbestiary.entity.ModEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;

public final class CalendarCheck implements ClientModInitializer {
    private int ticks;
    private boolean started, checking;

    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient client) {
        if (++ticks > 2400) { client.scheduleStop(); return; }
        if (!started && client.getOverlay() == null) {
            started = true;
            client.options.pauseOnLostFocus = false;
            org.lwjgl.glfw.GLFW.glfwHideWindow(client.getWindow().getHandle());
            client.createIntegratedServerLoader().start("CalendarCopy", client::scheduleStop);
        }
        if (checking || client.player == null || client.getServer() == null) return;
        checking = true;
        var server = client.getServer();
        server.execute(() -> {
            try {
                var world = server.getOverworld();
                var player = world.getPlayers().getFirst();
                var mob = ModEntities.NEKKER.create(world);
                mob.refreshPositionAndAngles(player.getX()+3,player.getY()+3,player.getZ(),0,0);
                if (!world.spawnEntity(mob)) throw new AssertionError("spawn");
                long age = world.getTime();
                long clock = world.getTimeOfDay();
                for (String change : new String[]{"original","set 0","set 100000000","add 24000"}) {
                    if (!change.equals("original")) server.getCommandManager().executeWithPrefix(server.getCommandSource(),"time "+change);
                    ProgressiveDifficulty.refresh(mob);
                    System.out.println("CALENDAR "+change+" age="+world.getTime()+" clock="+world.getTimeOfDay()+" "+ProgressiveDifficulty.describe(mob));
                    if (world.getTime()!=age || age/24000!=492 || ProgressiveDifficulty.steps(mob)!=19
                            || Math.abs(mob.getMaxHealth()-100.1)>.01 || (!change.equals("original") && world.getTimeOfDay()==clock))
                        throw new AssertionError("age/health");
                }
                for (var dimension:server.getWorlds()) {
                    var other = ModEntities.NEKKER.create(dimension);
                    if (ProgressiveDifficulty.steps(other)!=19) throw new AssertionError("dimension");
                }
                mob.discard();
                System.out.println("CALENDAR PASS");
            } catch(Throwable error) { error.printStackTrace(); }
            finally { client.execute(client::scheduleStop); }
        });
    }
}
