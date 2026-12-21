package com.qb20nh.cbbg.render;

import com.mojang.blaze3d.resource.RenderTargetDescriptor;
import com.mojang.blaze3d.resource.ResourceDescriptor;
import com.mojang.renderpearl.api.GpuFormat;
import com.qb20nh.cbbg.Cbbg;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Gives the level's sky and clouds pictures the main picture's float format.
 *
 * <p>The game draws the sky and the clouds into pictures of their own and copies or samples them
 * into the main picture afterwards. They are 8 bit, so a soft gradient in them is cut into whole
 * 8-bit steps before it reaches the float main picture, and the dither at the end cannot bring
 * back what was rounded away: the sky shows bands. While the main picture is one CBBG made float,
 * these two follow it; every pass that draws into them then gets its float layout from {@link
 * FloatRenderPasses#forAttachments} like a pass into the main picture.
 *
 * <p>{@code -Dcbbg.floatLevelPictures=false} switches this off, to compare.
 */
@NullMarked
public final class FloatLevelPictures {
  private static final boolean ENABLED =
      !"false".equalsIgnoreCase(System.getProperty("cbbg.floatLevelPictures"));

  private static @Nullable GpuFormat announced;

  private FloatLevelPictures() {}

  /** The description to create this frame's picture from: float for the sky and the clouds. */
  public static ResourceDescriptor<?> describe(String name, ResourceDescriptor<?> descriptor) {
    if (!ENABLED || !("sky".equals(name) || "clouds".equals(name))) return descriptor;
    if (!(descriptor instanceof RenderTargetDescriptor target)) return descriptor;
    var color = target.color();
    if (color == null || color.format() != GpuFormat.RGBA8_UNORM) return descriptor;
    GpuFormat format = mainFloatFormat();
    if (format == null) return descriptor;
    if (announced != format) {
      announced = format;
      Cbbg.LOGGER.info("Sky and clouds pictures use {} like the main picture", format);
    }
    return new RenderTargetDescriptor(
        target.width(),
        target.height(),
        new RenderTargetDescriptor.TextureProperties(color.clearColor(), format),
        target.depth());
  }

  /** The format of the main colour texture when it is a float one CBBG allocated, else null. */
  private static @Nullable GpuFormat mainFloatFormat() {
    var texture = Minecraft.getInstance().gameRenderer.mainRenderTarget().getColorTexture();
    if (texture == null || !FloatAttachments.isMainColor(texture)) return null;
    GpuFormat format = texture.getFormat();
    return format == GpuFormat.RGBA16_FLOAT || format == GpuFormat.RGBA32_FLOAT ? format : null;
  }
}
