package com.villagerwarfare.client.renderer;

import com.villagerwarfare.client.model.ShotgunVillagerModel;
import com.villagerwarfare.entity.infantry.ShotgunVillagerEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class ShotgunVillagerRenderer extends GeoEntityRenderer<ShotgunVillagerEntity> {
    public ShotgunVillagerRenderer(EntityRendererProvider.Context context) {
        super(context, new ShotgunVillagerModel());
        this.shadowRadius = 0.5F;
        this.addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }
}
