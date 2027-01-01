package dev.betterweather.client;

import dev.betterweather.FallenTree;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Block;
import org.joml.Quaternionf;

class FallenTreeRenderer extends EntityRenderer<FallenTree> {
    private final BlockRenderDispatcher blocks;

    FallenTreeRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.blocks = context.getBlockRenderDispatcher();
    }

    @Override
    public void render(FallenTree tree, float yaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        float t = Math.min(1f, (tree.tickCount + partialTick) / (float) FallenTree.FALL_TIME);
        // slow to start, then faster; one small bounce when the crown hits
        float swing = Math.min(1f, t / 0.82f);
        float bounce = t > 0.82f ? Mth.sin((t - 0.82f) / 0.18f * Mth.PI) * 0.09f : 0f;
        float angle = (float) (Math.PI / 2) * (float) Math.pow(swing, 2.4) - bounce;
        double heading = Math.toRadians(tree.heading());
        float dx = (float) Math.sin(heading), dz = (float) -Math.cos(heading);

        pose.pushPose();
        pose.mulPose(new Quaternionf().rotationAxis(angle, dz, 0, -dx));
        int[] offsets = tree.offsets();
        for (int i = 0; i < tree.states().length; i++) {
            pose.pushPose();
            pose.translate(offsets[i * 3] - 0.5, offsets[i * 3 + 1], offsets[i * 3 + 2] - 0.5);
            blocks.renderSingleBlock(Block.stateById(tree.states()[i]), pose, buffers, light, OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
        pose.popPose();
        super.render(tree, yaw, partialTick, pose, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(FallenTree tree) {
        return InventoryMenu.BLOCK_ATLAS;
    }
}
