package com.goodcontent.runtimetestsupport.mixin.diagnostics;

import com.goodcontent.runtimetestsupport.gameplay.GameplayCutDriver;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Only the vanilla idle-input release site may be skipped by this NONSHIPPING driver. */
@Mixin(Minecraft.class)
public abstract class GameplayCutIdleReleaseMixin {
    @Redirect(method = "continueAttack(Z)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;stopDestroyBlock()V"), require = 1, allow = 1)
    private void bc$idleRelease(MultiPlayerGameMode mode, boolean attacking) {
        if (!GameplayCutDriver.suppressIdleRelease(mode, attacking)) mode.stopDestroyBlock();
    }
}
