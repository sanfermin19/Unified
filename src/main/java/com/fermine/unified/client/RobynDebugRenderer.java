package com.fermine.unified.client;

import com.fermine.unified.Unified;
import com.fermine.unified.collision.OrientedBox;
import com.fermine.unified.collision.OrientedBoxManager;
import com.fermine.unified.entity.OrientedBoxEntity;
import com.fermine.unified.navigation.robyn.RobynSpline;
import com.fermine.unified.network.SyncRobynDebugPayload;
import com.fermine.unified.network.UnifiedNetwork;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.List;
import java.util.Map;

@EventBusSubscriber(modid = Unified.MODID, value = Dist.CLIENT)
public class RobynDebugRenderer {

    @SubscribeEvent
    public static void onClientDisconnect(ClientPlayerNetworkEvent.LoggingOut event) {
        UnifiedNetwork.clearClientCache();
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.getEntityRenderDispatcher().shouldRenderHitBoxes()) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        VertexConsumer lineBuffer = bufferSource.getBuffer(RenderType.lines());

        Vec3 camPos = event.getCamera().getPosition();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);

        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);

        for (Entity entity : mc.level.entitiesForRendering()) {
            Vec3 entityPos = entity.getPosition(partialTick);

            // 1. Bone-Attached Merged OBB Hitboxes (Weakpoint Color-Coded)
            if (entity instanceof OrientedBoxEntity boxEntity) {
                renderEntityOrientedBoxes(poseStack, lineBuffer, entityPos, boxEntity);
            }

            // 2. Robyn* Navigation & Awareness Envelopes
            SyncRobynDebugPayload debug = UnifiedNetwork.getDebugData(entity.getId());
            if (debug != null) {
                renderRobynNavigationDebug(poseStack, lineBuffer, entityPos, debug);
            }
        }

        poseStack.popPose();
        bufferSource.endBatch(RenderType.lines());
    }

    private static void renderEntityOrientedBoxes(
            PoseStack poseStack,
            VertexConsumer lineBuffer,
            Vec3 entityPos,
            OrientedBoxEntity boxEntity
    ) {
        OrientedBoxManager manager = boxEntity.getOrientedBoxManager();
        Map<String, Matrix4f> matrices = boxEntity.getAnimatedBoneMatrices();
        if (manager == null || matrices == null || matrices.isEmpty()) {
            return;
        }

        for (Map.Entry<String, OrientedBox> entry : manager.getBoxes().entrySet()) {
            Matrix4f boneMatrix = matrices.get(entry.getKey());
            if (boneMatrix == null) continue;

            OrientedBox box = entry.getValue();
            float mult = box.getDamageMultiplier();

            // Color-code by weakpoint multiplier:
            // > 1.0 = Crimson weakpoint | < 1.0 = Steel-blue armored | == 1.0 = Bright emerald
            float r = (mult > 1.0F) ? 1.0f : (mult < 1.0F ? 0.25f : 0.0f);
            float g = (mult > 1.0F) ? 0.2f : (mult < 1.0F ? 0.65f : 1.0f);
            float b = (mult > 1.0F) ? 0.25f : (mult < 1.0F ? 1.0f : 0.35f);

            poseStack.pushPose();
            poseStack.translate(entityPos.x, entityPos.y, entityPos.z);
            poseStack.last().pose().mul(boneMatrix);

            LevelRenderer.renderLineBox(poseStack, lineBuffer, box.getLocalBox(), r, g, b, 1.0f);

            poseStack.popPose();
        }
    }

    private static void renderRobynNavigationDebug(
            PoseStack poseStack,
            VertexConsumer lineBuffer,
            Vec3 entityPos,
            SyncRobynDebugPayload debug
    ) {
        // Cyan Wireframe: unified:detection_radius envelope
        double r = debug.detectionRadius();
        AABB radiusBox = new AABB(
                entityPos.x - r, entityPos.y - r, entityPos.z - r,
                entityPos.x + r, entityPos.y + r, entityPos.z + r
        );
        LevelRenderer.renderLineBox(poseStack, lineBuffer, radiusBox, 0.2f, 0.85f, 1.0f, 0.35f);

        // Gold Boxes + Connector: Coarse MacroField Anchors
        List<Vec3> anchors = debug.macroAnchors();
        Vec3 prevAnchor = entityPos;
        for (Vec3 anchor : anchors) {
            AABB anchorBox = new AABB(
                    anchor.add(-0.15, -0.15, -0.15),
                    anchor.add(0.15, 0.15, 0.15)
            );
            LevelRenderer.renderLineBox(poseStack, lineBuffer, anchorBox, 1.0f, 0.75f, 0.1f, 0.95f);
            drawLine(poseStack, lineBuffer, prevAnchor, anchor, 1.0f, 0.75f, 0.1f, 0.55f);
            prevAnchor = anchor;
        }

        // Smooth Quadratic Bézier Splines + Yellow Control Point Handles
        List<RobynSpline> splines = debug.splines();
        for (int c = 0; c < splines.size(); c++) {
            RobynSpline spline = splines.get(c);
            List<Vec3> samples = spline.samplePoints(16);

            float red = (c >= 2) ? 0.85f : 0.0f;
            float green = (c == 0) ? 1.0f : ((c == 1) ? 0.85f : 0.25f);
            float blue = (c == 0) ? 0.3f : 1.0f;

            for (int i = 0; i < samples.size() - 1; i++) {
                drawLine(poseStack, lineBuffer, samples.get(i), samples.get(i + 1), red, green, blue, 1.0f);
            }

            Vec3 ctrl = spline.getControl();
            AABB ctrlBox = new AABB(ctrl.add(-0.08, -0.08, -0.08), ctrl.add(0.08, 0.08, 0.08));
            LevelRenderer.renderLineBox(poseStack, lineBuffer, ctrlBox, 1.0f, 1.0f, 0.2f, 0.9f);
            drawLine(poseStack, lineBuffer, spline.getStart(), ctrl, 1.0f, 1.0f, 0.2f, 0.4f);
            drawLine(poseStack, lineBuffer, ctrl, spline.getEnd(), 1.0f, 1.0f, 0.2f, 0.4f);
        }
    }

    private static void drawLine(
            PoseStack poseStack,
            VertexConsumer buffer,
            Vec3 start,
            Vec3 end,
            float r,
            float g,
            float b,
            float a
    ) {
        PoseStack.Pose last = poseStack.last();
        buffer.addVertex(last, (float) start.x, (float) start.y, (float) start.z)
                .setColor(r, g, b, a)
                .setNormal(last, 0.0f, 1.0f, 0.0f);
        buffer.addVertex(last, (float) end.x, (float) end.y, (float) end.z)
                .setColor(r, g, b, a)
                .setNormal(last, 0.0f, 1.0f, 0.0f);
    }
}