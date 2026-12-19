package com.qb20nh.cbbg.render;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.qb20nh.cbbg.CbbgClient;
import com.qb20nh.cbbg.config.CbbgConfig;
import com.qb20nh.cbbg.config.CbbgConfig.PixelFormat;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/** Allocates a color attachment using the shared precision policy. */
@NullMarked
public final class FloatAttachments {
  private static final Set<GpuTexture> MAIN_COLORS =
      Collections.newSetFromMap(new WeakHashMap<>());

  private FloatAttachments() {}

  public static GpuTexture createMainOrOriginal(
      boolean mainTarget,
      GpuDevice device,
      @Nullable Supplier<String> label,
      int usage,
      GpuFormat original,
      int width,
      int height,
      int depthOrLayers,
      int mipLevels) {
    GpuTexture texture =
        allocate(
            mainTarget, device, label, usage, original, width, height, depthOrLayers, mipLevels);
    if (mainTarget) MAIN_COLORS.add(texture);
    return texture;
  }

  /**
   * Whether this colour texture was allocated here for a main target. Another mod can show a
   * texture of its own in the main target's place (an anti-aliasing pass that keeps its already
   * rounded 8-bit result as the picture for the rest of the frame). Such a texture says nothing
   * about the formats this device supports, and it has nothing left to dither.
   */
  public static boolean isMainColor(@Nullable GpuTexture texture) {
    return texture != null && MAIN_COLORS.contains(texture);
  }

  private static GpuTexture allocate(
      boolean mainTarget,
      GpuDevice device,
      @Nullable Supplier<String> label,
      int usage,
      GpuFormat original,
      int width,
      int height,
      int depthOrLayers,
      int mipLevels) {
    if (mainTarget && original == GpuFormat.RGBA8_UNORM) {
      CbbgConfig config = CbbgConfig.get();
      if (CbbgClient.isEnabled()) {
        return create(
            device, label, usage, config.pixelFormat(), width, height, depthOrLayers, mipLevels);
      }
    }
    if (!mainTarget && MenuBlurScope.format() != null && original == MenuBlurScope.format()) {
      String name = label == null ? null : label.get();
      if (name != null && name.startsWith("FBO ")) {
        return create(
            device,
            label,
            usage,
            original == GpuFormat.RGBA32_FLOAT ? PixelFormat.RGBA32F : PixelFormat.RGBA16F,
            width,
            height,
            depthOrLayers,
            mipLevels);
      }
    }
    return device.createTexture(label, usage, original, width, height, depthOrLayers, mipLevels);
  }

  public static GpuTexture create(
      GpuDevice device,
      @Nullable Supplier<String> label,
      int usage,
      PixelFormat requested,
      int width,
      int height,
      int depthOrLayers,
      int mipLevels) {
    GpuFormat format =
        FormatPolicy.requestedFormat(requested) == PixelFormat.RGBA16F
            ? GpuFormat.RGBA16_FLOAT
            : GpuFormat.RGBA8_UNORM;
    return device.createTexture(label, usage, format, width, height, depthOrLayers, mipLevels);
  }
}
