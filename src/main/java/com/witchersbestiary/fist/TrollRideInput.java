package com.witchersbestiary.fist;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** An edge from the existing ability binding. Aim and elapsed time come from the server. */
public record TrollRideInput(int vehicle, Action action) implements CustomPayload {
    public enum Action { START, RELEASE, CANCEL }

    public static final Id<TrollRideInput> ID = new Id<>(Identifier.of("witchersbestiary", "troll_ride_input"));
    public static final PacketCodec<RegistryByteBuf, TrollRideInput> CODEC = PacketCodec.of(
            (packet, buf) -> {
                buf.writeVarInt(packet.vehicle);
                buf.writeEnumConstant(packet.action);
            }, buf -> new TrollRideInput(buf.readVarInt(), buf.readEnumConstant(Action.class)));

    @Override public Id<TrollRideInput> getId() { return ID; }

    static void initialize() {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (var player : server.getPlayerManager().getPlayerList())
                if (player.getVehicle() instanceof RockTrollEntity) player.stopRiding();
        });
        PayloadTypeRegistry.playC2S().register(ID, CODEC);
        ServerPlayNetworking.registerGlobalReceiver(ID, (packet, context) -> {
            var player = context.player();
            if (player.getVehicle() instanceof RockTrollEntity troll && troll.getId() == packet.vehicle
                    && troll.getControllingPassenger() == player
                    && !troll.isAiDisabled() && !FistFights.busy(player) && !FistFights.busy(troll)
                    && !com.witchersbestiary.signs.SignManager.calmed(troll)) {
                troll.mountedCombat().input(player, packet.action);
            }
        });
    }
}
