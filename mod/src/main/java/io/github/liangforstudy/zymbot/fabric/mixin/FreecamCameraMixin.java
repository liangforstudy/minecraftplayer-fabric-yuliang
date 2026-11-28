package io.github.liangforstudy.zymbot.fabric.mixin;

import io.github.liangforstudy.zymbot.fabric.FreecamHooks;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/**
 * Freecam (issue #16): the camera entity stays the player; while the freecam is on, the view is put at the
 * freecam's position and direction each frame instead (Meteor's way), and marked detached so the player
 * is drawn. 26.2 places the camera in alignWithEntity; 1.21.x in setup.
 */
@Mixin(Camera.class)
public abstract class FreecamCameraMixin {
    @Shadow private boolean detached;

    /** This frame's partial tick, for smooth flying between ticks. */
    @Unique private static float zymbot$partial;

    //? if >=26.2 {
    /*@Inject(method = "alignWithEntity", at = @At("HEAD"))
    private void zymbot$freecamPartial(float partialTicks, CallbackInfo ci) {
        zymbot$partial = partialTicks;
    }

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void zymbot$freecamDetached(float partialTicks, CallbackInfo ci) {
        if (FreecamHooks.active()) detached = true;
    }

    @ModifyArgs(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setPosition(DDD)V"))
    *///?} else {
    @Inject(method = "setup", at = @At("HEAD"))
    private void zymbot$freecamPartial(net.minecraft.world.level.BlockGetter level, net.minecraft.world.entity.Entity entity,
                                       boolean thirdPerson, boolean mirror, float partialTick, CallbackInfo ci) {
        zymbot$partial = partialTick;
    }

    @Inject(method = "setup", at = @At("TAIL"))
    private void zymbot$freecamDetached(net.minecraft.world.level.BlockGetter level, net.minecraft.world.entity.Entity entity,
                                        boolean thirdPerson, boolean mirror, float partialTick, CallbackInfo ci) {
        if (FreecamHooks.active()) detached = true;
    }

    @ModifyArgs(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setPosition(DDD)V"))
    //?}
    private void zymbot$freecamPosition(Args args) {
        if (!FreecamHooks.active()) return;
        args.set(0, FreecamHooks.x(zymbot$partial));
        args.set(1, FreecamHooks.y(zymbot$partial));
        args.set(2, FreecamHooks.z(zymbot$partial));
    }

    //? if >=26.2 {
    /*@ModifyArgs(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setRotation(FF)V"))
    *///?} else {
    @ModifyArgs(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setRotation(FF)V"))
    //?}
    private void zymbot$freecamRotation(Args args) {
        if (!FreecamHooks.active()) return;
        args.set(0, FreecamHooks.yaw());
        args.set(1, FreecamHooks.pitch());
    }

    /** In third person (F5) the game pulls the view back from the player; the freecam stays where it is. */
    @Inject(method = "getMaxZoom", at = @At("HEAD"), cancellable = true)
    private void zymbot$freecamNoZoom(float distance, CallbackInfoReturnable<Float> cir) {
        if (FreecamHooks.active()) cir.setReturnValue(0f);
    }
}
