package com.villagerwarfare.client.renderer;

import com.villagerwarfare.client.model.HeavyMechModel;
import com.villagerwarfare.entity.mech.HeavyMechEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class HeavyMechRenderer extends GeoEntityRenderer<HeavyMechEntity> {
    public HeavyMechRenderer(EntityRendererProvider.Context context) {
        super(context, new HeavyMechModel());
        this.shadowRadius = 0.95F;
        this.addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }
}
