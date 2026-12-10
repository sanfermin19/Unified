package com.fermine.unified.collision;

import com.fermine.unified.Unified;
import com.fermine.unified.collision.BoneHitResult;
import com.fermine.unified.entity.OrientedBoxEntity;
import com.fermine.unified.network.C2SBoneHitPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

@EventBusSubscriber(modid = Unified.MODID, value = Dist.CLIENT)
public class ClientOrientedBoxAttackHandler {

    @SubscribeEvent
    public static void onClientAttack(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack()) return;

        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.level == null) return;

        float partialTick = mc.getTimer().getGameTimeDeltaPartialTick(true);
        double reach = player.entityInteractionRange();

        Vec3 eyePos = player.getEyePosition(partialTick);
        Vec3 viewVec = player.getViewVector(partialTick);
        Vec3 reachVec = eyePos.add(viewVec.scale(reach + 1.5D));

        AABB searchArea = player.getBoundingBox().inflate(reach + 1.5D);
        List<Entity> candidates = mc.level.getEntities(player, searchArea, e -> e instanceof OrientedBoxEntity);

        for (Entity target : candidates) {
            if (target instanceof OrientedBoxEntity boxEntity && boxEntity.getOrientedBoxManager() != null) {
                BoneHitResult result = boxEntity.performOrientedBoxTrace(player, eyePos, reachVec);
                if (result.isHit()) {
                    PacketDistributor.sendToServer(new C2SBoneHitPayload(
                            target.getId(),
                            result.getBoneName(),
                            result.hitLocation()
                    ));
                    break;
                }
            }
        }
    }
}