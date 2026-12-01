package com.furygolem.client;

import com.furygolem.FuryGolemMod;
import com.furygolem.entity.FuryGolem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.IronGolemModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.EyesLayer;
import net.minecraft.resources.ResourceLocation;

/** Re-uses the vanilla iron golem model, scaled up, with a custom skin and a glowing eye layer. */
public class FuryGolemRenderer extends MobRenderer<FuryGolem, IronGolemModel<FuryGolem>> {
    private static final ResourceLocation TEXTURE =
            new ResourceLocation(FuryGolemMod.MOD_ID, "textures/entity/fury_golem.png");
    private static final ResourceLocation EYES =
            new ResourceLocation(FuryGolemMod.MOD_ID, "textures/entity/fury_golem_eyes.png");

    private static final float SCALE = 2.2F;

    public FuryGolemRenderer(EntityRendererProvider.Context context) {
        super(context, new IronGolemModel<>(context.bakeLayer(ModelLayers.IRON_GOLEM)), 3.0F);
        this.addLayer(new EyesLayer<FuryGolem, IronGolemModel<FuryGolem>>(this) {
            @Override
            public RenderType renderType() {
                return RenderType.eyes(EYES);
            }
        });
    }

    @Override
    protected void scale(FuryGolem golem, PoseStack poseStack, float partialTick) {
        poseStack.scale(SCALE, SCALE, SCALE);
    }

    @Override
    public ResourceLocation getTextureLocation(FuryGolem golem) {
        return TEXTURE;
    }
}
