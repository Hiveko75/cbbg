package com.qb20nh.cbbg.compat;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout.Subpass;
import com.qb20nh.cbbg.render.FloatPipelineWarmUp;
import org.jspecify.annotations.NullMarked;

/** Optional entry point for dynamic pipelines absent from the game's resource-load batch. */
@NullMarked
public final class PipelineWarmUp {
  private PipelineWarmUp() {}

  /** Call after the base pipeline is ready. Leaves compilation and lifetime with the game. */
  public static boolean warm(RenderPipeline pipeline, Subpass base) {
    return RenderSystem.isOnRenderThread() && FloatPipelineWarmUp.warmDynamic(pipeline, base);
  }
}
