package com.villagerwarfare.item.attachment;

import com.villagerwarfare.VillagerWarfareMod;
import net.minecraft.resources.ResourceLocation;

/**
 * Optical sight profiles defining scope overlay texture, whether the 3D rifle stays visible
 * throughout full ADS (true 3D hollow holo) or transitions cleanly at eye-relief into a
 * magnified circular eyepiece, zoom FOV multiplier, ADS speed, sway, and straight-bore alignment.
 */
public enum OpticStyle {
    HOLO_1X(
            "holo_1x",
            VillagerWarfareMod.id("textures/misc/scope_holo_1x.png"),
            512,
            true,
            0,
            0.215F,
            0.78F,
            0.24F,
            0.72F,
            0.0F,
            0.148F,
            0.495F,
            0.0F,
            "1.25x",
            "optic.villagerwarfare.holo_1x"
    ),
    ACOG_4X(
            "acog_4x",
            VillagerWarfareMod.id("textures/misc/scope_acog_4x.png"),
            256,
            false,
            48,
            0.78F,
            0.42F,
            0.16F,
            0.42F,
            0.0F,
            0.139F,
            0.527F,
            0.0F,
            "4.0x",
            "optic.villagerwarfare.acog_4x"
    ),
    SNIPER_8X(
            "sniper_8x",
            VillagerWarfareMod.id("textures/misc/scope_sniper_8x.png"),
            256,
            false,
            115,
            0.86F,
            0.22F,
            0.13F,
            0.24F,
            0.0F,
            0.131F,
            0.498F,
            0.0F,
            "8.0x",
            "optic.villagerwarfare.sniper_8x"
    );

    private final String id;
    private final ResourceLocation scopeTexture;
    private final int textureSize;
    private final boolean keeps3dGunInAds;
    private final int outerMaskAlpha;
    private final float frameScale;
    private final float adsFovMultiplier;
    private final float adsSpeed;
    private final float sensitivityScale;
    private final float swayAmplitudeDeg;
    private final float rifleAdsDy;
    private final float rifleAdsDz;
    private final float rifleAdsPitchDeg;
    private final String zoomLabel;
    private final String shortNameKey;

    OpticStyle(
            String id,
            ResourceLocation scopeTexture,
            int textureSize,
            boolean keeps3dGunInAds,
            int outerMaskAlpha,
            float frameScale,
            float adsFovMultiplier,
            float adsSpeed,
            float sensitivityScale,
            float swayAmplitudeDeg,
            float rifleAdsDy,
            float rifleAdsDz,
            float rifleAdsPitchDeg,
            String zoomLabel,
            String shortNameKey
    ) {
        this.id = id;
        this.scopeTexture = scopeTexture;
        this.textureSize = textureSize;
        this.keeps3dGunInAds = keeps3dGunInAds;
        this.outerMaskAlpha = outerMaskAlpha;
        this.frameScale = frameScale;
        this.adsFovMultiplier = adsFovMultiplier;
        this.adsSpeed = adsSpeed;
        this.sensitivityScale = sensitivityScale;
        this.swayAmplitudeDeg = swayAmplitudeDeg;
        this.rifleAdsDy = rifleAdsDy;
        this.rifleAdsDz = rifleAdsDz;
        this.rifleAdsPitchDeg = rifleAdsPitchDeg;
        this.zoomLabel = zoomLabel;
        this.shortNameKey = shortNameKey;
    }

    public String id() {
        return this.id;
    }

    public ResourceLocation scopeTexture() {
        return this.scopeTexture;
    }

    public int textureSize() {
        return this.textureSize;
    }

    public boolean keeps3dGunInAds() {
        return this.keeps3dGunInAds;
    }

    public int outerMaskAlpha() {
        return this.outerMaskAlpha;
    }

    public float frameScale() {
        return this.frameScale;
    }

    public float adsFovMultiplier() {
        return this.adsFovMultiplier;
    }

    public float adsSpeed() {
        return this.adsSpeed;
    }

    public float sensitivityScale() {
        return this.sensitivityScale;
    }

    public float swayAmplitudeDeg() {
        return this.swayAmplitudeDeg;
    }

    public float rifleAdsDy() {
        return this.rifleAdsDy;
    }

    public float rifleAdsDz() {
        return this.rifleAdsDz;
    }

    public float rifleAdsPitchDeg() {
        return this.rifleAdsPitchDeg;
    }

    public String zoomLabel() {
        return this.zoomLabel;
    }

    public String shortNameKey() {
        return this.shortNameKey;
    }
}
