package com.goodcontent.runtimetestsupport.mixin.diagnostics;

import com.goodcontent.runtimetestsupport.gameplay.PlayerLifecycleClientProbe;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Read-only witness after vanilla applies the server's position update. */
@Mixin(ClientPacketListener.class)
public abstract class LifecycleClientPositionMixin {
    @Inject(method = "handleMovePlayer", at = @At("RETURN"), require = 1)
    private void bc$observeAppliedPosition(ClientboundPlayerPositionPacket packet, CallbackInfo callback) {
        PlayerLifecycleClientProbe.positionApplied((ClientPacketListener) (Object) this);
    }
}
