package com.fermine.unified.network;

import com.fermine.unified.Unified;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber(modid = Unified.MODID)
public class UnifiedNetwork {

    private static final Map<Integer, SyncRobynDebugPayload> CLIENT_DEBUG_CACHE = new ConcurrentHashMap<>();

    @SubscribeEvent
    public static void onRegisterPayloadHandlers(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(
                SyncRobynDebugPayload.TYPE,
                SyncRobynDebugPayload.STREAM_CODEC,
                UnifiedNetwork::handleClientDebugSync
        );

        registrar.playToServer(
                C2SBoneHitPayload.TYPE,
                C2SBoneHitPayload.STREAM_CODEC,
                C2SBoneHitPayload::handleServer
        );
    }

    private static void handleClientDebugSync(SyncRobynDebugPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (payload.macroAnchors().isEmpty() && payload.splines().isEmpty()) {
                CLIENT_DEBUG_CACHE.remove(payload.entityId());
            } else {
                CLIENT_DEBUG_CACHE.put(payload.entityId(), payload);
            }
        });
    }

    @Nullable
    public static SyncRobynDebugPayload getDebugData(int entityId) {
        return CLIENT_DEBUG_CACHE.get(entityId);
    }

    public static void clearClientCache() {
        CLIENT_DEBUG_CACHE.clear();
    }
}