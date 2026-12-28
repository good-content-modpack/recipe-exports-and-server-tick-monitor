package com.goodcontent.runtimetestsupport.mixin.diagnostics;

import com.goodcontent.runtimetestsupport.DeepVoidTickProbe;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.Event;
import net.sombrius.thedeepvoid.configuration.DeepVoidConfigConfiguration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Only the reviewed native END-tick config read receives a disposable negative control. */
@Mixin(targets = "net.sombrius.thedeepvoid.procedures.IfPlayerFallsInVoidProcedure", remap = false)
public abstract class DeepVoidControlMixin {
    @Redirect(method = "execute(Lnet/minecraftforge/eventbus/api/Event;DDLnet/minecraft/world/entity/Entity;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraftforge/common/ForgeConfigSpec$ConfigValue;get()Ljava/lang/Object;", ordinal = 0, remap = false),
            require = 1, allow = 1, remap = false)
    private static Object scopedVoidTransportRead(ForgeConfigSpec.ConfigValue<?> config, Event event, double x, double z, Entity actor) {
        Object configured = config.get();
        return config == DeepVoidConfigConfiguration.PLAYERSTELEPORTINVOID && DeepVoidTickProbe.consumeDisabledRead(event, actor)
                ? Boolean.FALSE : configured;
    }
}
