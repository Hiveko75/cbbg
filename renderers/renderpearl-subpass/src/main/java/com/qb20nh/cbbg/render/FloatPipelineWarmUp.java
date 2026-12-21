package com.qb20nh.cbbg.render;

import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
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
 * <p>The reload waits for the variants, so the work stays behind the loading screen. A variant that
 * fails is left out and is compiled on first use as before; it never fails the reload. Pipelines
 * the game does not compile at load are not covered. {@code -Dcbbg.floatPipelineWarmUp=false}
 * switches this off, to compare.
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
    discardPending();
    GpuFormat format = ENABLED ? mainFloatFormat() : null;
    if (format == null) return required;
    long startNanos = System.nanoTime();
    List<PipelineCache.Key> variants = new ArrayList<>();
    List<CompletableFuture<Optional<CompiledRenderPipeline>>> compiled = new ArrayList<>();
    Set<PipelineCache.Key> seen = new HashSet<>(keys);
    CompletableFuture<List<CompiledRenderPipeline>> result = required;
    for (PipelineCache.Key key : keys) {
      var subpass = FloatRenderPasses.floatSubpass(key.subpass(), format);
      if (subpass == null) continue;
      var variant = new PipelineCache.Key(key.pipeline(), subpass);
      if (!seen.add(variant)) continue;
      var future =
          builder
              .compilePipeline(key.pipeline(), subpass, shaderSource, background)
              .thenApplyAsync(stage -> Optional.ofNullable(stage.finishCompile()), main);
      variants.add(variant);
      compiled.add(future);
      result =
          result.thenCombine(
              future.handle((ignoredPipeline, ignoredFailure) -> true),
              (pipelines, ignored) -> pipelines);
    }
    if (!variants.isEmpty()) pending = new Batch(variants, compiled, startNanos);
    return result;
  }

  /** Puts the finished variants into the cache the game is about to use. */
  public static void insertInto(PipelineCache cache) {
    Batch batch = pending;
    pending = null;
    if (batch == null) return;
    int inserted = 0;
    for (int i = 0; i < batch.keys().size(); i++) {
      CompiledRenderPipeline pipeline = finished(batch.compiled().get(i));
      if (pipeline == null) continue;
      cache.insert(batch.keys().get(i), pipeline);
      inserted++;
    }
    Cbbg.LOGGER.info(
        "Compiled {} of {} float pipeline variants while resources loaded ({} ms after start)",
        inserted,
        batch.keys().size(),
        (System.nanoTime() - batch.startNanos()) / 1_000_000L);
  }

  /** The variants of a reload that never reached the cache: close the ones that are finished. */
  private static void discardPending() {
    Batch batch = pending;
    pending = null;
    if (batch == null) return;
    for (var future : batch.compiled()) {
      CompiledRenderPipeline pipeline = finished(future);
      if (pipeline != null) pipeline.close();
    }
  }

  private static @Nullable CompiledRenderPipeline finished(
      CompletableFuture<Optional<CompiledRenderPipeline>> future) {
    // finishCompile gives null for a pipeline that failed to compile, as for the game's own.
    if (!future.isDone() || future.isCompletedExceptionally()) return null;
    return future.join().orElse(null);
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
