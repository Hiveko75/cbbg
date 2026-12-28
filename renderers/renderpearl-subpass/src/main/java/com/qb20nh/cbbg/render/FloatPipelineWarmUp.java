package com.qb20nh.cbbg.render;

import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout.Subpass;
import com.qb20nh.cbbg.Cbbg;
import com.qb20nh.cbbg.CbbgClient;
import com.qb20nh.cbbg.config.CbbgConfig;
import com.qb20nh.cbbg.config.CbbgConfig.PixelFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Compiles the float variants of the game's pipelines while resources load.
 *
 * <p>The game compiles its pipelines for its own 8-bit layouts during a resource reload. A pass to
 * CBBG's float main target needs each pipeline once more for the float layout, and without this
 * that copy is compiled on the render thread the first time the pipeline is drawn, in the middle of
 * play. Here every pipeline the game compiles for a reload is compiled for the float layout as
 * well, the same way and on the same executors, and the results go into the game's pipeline cache
 * before it comes into use.
 *
 * <p>The reload waits for this work, so it stays behind the loading screen. Nothing here can fail
 * the reload: a variant that cannot be scheduled or compiled is left out and is compiled on first
 * use as before. Dynamic pipelines can opt in via the public warm-up API. {@code
 * -Dcbbg.floatPipelineWarmUp=false} switches this off, to compare.
 */
@NullMarked
public final class FloatPipelineWarmUp {
  private static final boolean ENABLED =
      !"false".equalsIgnoreCase(System.getProperty("cbbg.floatPipelineWarmUp"));

  private static @Nullable Batch pending;

  private FloatPipelineWarmUp() {}

  /** Starts the float variants of these keys; the returned future also waits for them. */
  public static CompletableFuture<List<CompiledRenderPipeline>> compileAlongside(
      CompletableFuture<List<CompiledRenderPipeline>> required,
      PipelineBuilder builder,
      ShaderSource shaderSource,
      List<PipelineCache.Key> keys,
      Executor background,
      Executor main) {
    try {
      discardPending();
      GpuFormat format = ENABLED ? mainFloatFormat() : null;
      if (format == null) return required;
      Batch batch = new Batch(new ArrayList<>(), new ArrayList<>(), System.nanoTime());
      pending = batch;
      Set<PipelineCache.Key> seen = new HashSet<>(keys);
      for (PipelineCache.Key key : keys) {
        schedule(batch, floatKey(key, format), seen, builder, shaderSource, background, main);
      }
      CompletableFuture<List<CompiledRenderPipeline>> result = required;
      for (var future : batch.compiled()) {
        result =
            result.thenCombine(
                future.handle((ignoredPipeline, ignoredFailure) -> true),
                (pipelines, ignored) -> pipelines);
      }
      return result;
    } catch (RuntimeException | LinkageError failure) {
      Cbbg.LOGGER.warn("Float pipeline warm-up skipped for this resource load", failure);
      return required;
    }
  }

  /** Puts the finished variants into the cache the game is about to use. */
  public static void insertInto(PipelineCache cache) {
    Batch batch = pending;
    pending = null;
    if (batch == null || batch.keys().isEmpty()) return;
    int inserted = 0;
    for (int i = 0; i < batch.keys().size(); i++) {
      var future = batch.compiled().get(i);
      CompiledRenderPipeline pipeline = finished(future);
      if (pipeline == null) {
        closeWhenDone(future);
        continue;
      }
      try {
        cache.insert(batch.keys().get(i), pipeline);
        inserted++;
      } catch (RuntimeException failure) {
        Cbbg.LOGGER.warn("Could not keep a pipeline compiled ahead of use", failure);
        pipeline.close();
      }
    }
    Cbbg.LOGGER.info(
        "Compiled {} of {} float pipeline variants while resources loaded ({} ms after start)",
        inserted,
        batch.keys().size(),
        (System.nanoTime() - batch.startNanos()) / 1_000_000L);
  }

  private static PipelineCache.@Nullable Key floatKey(PipelineCache.Key key, GpuFormat format) {
    var subpass = FloatRenderPasses.floatSubpass(key.subpass(), format);
    return subpass == null ? null : new PipelineCache.Key(key.pipeline(), subpass);
  }

  /** Starts one variant; one that cannot be started is logged and left to its first use. */
  private static void schedule(
      Batch batch,
      PipelineCache.@Nullable Key key,
      Set<PipelineCache.Key> seen,
      PipelineBuilder builder,
      ShaderSource shaderSource,
      Executor background,
      Executor main) {
    if (key == null || !seen.add(key)) return;
    try {
      var future =
          builder
              .compilePipeline(key.pipeline(), key.subpass(), shaderSource, background)
              .thenApplyAsync(stage -> Optional.ofNullable(stage.finishCompile()), main);
      batch.keys().add(key);
      batch.compiled().add(future);
    } catch (RuntimeException failure) {
      Cbbg.LOGGER.warn("Could not start compiling {} ahead of use", key.pipeline(), failure);
    }
  }

  /** The variants of a reload that never reached the cache are closed as they finish. */
  private static void discardPending() {
    Batch batch = pending;
    pending = null;
    if (batch == null) return;
    for (var future : batch.compiled()) {
      closeWhenDone(future);
    }
  }

  private static void closeWhenDone(CompletableFuture<Optional<CompiledRenderPipeline>> future) {
    var _ = future.thenAccept(pipeline -> pipeline.ifPresent(CompiledRenderPipeline::close));
  }

  private static @Nullable CompiledRenderPipeline finished(
      CompletableFuture<Optional<CompiledRenderPipeline>> future) {
    // finishCompile gives null for a pipeline that failed to compile, as for the game's own.
    if (!future.isDone() || future.isCompletedExceptionally()) return null;
    return future.join().orElse(null);
  }

  /** For caller-owned dynamic pipelines only. No pending batch or extra compiled objects to retain. */
  public static boolean warmDynamic(RenderPipeline pipeline, Subpass base) {
    if (!ENABLED) return false;
    try {
      if (!CbbgClient.isEnabled()) return false;
      GpuFormat format = mainFloatFormat();
      // The title screen can still be 8-bit before entering a float world. Prefer the
      // effective mode, then accept an already live 16- or 32-bit main target.
      if (format == null) {
        var texture = Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTexture();
        if (texture == null) return false;
        format = texture.getFormat();
        if (format != GpuFormat.RGBA16_FLOAT && format != GpuFormat.RGBA32_FLOAT) return false;
      }
      var pass = FloatRenderPasses.floatSubpass(base, format);
      return pass != null && RenderSystem.getCompiledPipelineNullable(pipeline, pass) != null;
    } catch (RuntimeException | LinkageError failure) {
      Cbbg.LOGGER.warn("Skipping optional float pipeline warm-up", failure);
      return false;
    }
  }

  /** The format {@link FloatAttachments} gives a main colour texture now, or null for 8 bit. */
  private static @Nullable GpuFormat mainFloatFormat() {
    if (!CbbgClient.isEnabled()) return null;
    PixelFormat requested = FormatPolicy.requestedFormat(CbbgConfig.get().pixelFormat());
    return requested == PixelFormat.RGBA16F ? GpuFormat.RGBA16_FLOAT : null;
  }

  private record Batch(
      List<PipelineCache.Key> keys,
      List<CompletableFuture<Optional<CompiledRenderPipeline>>> compiled,
      long startNanos) {}
}
