package com.villagerwarfare.network;

import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.entity.vehicle.MainBattleTankEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * C2S real-time driving and gunnery control input for a player piloting {@link MainBattleTankEntity}.
 * Carries W/S throttle, A/D differential steer, left-click fire trigger, and the parallax-free
 * 3D world crosshair aim point so server ballistics aim straight from the real gun trunnion.
 */
public record C2STankControlPayload(
        float throttle,
        float steer,
        boolean firing,
        double aimX,
        double aimY,
        double aimZ
) implements CustomPacketPayload {
    public static final Type<C2STankControlPayload> TYPE =
            new Type<>(VillagerWarfareMod.id("tank_control"));

    public static final StreamCodec<FriendlyByteBuf, C2STankControlPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeFloat(payload.throttle());
                buf.writeFloat(payload.steer());
                buf.writeBoolean(payload.firing());
                buf.writeDouble(payload.aimX());
                buf.writeDouble(payload.aimY());
                buf.writeDouble(payload.aimZ());
            },
            buf -> new C2STankControlPayload(
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readBoolean(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble()
            )
    );

    public static void handleServer(C2STankControlPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            if (!(player.getVehicle() instanceof MainBattleTankEntity tank) || !tank.isAlive()) {
                return;
            }
            if (tank.getDriverPassenger() != player) {
                return;
            }
            float clampedThrottle = Mth.clamp(payload.throttle(), -1.0F, 1.0F);
            float clampedSteer = Mth.clamp(payload.steer(), -1.0F, 1.0F);
            double ax = Double.isFinite(payload.aimX()) ? payload.aimX() : tank.getX();
            double ay = Double.isFinite(payload.aimY()) ? payload.aimY() : tank.getY() + 3.0D;
            double az = Double.isFinite(payload.aimZ()) ? payload.aimZ() : tank.getZ();
            // Clamp spoofed aim point to a sane 160-block sphere around the tank
            Vec3 aimPos = new Vec3(ax, ay, az);
            Vec3 delta = aimPos.subtract(tank.position());
            if (delta.lengthSqr() > 160.0D * 160.0D) {
                aimPos = tank.position().add(delta.normalize().scale(160.0D));
            }
            tank.applyPlayerControlInput(player, clampedThrottle, clampedSteer, payload.firing(), aimPos);
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
