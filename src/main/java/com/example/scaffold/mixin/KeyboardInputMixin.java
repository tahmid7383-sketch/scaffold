package com.example.scaffold.mixin;

import com.example.scaffold.ScaffoldMod;
import net.minecraft.client.input.Input;
import net.minecraft.client.input.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin extends Input {
    @Inject(method = "tick", at = @At("TAIL"))
    private void scaffold$forceSneak(boolean slowDown, float slowDownFactor, CallbackInfo ci) {
        if (ScaffoldMod.wantSneak) {
            this.sneaking = true;
        }
    }
}
