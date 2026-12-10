package com.fermine.unified.network;

import com.fermine.unified.Unified;
import com.fermine.unified.navigation.robyn.RobynSpline;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight server-to-client snapshot of an entity's MacroField anchors and Robyn* splines
 * for F3+B in-world visual debugging.
 */
public record SyncRobynDebugPayload(
        int entityId,
        double detectionRadius,
        List<Vec3> macroAnchors,
        List<RobynSpline> splines
) implements CustomPacketPayload {

    public static final Type<SyncRobynDebugPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Unified.MODID, "sync_robyn_debug"));

    public static final StreamCodec<FriendlyByteBuf, SyncRobynDebugPayload> STREAM_CODEC =
            StreamCodec.of(SyncRobynDebugPayload::encode, SyncRobynDebugPayload::decode);

    private static void encode(FriendlyByteBuf buf, SyncRobynDebugPayload payload) {
        buf.writeVarInt(payload.entityId);
        buf.writeDouble(payload.detectionRadius);

        buf.writeVarInt(payload.macroAnchors.size());
        for (Vec3 anchor : payload.macroAnchors) {
            writeVec3(buf, anchor);
        }

        buf.writeVarInt(payload.splines.size());
        for (RobynSpline spline : payload.splines) {
            writeVec3(buf, spline.getStart());
            writeVec3(buf, spline.getControl());
            writeVec3(buf, spline.getEnd());
        }
    }

    private static SyncRobynDebugPayload decode(FriendlyByteBuf buf) {
        int entityId = buf.readVarInt();
        double detectionRadius = buf.readDouble();

        int anchorCount = buf.readVarInt();
        List<Vec3> anchors = new ArrayList<>(anchorCount);
        for (int i = 0; i < anchorCount; i++) {
            anchors.add(readVec3(buf));
        }

        int splineCount = buf.readVarInt();
        List<RobynSpline> splines = new ArrayList<>(splineCount);
        for (int i = 0; i < splineCount; i++) {
            Vec3 start = readVec3(buf);
            Vec3 control = readVec3(buf);
            Vec3 end = readVec3(buf);
            splines.add(new RobynSpline(start, control, end));
        }

        return new SyncRobynDebugPayload(entityId, detectionRadius, anchors, splines);
    }

    private static void writeVec3(FriendlyByteBuf buf, Vec3 vec) {
        buf.writeDouble(vec.x);
        buf.writeDouble(vec.y);
        buf.writeDouble(vec.z);
    }

    private static Vec3 readVec3(FriendlyByteBuf buf) {
        return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}