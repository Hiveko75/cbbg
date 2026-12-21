package com.qb20nh.cbbg.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.resource.ResourceDescriptor;
import com.mojang.blaze3d.resource.ResourceHandle;
import com.qb20nh.cbbg.render.FloatLevelPictures;
import net.minecraft.client.renderer.LevelRenderer;
import org.jspecify.annotations.NullMarked;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Creates the level's sky and clouds pictures in the main picture's float format. */
@NullMarked
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
  @WrapOperation(
      method = "render",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;createInternal(Ljava/lang/String;Lcom/mojang/blaze3d/resource/ResourceDescriptor;)Lcom/mojang/blaze3d/resource/ResourceHandle;"))
  // skipcq: JAVA-W0324
  private ResourceHandle<?> cbbg$floatSkyAndClouds(
      FrameGraphBuilder frame,
      String name,
      ResourceDescriptor<?> descriptor,
      Operation<ResourceHandle<?>> original) {
    return original.call(frame, name, FloatLevelPictures.describe(name, descriptor));
  }
}
