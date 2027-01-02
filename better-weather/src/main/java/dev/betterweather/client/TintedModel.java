package dev.betterweather.client;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.util.ArrayList;
import java.util.List;

/** The same model, with every face tintable so it can be darkened when wet. */
class TintedModel extends BakedModelWrapper<BakedModel> {
    TintedModel(BakedModel original) {
        super(original);
    }

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random) {
        return tint(state, super.getQuads(state, side, random));
    }

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random, ModelData data, RenderType type) {
        return tint(state, super.getQuads(state, side, random, data, type));
    }

    private static List<BakedQuad> tint(BlockState state, List<BakedQuad> quads) {
        if (state == null || quads.isEmpty()) return quads;
        List<BakedQuad> out = new ArrayList<>(quads.size());
        for (BakedQuad q : quads) {
            out.add(new BakedQuad(q.getVertices(), 0, q.getDirection(), q.getSprite(), q.isShade()));
        }
        return out;
    }
}
