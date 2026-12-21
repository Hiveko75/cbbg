package com.qb20nh.cbbg.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.qb20nh.cbbg.render.FloatPipelineWarmUp;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.client.renderer.ShaderManager;
import org.jspecify.annotations.NullMarked;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Compiles the float pipeline variants with the game's own pipelines during a resource reload. */
@NullMarked
@Mixin(ShaderManager.class)
abstract class ShaderManagerMixin {
  @ModifyReturnValue(method = "compilePipelines", at = @At("RETURN"))
  // skipcq: JAVA-W0324
  private static CompletableFuture<List<CompiledRenderPipeline>> cbbg$compileFloatVariants(
      CompletableFuture<List<CompiledRenderPipeline>> required,
      PipelineBuilder builder,
      ShaderSource shaderSource,
      List<PipelineCache.Key> keys,
      Executor background,
      Executor main) {
    return FloatPipelineWarmUp.compileAlongside(
        required, builder, shaderSource, keys, background, main);
  }

  @ModifyArg(
      method = "apply",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lcom/mojang/blaze3d/systems/RenderSystem;setCurrentPipelineCache(Lcom/mojang/blaze3d/pipeline/PipelineCache;)Lcom/mojang/blaze3d/pipeline/PipelineCache;"))
  // skipcq: JAVA-W0324
  private PipelineCache cbbg$insertFloatVariants(PipelineCache cache) {
    FloatPipelineWarmUp.insertInto(cache);
    return cache;
  }
}
