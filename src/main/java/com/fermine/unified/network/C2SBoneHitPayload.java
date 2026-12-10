package com.fermine.unified.network;

import com.fermine.unified.Unified;
import com.fermine.unified.collision.BoneHitEvent;
import com.fermine.unified.collision.BoneHitResult;
import com.fermine.unified.collision.OrientedBox;
import com.fermine.unified.collision.OrientedBoxManager;
import com.fermine.unified.entity.OrientedBoxEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record C2SBoneHitPayload(
        int targetEntityId,
        String boneName,
        Vec3 hitLocation
) implements CustomPacketPayload {

    public static final Type<C2SBoneHitPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Unified.MODID, "c2s_bone_hit"));

    public static final StreamCodec<FriendlyByteBuf, C2SBoneHitPayload> STREAM_CODEC =
            StreamCodec.of(C2SBoneHitPayload::encode, C2SBoneHitPayload::decode);

    private static void encode(FriendlyByteBuf buf, C2SBoneHitPayload payload) {
        buf.writeVarInt(payload.targetEntityId);
        buf.writeUtf(payload.boneName, 64);
        buf.writeDouble(payload.hitLocation.x);
        buf.writeDouble(payload.hitLocation.y);
        buf.writeDouble(payload.hitLocation.z);
    }

    private static C2SBoneHitPayload decode(FriendlyByteBuf buf) {
        int id = buf.readVarInt();
        String bone = buf.readUtf(64);
        Vec3 loc = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
        return new C2SBoneHitPayload(id, bone, loc);
    }

    public static void handleServer(C2SBoneHitPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;

            Entity rawTarget = player.serverLevel().getEntity(payload.targetEntityId());
            if (!(rawTarget instanceof LivingEntity target) || !target.isAlive()) return;
            if (!(target instanceof OrientedBoxEntity boxEntity)) return;

            // Server reach sanity guard (prevents remote hit spoofing)
            double maxReach = player.entityInteractionRange() + 3.0D;
            if (player.distanceToSqr(target) > maxReach * maxReach) return;

            OrientedBoxManager manager = boxEntity.getOrientedBoxManager();
            if (manager == null) return;

            OrientedBox box = manager.getBox(payload.boneName());
            if (box == null) return;

            BoneHitResult result = new BoneHitResult(
                    payload.boneName(),
                    payload.hitLocation(),
                    box.getDamageMultiplier(),
                    true
            );

            manager.dispatchHit(player, target, payload.boneName(), payload.hitLocation());

            BoneHitEvent event = new BoneHitEvent(
                    player,
                    target,
                    result,
                    player.getEyePosition(),
                    payload.hitLocation()
            );
            NeoForge.EVENT_BUS.post(event);

            if (!event.isCanceled() && event.getDamageMultiplier() != 1.0F) {
                float baseAttack = (float) player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
                float scaledDamage = baseAttack * event.getDamageMultiplier();
                target.hurt(player.damageSources().playerAttack(player), scaledDamage);
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}