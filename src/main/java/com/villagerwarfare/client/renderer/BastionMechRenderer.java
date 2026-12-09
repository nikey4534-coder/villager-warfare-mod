package com.villagerwarfare.client.renderer;

import com.villagerwarfare.client.model.BastionMechModel;
import com.villagerwarfare.entity.mech.BastionMechEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class BastionMechRenderer extends GeoEntityRenderer<BastionMechEntity> {
    public BastionMechRenderer(EntityRendererProvider.Context context) {
        super(context, new BastionMechModel());
        this.shadowRadius = 1.25F;
        this.addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }
}
