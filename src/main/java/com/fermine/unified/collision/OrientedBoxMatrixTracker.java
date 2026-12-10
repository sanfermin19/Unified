package com.fermine.unified.collision;

import com.fermine.unified.Unified;
import com.fermine.unified.collision.OrientedBox;
import com.fermine.unified.collision.OrientedBoxManager;
import com.fermine.unified.entity.OrientedBoxEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import org.joml.Matrix4f;

import java.util.Map;

@EventBusSubscriber(modid = Unified.MODID, value = Dist.CLIENT)
public class OrientedBoxMatrixTracker {

    private static final double DEFAULT_PADDING = 0.03D;

    @SubscribeEvent
    public static void onRenderLivingPost(RenderLivingEvent.Post<?, ?> event) {
        LivingEntity entity = event.getEntity();
        if (!(entity instanceof OrientedBoxEntity boxEntity)) return;

        OrientedBoxManager manager = boxEntity.getOrientedBoxManager();
        if (manager == null || manager.getBoxes().isEmpty()) return;

        EntityModel<?> model = event.getRenderer().getModel();
        if (!(model instanceof HierarchicalModel<?> hierarchicalModel)) return;

        Map<String, Matrix4f> matrices = boxEntity.getAnimatedBoneMatrices();
        ModelPart root = hierarchicalModel.root();

        PoseStack poseStack = new PoseStack();
        float yBodyRot = Mth.rotLerp(event.getPartialTick(), entity.yBodyRotO, entity.yBodyRot);
        poseStack.mulPose(Axis.YP.rotationDegrees(-yBodyRot + 180.0F));
        poseStack.scale(-1.0F, -1.0F, 1.0F);
        poseStack.translate(0.0F, -1.501F, 0.0F);

        // Single-pass traversal of the entire bone tree
        traverseAndRecord(root, manager.getBoxes(), matrices, poseStack);

        if (!matrices.isEmpty()) {
            manager.tick(entity, matrices);
        }
    }

    private static void traverseAndRecord(
            ModelPart current,
            Map<String, OrientedBox> trackedBoxes,
            Map<String, Matrix4f> outMatrices,
            PoseStack poseStack
    ) {
        current.children.forEach((name, child) -> {
            poseStack.pushPose();

            poseStack.translate(child.x / 16.0F, child.y / 16.0F, child.z / 16.0F);
            if (child.zRot != 0.0F) poseStack.mulPose(Axis.ZP.rotation(child.zRot));
            if (child.yRot != 0.0F) poseStack.mulPose(Axis.YP.rotation(child.yRot));
            if (child.xRot != 0.0F) poseStack.mulPose(Axis.XP.rotation(child.xRot));
            if (child.xScale != 1.0F || child.yScale != 1.0F || child.zScale != 1.0F) {
                poseStack.scale(child.xScale, child.yScale, child.zScale);
            }

            OrientedBox box = trackedBoxes.get(name);
            if (box != null) {
                if (!box.isInitializedFromModel()) {
                    AABB merged = computeMergedCubeAABB(child);
                    if (merged != null) {
                        box.setMergedModelBounds(merged);
                    }
                }
                outMatrices.put(name, new Matrix4f(poseStack.last().pose()));
            }

            traverseAndRecord(child, trackedBoxes, outMatrices, poseStack);
            poseStack.popPose();
        });
    }

    /**
     * Merges all cubes on a ModelPart into one unified, forgiving local AABB.
     */
    private static AABB computeMergedCubeAABB(ModelPart part) {
        if (part.cubes.isEmpty()) return null;

        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;

        for (ModelPart.Cube cube : part.cubes) {
            minX = Math.min(minX, cube.minX / 16.0D);
            minY = Math.min(minY, cube.minY / 16.0D);
            minZ = Math.min(minZ, cube.minZ / 16.0D);
            maxX = Math.max(maxX, cube.maxX / 16.0D);
            maxY = Math.max(maxY, cube.maxY / 16.0D);
            maxZ = Math.max(maxZ, cube.maxZ / 16.0D);
        }

        return new AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(DEFAULT_PADDING);
    }
}