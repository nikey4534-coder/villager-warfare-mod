package com.villagerwarfare.client.renderer;

import com.villagerwarfare.client.model.ShieldVillagerModel;
import com.villagerwarfare.entity.infantry.ShieldVillagerEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class ShieldVillagerRenderer extends GeoEntityRenderer<ShieldVillagerEntity> {
    public ShieldVillagerRenderer(EntityRendererProvider.Context context) {
        super(context, new ShieldVillagerModel());
        this.shadowRadius = 0.54F;
        this.addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }
}
