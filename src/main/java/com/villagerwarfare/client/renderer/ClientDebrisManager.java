package com.villagerwarfare.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.villagerwarfare.VillagerWarfareMod;
import com.villagerwarfare.network.S2CMachineDestructionPayload;
import com.villagerwarfare.registry.ModParticles;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Simulates and renders true 3D tumbling, bouncing, smoking voxel mechanical wreckage parts
 * when turrets, tanks, mechs, or vessels are destroyed (eliminating biological mob deaths).
 */
public final class ClientDebrisManager {
    private static final ResourceLocation DEBRIS_METAL_TEXTURE =
            VillagerWarfareMod.id("textures/particle/debris_metal.png");
    private static final int MAX_DEBRIS_PIECES = 320;
    private static final double GRAVITY = 0.044D;
    private static final double AIR_DRAG = 0.985D;

    // Shared Villager Warfare military color palette (RGB)
    private static final int COL_OLIVE = 0x526140;
    private static final int COL_OLIVE_DARK = 0x3A472F;
    private static final int COL_ARMOR_SLATE = 0x3F4642;
    private static final int COL_GUNMETAL = 0x4A5158;
    private static final int COL_GUNMETAL_DARK = 0x2C3137;
    private static final int COL_GUNMETAL_LIGHT = 0x6A747D;
    private static final int COL_HAZARD_YELLOW = 0xE8B923;
    private static final int COL_BRASS = 0xD4AC3A;
    private static final int COL_GLOW_CYAN = 0x34FFB9;
    private static final int COL_GLOW_AMBER = 0xFFBC30;

    private static final List<DebrisPiece> ACTIVE_PIECES = new ArrayList<>();

    private static final class DebrisPiece {
        double x, y, z;
        double prevX, prevY, prevZ;
        double vx, vy, vz;
        float rotX, rotY, rotZ;
        float prevRotX, prevRotY, prevRotZ;
        float rotVx, rotVy, rotVz;
        final float halfX, halfY, halfZ;
        final float supportRadius;
        final int colorRgb;
        final boolean emissive;
        final boolean smoking;
        int ageTicks;
        final int maxAgeTicks;
        boolean onGround;

        DebrisPiece(
                Vec3 pos,
                Vec3 vel,
                float initYaw,
                float initPitch,
                float rotVx,
                float rotVy,
                float rotVz,
                float sizeX,
                float sizeY,
                float sizeZ,
                int colorRgb,
                boolean emissive,
                boolean smoking,
                int maxAgeTicks
        ) {
            this.x = this.prevX = pos.x;
            this.y = this.prevY = pos.y;
            this.z = this.prevZ = pos.z;
            this.vx = vel.x;
            this.vy = vel.y;
            this.vz = vel.z;
            this.rotX = this.prevRotX = initPitch;
            this.rotY = this.prevRotY = initYaw;
            this.rotZ = this.prevRotZ = 0.0F;
            this.rotVx = rotVx;
            this.rotVy = rotVy;
            this.rotVz = rotVz;
            this.halfX = sizeX * 0.5F;
            this.halfY = sizeY * 0.5F;
            this.halfZ = sizeZ * 0.5F;
            this.supportRadius = Math.max(0.06F, Math.min(this.halfX, Math.min(this.halfY, this.halfZ)) * 0.9F + 0.04F);
            this.colorRgb = colorRgb;
            this.emissive = emissive;
            this.smoking = smoking;
            this.maxAgeTicks = maxAgeTicks;
        }
    }

    public static void handleDestruction(S2CMachineDestructionPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }
        RandomSource random = level.random;
        Vec3 baseCenter = new Vec3(payload.x(), payload.y(), payload.z());

        if (payload.profileId() == S2CMachineDestructionPayload.PROFILE_CANNON_TURRET) {
            spawnCannonTurretDebris(level, random, baseCenter, payload.turretYaw(), payload.turretPitch());
        } else if (payload.profileId() == S2CMachineDestructionPayload.PROFILE_DROPPED_SHIELD) {
            spawnDroppedShieldDebris(level, random, baseCenter, payload.turretYaw());
        } else if (payload.profileId() == S2CMachineDestructionPayload.PROFILE_HEAVY_MECH) {
            spawnHeavyMechDebris(level, random, baseCenter, payload.turretYaw());
        } else if (payload.profileId() == S2CMachineDestructionPayload.PROFILE_BASTION_MECH) {
            spawnBastionMechDebris(level, random, baseCenter, payload.turretYaw());
        } else if (payload.profileId() == S2CMachineDestructionPayload.PROFILE_MAIN_BATTLE_TANK) {
            spawnMainBattleTankDebris(level, random, baseCenter, payload.turretYaw(), payload.turretPitch());
        } else {
            spawnQuadMgTurretDebris(level, random, baseCenter, payload.turretYaw(), payload.turretPitch());
        }
    }

    private static void spawnQuadMgTurretDebris(
            ClientLevel level,
            RandomSource rng,
            Vec3 base,
            float yawDeg,
            float pitchDeg
    ) {
        Vec3 blastCore = base.add(0.0D, 1.05D, 0.0D);
        Vec3 fwdH = Vec3.directionFromRotation(0.0F, yawDeg).normalize();
        Vec3 rightH = horizontalRight(fwdH);
        Vec3 fwdB = Vec3.directionFromRotation(pitchDeg, yawDeg).normalize();
        Vec3 rightB = horizontalRight(fwdB);
        Vec3 upB = rightB.cross(fwdB).normalize();
        Vec3 pivot = base.add(0.0D, 1.375D, 0.0D);

        // 4 heavy machine gun barrels flying off along firing axis + radial scatter
        double[][] barrelOff = {
                {-0.26D, 0.15D, 1.25D},
                {0.26D, 0.15D, 1.25D},
                {-0.26D, -0.15D, 1.25D},
                {0.26D, -0.15D, 1.25D}
        };
        for (double[] off : barrelOff) {
            Vec3 pos = pivot.add(rightB.scale(off[0])).add(upB.scale(off[1])).add(fwdB.scale(off[2]));
            Vec3 vel = radialBurst(pos, blastCore, rng, 0.34D, 0.36D).add(fwdB.scale(0.18D));
            addPiece(new DebrisPiece(pos, vel, -yawDeg, -pitchDeg, randSpin(rng, 18), randSpin(rng, 18), randSpin(rng, 14),
                    0.18F, 0.18F, 1.15F, COL_GUNMETAL_DARK, false, true, 85 + rng.nextInt(30)));
        }

        // 2 side ammo boxes + 2 brass feed belts
        for (int s : new int[]{-1, 1}) {
            Vec3 ammoPos = base.add(0.0D, 1.35D, 0.0D).add(rightH.scale(s * 0.72D));
            addPiece(new DebrisPiece(ammoPos, radialBurst(ammoPos, blastCore, rng, 0.32D, 0.38D), -yawDeg, 0,
                    randSpin(rng, 16), randSpin(rng, 16), randSpin(rng, 16),
                    0.34F, 0.44F, 0.64F, COL_OLIVE, false, false, 80 + rng.nextInt(30)));

            Vec3 beltPos = base.add(0.0D, 1.32D, 0.0D).add(rightH.scale(s * 0.54D));
            addPiece(new DebrisPiece(beltPos, radialBurst(beltPos, blastCore, rng, 0.30D, 0.42D), -yawDeg, 0,
                    randSpin(rng, 22), randSpin(rng, 22), randSpin(rng, 22),
                    0.14F, 0.14F, 0.42F, COL_BRASS, false, false, 72 + rng.nextInt(25)));
        }

        // Turret casemate hull & mantlet plates (4 heavy armor chunks)
        Vec3[] hullOffsets = {
                new Vec3(0.0D, 1.40D, 0.0D).add(fwdH.scale(0.55D)),
                new Vec3(0.0D, 1.40D, 0.0D).add(fwdH.scale(-0.65D)),
                new Vec3(0.0D, 1.45D, 0.0D).add(rightH.scale(0.42D)),
                new Vec3(0.0D, 1.45D, 0.0D).add(rightH.scale(-0.42D))
        };
        int[] hullColors = {COL_GUNMETAL, COL_GUNMETAL_DARK, COL_OLIVE, COL_OLIVE_DARK};
        for (int i = 0; i < hullOffsets.length; i++) {
            Vec3 pos = base.add(hullOffsets[i]);
            addPiece(new DebrisPiece(pos, radialBurst(pos, blastCore, rng, 0.34D, 0.46D), -yawDeg, 0,
                    randSpin(rng, 14), randSpin(rng, 14), randSpin(rng, 14),
                    0.56F, 0.42F, 0.58F, hullColors[i], false, true, 90 + rng.nextInt(30)));
        }

        // Top glowing cyan optics pod + amber beacon + whip antenna
        Vec3 opticPos = base.add(0.0D, 1.85D, 0.0D).add(fwdH.scale(0.15D));
        addPiece(new DebrisPiece(opticPos, radialBurst(opticPos, blastCore, rng, 0.28D, 0.56D), -yawDeg, 0,
                randSpin(rng, 20), randSpin(rng, 20), randSpin(rng, 20),
                0.40F, 0.28F, 0.50F, COL_GLOW_CYAN, true, true, 85 + rng.nextInt(25)));

        Vec3 beaconPos = base.add(0.0D, 1.80D, 0.0D).add(rightH.scale(-0.40D)).add(fwdH.scale(-0.35D));
        addPiece(new DebrisPiece(beaconPos, radialBurst(beaconPos, blastCore, rng, 0.30D, 0.54D), 0, 0,
                randSpin(rng, 26), randSpin(rng, 26), randSpin(rng, 26),
                0.18F, 0.18F, 0.18F, COL_GLOW_AMBER, true, false, 75 + rng.nextInt(20)));

        Vec3 antPos = base.add(0.0D, 2.05D, 0.0D).add(rightH.scale(0.36D)).add(fwdH.scale(-0.50D));
        addPiece(new DebrisPiece(antPos, radialBurst(antPos, blastCore, rng, 0.28D, 0.52D), 0, 0,
                randSpin(rng, 24), randSpin(rng, 24), randSpin(rng, 24),
                0.08F, 0.68F, 0.08F, COL_GUNMETAL_DARK, false, false, 70 + rng.nextInt(20)));

        // 4 hazard base apron chunks + 4 corner outrigger feet
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                Vec3 footPos = base.add(sx * 0.80D, 0.28D, sz * 0.80D);
                addPiece(new DebrisPiece(footPos, radialBurst(footPos, blastCore, rng, 0.26D, 0.26D), 0, 0,
                        randSpin(rng, 12), randSpin(rng, 12), randSpin(rng, 12),
                        0.40F, 0.34F, 0.40F, COL_GUNMETAL_DARK, false, false, 95 + rng.nextInt(30)));

                Vec3 hazPos = base.add(sx * 0.52D, 0.52D, sz * 0.52D);
                int c = ((sx + sz) == 0) ? COL_HAZARD_YELLOW : COL_ARMOR_SLATE;
                addPiece(new DebrisPiece(hazPos, radialBurst(hazPos, blastCore, rng, 0.28D, 0.32D), 0, 0,
                        randSpin(rng, 13), randSpin(rng, 13), randSpin(rng, 13),
                        0.60F, 0.28F, 0.52F, c, false, false, 90 + rng.nextInt(30)));
            }
        }

        // Local client shockwave ring smoke
        for (int i = 0; i < 10; i++) {
            double ang = (Math.PI * 2.0D * i) / 10.0D;
            level.addParticle(ModParticles.VOXEL_SMOKE.get(),
                    base.x + Math.cos(ang) * 0.7D, base.y + 0.35D, base.z + Math.sin(ang) * 0.7D,
                    Math.cos(ang) * 0.16D, 0.05D, Math.sin(ang) * 0.16D);
        }
    }

    private static void spawnCannonTurretDebris(
            ClientLevel level,
            RandomSource rng,
            Vec3 base,
            float yawDeg,
            float pitchDeg
    ) {
        Vec3 blastCore = base.add(0.0D, 1.95D, 0.0D);
        Vec3 fwdH = Vec3.directionFromRotation(0.0F, yawDeg).normalize();
        Vec3 rightH = horizontalRight(fwdH);
        Vec3 fwdB = Vec3.directionFromRotation(pitchDeg, yawDeg).normalize();
        Vec3 rightB = horizontalRight(fwdB);
        Vec3 upB = rightB.cross(fwdB).normalize();
        Vec3 pivot = base.add(0.0D, 2.5625D, 0.0D).add(fwdH.scale(0.8125D));

        // 1. Massive artillery cannon barrel broken into 3 iconic segments!
        Vec3 breechPos = pivot.add(fwdB.scale(0.85D));
        addPiece(new DebrisPiece(breechPos, radialBurst(breechPos, blastCore, rng, 0.38D, 0.44D).add(fwdB.scale(0.18D)),
                -yawDeg, -pitchDeg, randSpin(rng, 13), randSpin(rng, 13), randSpin(rng, 10),
                0.42F, 0.42F, 1.05F, COL_OLIVE, false, true, 105 + rng.nextInt(30)));

        Vec3 evacPos = pivot.add(fwdB.scale(1.62D));
        addPiece(new DebrisPiece(evacPos, radialBurst(evacPos, blastCore, rng, 0.40D, 0.48D).add(fwdB.scale(0.24D)),
                -yawDeg, -pitchDeg, randSpin(rng, 15), randSpin(rng, 15), randSpin(rng, 12),
                0.54F, 0.50F, 0.55F, COL_GUNMETAL, false, true, 105 + rng.nextInt(30)));

        Vec3 muzzlePos = pivot.add(fwdB.scale(2.55D));
        addPiece(new DebrisPiece(muzzlePos, radialBurst(muzzlePos, blastCore, rng, 0.42D, 0.44D).add(fwdB.scale(0.32D)),
                -yawDeg, -pitchDeg, randSpin(rng, 16), randSpin(rng, 16), randSpin(rng, 12),
                0.48F, 0.44F, 1.05F, COL_GUNMETAL_LIGHT, false, true, 105 + rng.nextInt(30)));

        // 2. Heavy gun mantlet & twin hydraulic recoil cylinders
        Vec3 mantletPos = pivot.add(fwdB.scale(0.05D));
        addPiece(new DebrisPiece(mantletPos, radialBurst(mantletPos, blastCore, rng, 0.34D, 0.40D), -yawDeg, -pitchDeg,
                randSpin(rng, 11), randSpin(rng, 11), randSpin(rng, 11),
                0.95F, 0.72F, 0.50F, COL_GUNMETAL, false, true, 100 + rng.nextInt(30)));

        for (int s : new int[]{-1, 1}) {
            Vec3 cylPos = pivot.add(rightB.scale(s * 0.38D)).add(upB.scale(-0.08D)).add(fwdB.scale(0.35D));
            addPiece(new DebrisPiece(cylPos, radialBurst(cylPos, blastCore, rng, 0.36D, 0.42D), -yawDeg, -pitchDeg,
                    randSpin(rng, 18), randSpin(rng, 18), randSpin(rng, 16),
                    0.22F, 0.28F, 0.68F, COL_GUNMETAL_DARK, false, false, 90 + rng.nextInt(25)));
        }

        // 3. Heavy armored turret casemate plates & side composite skirts (6 massive plates)
        Vec3[] armorOffsets = {
                new Vec3(0.0D, 2.55D, 0.0D).add(rightH.scale(-0.98D)),
                new Vec3(0.0D, 2.55D, 0.0D).add(rightH.scale(0.98D)),
                new Vec3(0.0D, 2.65D, 0.0D).add(rightH.scale(-0.70D)).add(fwdH.scale(0.75D)),
                new Vec3(0.0D, 2.65D, 0.0D).add(rightH.scale(0.70D)).add(fwdH.scale(0.75D)),
                new Vec3(0.0D, 2.60D, 0.0D).add(fwdH.scale(-1.25D)),
                new Vec3(0.0D, 3.15D, 0.0D).add(fwdH.scale(-0.20D))
        };
        int[] armorColors = {COL_OLIVE, COL_OLIVE, COL_OLIVE_DARK, COL_OLIVE_DARK, COL_GUNMETAL_DARK, COL_ARMOR_SLATE};
        for (int i = 0; i < armorOffsets.length; i++) {
            Vec3 pos = base.add(armorOffsets[i]);
            addPiece(new DebrisPiece(pos, radialBurst(pos, blastCore, rng, 0.38D, 0.50D), -yawDeg, 0,
                    randSpin(rng, 12), randSpin(rng, 12), randSpin(rng, 12),
                    0.78F, 0.54F, 0.82F, armorColors[i], false, true, 100 + rng.nextInt(35)));
        }

        // 4. 4 gleaming brass artillery shells ejecting from rear autoloader ready-rack
        for (int i = 0; i < 4; i++) {
            int side = (i % 2 == 0) ? -1 : 1;
            Vec3 shellPos = base.add(0.0D, 2.50D, 0.0D)
                    .add(rightH.scale(side * 0.88D))
                    .add(fwdH.scale(-1.12D - (i / 2) * 0.16D));
            addPiece(new DebrisPiece(shellPos, radialBurst(shellPos, blastCore, rng, 0.42D, 0.54D), 0, 0,
                    randSpin(rng, 25), randSpin(rng, 25), randSpin(rng, 25),
                    0.16F, 0.44F, 0.16F, COL_BRASS, false, false, 88 + rng.nextInt(25)));
        }

        // 5. Top panoramic glowing optics pod, rotating radar bar, amber beacon & twin antennas
        Vec3 opticPos = base.add(0.0D, 3.82D, 0.0D).add(fwdH.scale(0.10D));
        addPiece(new DebrisPiece(opticPos, radialBurst(opticPos, blastCore, rng, 0.32D, 0.62D), -yawDeg, 0,
                randSpin(rng, 18), randSpin(rng, 18), randSpin(rng, 18),
                0.70F, 0.36F, 0.62F, COL_GLOW_CYAN, true, true, 98 + rng.nextInt(25)));

        Vec3 radarPos = base.add(0.0D, 3.65D, 0.0D).add(rightH.scale(0.58D)).add(fwdH.scale(-0.65D));
        addPiece(new DebrisPiece(radarPos, radialBurst(radarPos, blastCore, rng, 0.36D, 0.64D), -yawDeg, 0,
                randSpin(rng, 24), randSpin(rng, 24), randSpin(rng, 18),
                0.74F, 0.26F, 0.18F, COL_GLOW_CYAN, true, true, 95 + rng.nextInt(25)));

        Vec3 beaconPos = base.add(0.0D, 3.35D, 0.0D).add(rightH.scale(-0.68D)).add(fwdH.scale(-0.60D));
        addPiece(new DebrisPiece(beaconPos, radialBurst(beaconPos, blastCore, rng, 0.34D, 0.58D), 0, 0,
                randSpin(rng, 26), randSpin(rng, 26), randSpin(rng, 26),
                0.22F, 0.24F, 0.22F, COL_GLOW_AMBER, true, false, 85 + rng.nextInt(20)));

        for (int s : new int[]{-1, 1}) {
            Vec3 antPos = base.add(0.0D, 3.55D, 0.0D).add(rightH.scale(s * 0.78D)).add(fwdH.scale(-0.90D));
            addPiece(new DebrisPiece(antPos, radialBurst(antPos, blastCore, rng, 0.32D, 0.55D), 0, 0,
                    randSpin(rng, 22), randSpin(rng, 22), randSpin(rng, 22),
                    0.08F, 0.80F, 0.08F, COL_GUNMETAL_DARK, false, false, 80 + rng.nextInt(20)));
        }

        // 6. 3x3 fortified bunker base: 4 hazard foundation blocks + 4 hydraulic corner feet + 2 pedestal chunks
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                Vec3 footPos = base.add(sx * 1.25D, 0.35D, sz * 1.25D);
                addPiece(new DebrisPiece(footPos, radialBurst(footPos, blastCore, rng, 0.30D, 0.28D), 0, 0,
                        randSpin(rng, 10), randSpin(rng, 10), randSpin(rng, 10),
                        0.54F, 0.44F, 0.54F, COL_GUNMETAL_DARK, false, false, 105 + rng.nextInt(30)));

                Vec3 hazPos = base.add(sx * 0.85D, 0.75D, sz * 0.85D);
                int c = ((sx + sz) == 0) ? COL_HAZARD_YELLOW : COL_ARMOR_SLATE;
                addPiece(new DebrisPiece(hazPos, radialBurst(hazPos, blastCore, rng, 0.32D, 0.34D), 0, 0,
                        randSpin(rng, 11), randSpin(rng, 11), randSpin(rng, 11),
                        0.85F, 0.40F, 0.75F, c, false, false, 100 + rng.nextInt(30)));
            }
        }
        for (int s : new int[]{-1, 1}) {
            Vec3 pedPos = base.add(s * 0.55D, 1.35D, -s * 0.55D);
            addPiece(new DebrisPiece(pedPos, radialBurst(pedPos, blastCore, rng, 0.34D, 0.38D), 0, 0,
                    randSpin(rng, 10), randSpin(rng, 10), randSpin(rng, 10),
                    0.82F, 0.68F, 0.82F, COL_OLIVE_DARK, false, true, 100 + rng.nextInt(30)));
        }

        // Ground blast dust ring
        for (int i = 0; i < 16; i++) {
            double ang = (Math.PI * 2.0D * i) / 16.0D;
            level.addParticle(ModParticles.VOXEL_SMOKE.get(),
                    base.x + Math.cos(ang) * 1.15D, base.y + 0.45D, base.z + Math.sin(ang) * 1.15D,
                    Math.cos(ang) * 0.22D, 0.06D, Math.sin(ang) * 0.22D);
        }
    }

    private static void spawnDroppedShieldDebris(
            ClientLevel level,
            RandomSource rng,
            Vec3 base,
            float yawDeg
    ) {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, yawDeg).normalize();
        Vec3 right = horizontalRight(fwd);
        Vec3 left = right.scale(-1.0D);

        // Discarded damaged ballistic shield tossed outward to the trooper's left-front
        Vec3 shieldPos = base.add(0.0D, 1.02D, 0.0D).add(left.scale(0.42D)).add(fwd.scale(0.32D));
        Vec3 tossVel = left.scale(0.24D + rng.nextDouble() * 0.08D)
                .add(fwd.scale(0.10D + rng.nextDouble() * 0.06D))
                .add(0.0D, 0.16D + rng.nextDouble() * 0.06D, 0.0D);

        // Main battered ballistic shield plate
        addPiece(new DebrisPiece(
                shieldPos,
                tossVel,
                -yawDeg + 25.0F,
                12.0F,
                randSpin(rng, 10.0F),
                randSpin(rng, 14.0F),
                12.0F + rng.nextFloat() * 8.0F,
                0.88F,
                1.36F,
                0.14F,
                COL_ARMOR_SLATE,
                false,
                true,
                95 + rng.nextInt(25)
        ));

        // Detached cracked cyan armored viewport glass & hazard trim flying slightly apart
        Vec3 visorPos = shieldPos.add(0.0D, 0.36D, 0.0D);
        addPiece(new DebrisPiece(
                visorPos,
                tossVel.add(left.scale(0.07D)).add(0.0D, 0.10D, 0.0D),
                -yawDeg,
                0.0F,
                randSpin(rng, 20.0F),
                randSpin(rng, 22.0F),
                randSpin(rng, 20.0F),
                0.48F,
                0.18F,
                0.10F,
                COL_GLOW_CYAN,
                true,
                false,
                75 + rng.nextInt(20)
        ));

        Vec3 trimPos = shieldPos.add(0.0D, -0.50D, 0.0D);
        addPiece(new DebrisPiece(
                trimPos,
                tossVel.add(fwd.scale(0.06D)).add(0.0D, 0.05D, 0.0D),
                -yawDeg,
                0.0F,
                randSpin(rng, 16.0F),
                randSpin(rng, 16.0F),
                randSpin(rng, 16.0F),
                0.62F,
                0.22F,
                0.12F,
                COL_HAZARD_YELLOW,
                false,
                false,
                80 + rng.nextInt(20)
        ));

        // Loose chipped composite fragments + spark smoke
        for (int i = 0; i < 3; i++) {
            Vec3 chipVel = tossVel.scale(0.85D).add(
                    (rng.nextDouble() - 0.5D) * 0.14D,
                    0.08D + rng.nextDouble() * 0.10D,
                    (rng.nextDouble() - 0.5D) * 0.14D
            );
            addPiece(new DebrisPiece(
                    shieldPos.add(0.0D, (rng.nextDouble() - 0.5D) * 0.45D, 0.0D),
                    chipVel,
                    0, 0,
                    randSpin(rng, 24.0F), randSpin(rng, 24.0F), randSpin(rng, 24.0F),
                    0.24F, 0.20F, 0.12F,
                    (i == 0) ? COL_OLIVE_DARK : COL_GUNMETAL_DARK,
                    false,
                    false,
                    65 + rng.nextInt(20)
            ));
        }

        for (int i = 0; i < 6; i++) {
            level.addParticle(
                    ModParticles.VOXEL_DEBRIS.get(),
                    shieldPos.x,
                    shieldPos.y,
                    shieldPos.z,
                    (rng.nextDouble() - 0.5D) * 0.2D,
                    0.12D,
                    (rng.nextDouble() - 0.5D) * 0.2D
            );
        }
    }

    private static void spawnHeavyMechDebris(
            ClientLevel level,
            RandomSource rng,
            Vec3 base,
            float bodyYawDeg
    ) {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, bodyYawDeg).normalize();
        Vec3 right = horizontalRight(fwd);
        Vec3 left = right.scale(-1.0D);
        Vec3 blastCore = base.add(0.0D, 1.55D, 0.0D);

        // 1. Shattered armored chest plates & reactor core
        Vec3[] chestPlates = {
                base.add(0.0D, 2.05D, 0.0D).add(fwd.scale(0.32D)),
                base.add(0.0D, 1.95D, 0.0D).add(right.scale(0.45D)),
                base.add(0.0D, 1.95D, 0.0D).add(left.scale(0.45D)),
                base.add(0.0D, 2.15D, 0.0D).add(fwd.scale(-0.48D))
        };
        int[] plateCols = {COL_ARMOR_SLATE, COL_OLIVE, COL_OLIVE_DARK, COL_GUNMETAL_DARK};
        for (int i = 0; i < chestPlates.length; i++) {
            Vec3 p = chestPlates[i];
            addPiece(new DebrisPiece(p, radialBurst(p, blastCore, rng, 0.42D, 0.54D), -bodyYawDeg, 0,
                    randSpin(rng, 14), randSpin(rng, 14), randSpin(rng, 14),
                    0.74F, 0.62F, 0.46F, plateCols[i], false, true, 105 + rng.nextInt(30)));
        }

        Vec3 reactorPos = base.add(0.0D, 1.95D, 0.0D).add(fwd.scale(0.28D));
        addPiece(new DebrisPiece(reactorPos, radialBurst(reactorPos, blastCore, rng, 0.36D, 0.62D), 0, 0,
                randSpin(rng, 22), randSpin(rng, 22), randSpin(rng, 22),
                0.34F, 0.34F, 0.34F, COL_GLOW_CYAN, true, true, 95 + rng.nextInt(25)));

        // 2. Tactical helmet & glowing green visor strip
        Vec3 headPos = base.add(0.0D, 2.68D, 0.0D).add(fwd.scale(0.10D));
        addPiece(new DebrisPiece(headPos, radialBurst(headPos, blastCore, rng, 0.32D, 0.66D), -bodyYawDeg, 0,
                randSpin(rng, 18), randSpin(rng, 18), randSpin(rng, 18),
                0.56F, 0.48F, 0.54F, COL_ARMOR_SLATE, false, true, 100 + rng.nextInt(25)));
        addPiece(new DebrisPiece(headPos.add(fwd.scale(0.18D)), radialBurst(headPos, blastCore, rng, 0.38D, 0.70D), 0, 0,
                randSpin(rng, 24), randSpin(rng, 24), randSpin(rng, 24),
                0.46F, 0.18F, 0.12F, COL_GLOW_CYAN, true, false, 88 + rng.nextInt(20)));

        // 3. Left-shoulder 6-tube missile pod & amber hazard trim
        Vec3 podPos = base.add(0.0D, 2.74D, 0.0D).add(left.scale(0.74D));
        addPiece(new DebrisPiece(podPos, radialBurst(podPos, blastCore, rng, 0.44D, 0.60D), -bodyYawDeg, 0,
                randSpin(rng, 16), randSpin(rng, 16), randSpin(rng, 16),
                0.68F, 0.56F, 0.72F, COL_OLIVE, false, true, 108 + rng.nextInt(25)));
        addPiece(new DebrisPiece(podPos.add(left.scale(0.12D)), radialBurst(podPos, blastCore, rng, 0.48D, 0.52D), 0, 0,
                randSpin(rng, 20), randSpin(rng, 20), randSpin(rng, 20),
                0.42F, 0.16F, 0.58F, COL_HAZARD_YELLOW, false, false, 92 + rng.nextInt(25)));

        // 4. Right-arm rotary gatling barrels + housing + loose brass ammo belt chunks
        Vec3 gatlingBase = base.add(0.0D, 1.56D, 0.0D).add(right.scale(0.88D)).add(fwd.scale(0.95D));
        for (int b = 0; b < 6; b++) {
            double ang = (Math.PI * 2.0D * b) / 6.0D;
            Vec3 bp = gatlingBase.add(right.scale(Math.cos(ang) * 0.14D)).add(0.0D, Math.sin(ang) * 0.14D, 0.0D);
            addPiece(new DebrisPiece(bp, radialBurst(bp, blastCore, rng, 0.46D, 0.48D).add(fwd.scale(0.22D)), -bodyYawDeg, 0,
                    randSpin(rng, 22), randSpin(rng, 22), randSpin(rng, 18),
                    0.12F, 0.12F, 0.96F, b % 2 == 0 ? COL_GUNMETAL_LIGHT : COL_GUNMETAL_DARK, false, b < 2, 98 + rng.nextInt(28)));
        }
        addPiece(new DebrisPiece(gatlingBase.add(fwd.scale(-0.45D)), radialBurst(gatlingBase, blastCore, rng, 0.34D, 0.44D), -bodyYawDeg, 0,
                randSpin(rng, 14), randSpin(rng, 14), randSpin(rng, 14),
                0.56F, 0.54F, 0.68F, COL_GUNMETAL, false, true, 102 + rng.nextInt(25)));

        for (int s = 0; s < 5; s++) {
            Vec3 ammoPos = base.add(0.0D, 1.85D, 0.0D).add(right.scale(0.55D)).add(fwd.scale(-0.25D + s * 0.10D));
            addPiece(new DebrisPiece(ammoPos, radialBurst(ammoPos, blastCore, rng, 0.48D, 0.56D), 0, 0,
                    randSpin(rng, 28), randSpin(rng, 28), randSpin(rng, 28),
                    0.14F, 0.24F, 0.14F, COL_BRASS, false, false, 82 + rng.nextInt(20)));
        }

        // 5. Armored legs, left manipulator arm & tactical backpack antennas
        for (int side : new int[]{-1, 1}) {
            Vec3 legPos = base.add(0.0D, 0.62D, 0.0D).add(right.scale(side * 0.42D));
            addPiece(new DebrisPiece(legPos, radialBurst(legPos, blastCore, rng, 0.32D, 0.34D), -bodyYawDeg, 0,
                    randSpin(rng, 10), randSpin(rng, 10), randSpin(rng, 10),
                    0.52F, 0.78F, 0.52F, COL_ARMOR_SLATE, false, false, 104 + rng.nextInt(25)));

            Vec3 antPos = base.add(0.0D, 2.75D, 0.0D).add(fwd.scale(-0.55D)).add(right.scale(side * 0.28D));
            addPiece(new DebrisPiece(antPos, radialBurst(antPos, blastCore, rng, 0.38D, 0.64D), 0, 0,
                    randSpin(rng, 24), randSpin(rng, 24), randSpin(rng, 24),
                    0.09F, 0.72F, 0.09F, COL_GLOW_AMBER, true, false, 84 + rng.nextInt(20)));
        }

        Vec3 leftArmPos = base.add(0.0D, 1.65D, 0.0D).add(left.scale(0.88D));
        addPiece(new DebrisPiece(leftArmPos, radialBurst(leftArmPos, blastCore, rng, 0.38D, 0.44D), -bodyYawDeg, 0,
                randSpin(rng, 13), randSpin(rng, 13), randSpin(rng, 13),
                0.50F, 0.96F, 0.50F, COL_OLIVE, false, true, 102 + rng.nextInt(25)));

        for (int i = 0; i < 14; i++) {
            double ang = (Math.PI * 2.0D * i) / 14.0D;
            level.addParticle(ModParticles.VOXEL_SMOKE.get(),
                    base.x + Math.cos(ang) * 0.95D, base.y + 0.50D, base.z + Math.sin(ang) * 0.95D,
                    Math.cos(ang) * 0.18D, 0.05D, Math.sin(ang) * 0.18D);
        }
    }

    private static void spawnBastionMechDebris(
            ClientLevel level,
            RandomSource rng,
            Vec3 base,
            float bodyYawDeg
    ) {
        Vec3 fwd = Vec3.directionFromRotation(0.0F, bodyYawDeg).normalize();
        Vec3 right = horizontalRight(fwd);
        Vec3 left = right.scale(-1.0D);
        Vec3 blastCore = base.add(0.0D, 2.70D, 0.0D);

        // 1. Massive fortress glacis chest armor & glowing rear exhaust radiator grates
        Vec3[] chestPlates = {
                base.add(0.0D, 3.35D, 0.0D).add(fwd.scale(0.65D)),
                base.add(0.0D, 3.20D, 0.0D).add(right.scale(0.90D)),
                base.add(0.0D, 3.20D, 0.0D).add(left.scale(0.90D)),
                base.add(0.0D, 3.60D, 0.0D).add(fwd.scale(0.15D))
        };
        int[] plateCols = {COL_ARMOR_SLATE, COL_OLIVE, COL_OLIVE_DARK, COL_GUNMETAL};
        for (int i = 0; i < chestPlates.length; i++) {
            Vec3 p = chestPlates[i];
            addPiece(new DebrisPiece(p, radialBurst(p, blastCore, rng, 0.46D, 0.56D), -bodyYawDeg, 0,
                    randSpin(rng, 12), randSpin(rng, 12), randSpin(rng, 12),
                    1.08F, 0.82F, 0.62F, plateCols[i], false, true, 112 + rng.nextInt(30)));
        }

        // Rear glowing orange exhaust radiator slats
        for (int s : new int[]{-1, 1}) {
            Vec3 exhaustPos = base.add(0.0D, 2.75D, 0.0D).add(fwd.scale(-1.15D)).add(right.scale(s * 0.45D));
            addPiece(new DebrisPiece(exhaustPos, radialBurst(exhaustPos, blastCore, rng, 0.44D, 0.58D), -bodyYawDeg, 0,
                    randSpin(rng, 22), randSpin(rng, 22), randSpin(rng, 22),
                    0.46F, 0.54F, 0.24F, COL_GLOW_AMBER, true, true, 96 + rng.nextInt(25)));
        }

        // 2. Command cupola visor & dorsal gantry core
        Vec3 headPos = base.add(0.0D, 4.15D, 0.0D).add(fwd.scale(0.28D));
        addPiece(new DebrisPiece(headPos, radialBurst(headPos, blastCore, rng, 0.34D, 0.68D), -bodyYawDeg, 0,
                randSpin(rng, 16), randSpin(rng, 16), randSpin(rng, 16),
                0.78F, 0.50F, 0.72F, COL_ARMOR_SLATE, false, true, 105 + rng.nextInt(25)));
        addPiece(new DebrisPiece(headPos.add(fwd.scale(0.24D)), radialBurst(headPos, blastCore, rng, 0.40D, 0.74D), 0, 0,
                randSpin(rng, 24), randSpin(rng, 24), randSpin(rng, 24),
                0.66F, 0.18F, 0.16F, COL_GLOW_CYAN, true, false, 92 + rng.nextInt(20)));

        // Dorsal heavy weapon gantry & barrel chunks (turret housing crown sits at y=85/16 = 5.31)
        Vec3 gantryPos = base.add(0.0D, 5.31D, 0.0D).add(fwd.scale(0.05D));
        addPiece(new DebrisPiece(gantryPos, radialBurst(gantryPos, blastCore, rng, 0.42D, 0.62D).add(fwd.scale(0.22D)),
                -bodyYawDeg, 0, randSpin(rng, 14), randSpin(rng, 14), randSpin(rng, 12),
                0.64F, 0.52F, 1.48F, COL_GUNMETAL_LIGHT, false, true, 114 + rng.nextInt(28)));

        // 3. Twin shoulder housings + dual heavy arms + armored thighs
        for (int side : new int[]{-1, 1}) {
            Vec3 shPos = base.add(0.0D, 4.00D, 0.0D).add(right.scale(side * 1.16D));
            addPiece(new DebrisPiece(shPos, radialBurst(shPos, blastCore, rng, 0.45D, 0.58D), -bodyYawDeg, 0,
                    randSpin(rng, 16), randSpin(rng, 16), randSpin(rng, 16),
                    0.72F, 0.62F, 0.78F, COL_OLIVE, false, true, 108 + rng.nextInt(25)));

            Vec3 armPos = base.add(0.0D, 2.65D, 0.0D).add(right.scale(side * 1.47D));
            addPiece(new DebrisPiece(armPos, radialBurst(armPos, blastCore, rng, 0.40D, 0.44D), -bodyYawDeg, 0,
                    randSpin(rng, 13), randSpin(rng, 13), randSpin(rng, 13),
                    0.64F, 1.22F, 0.66F, COL_GUNMETAL, false, true, 104 + rng.nextInt(25)));

            Vec3 thighPos = base.add(0.0D, 1.35D, 0.0D).add(right.scale(side * 0.70D));
            addPiece(new DebrisPiece(thighPos, radialBurst(thighPos, blastCore, rng, 0.34D, 0.36D), -bodyYawDeg, 0,
                    randSpin(rng, 10), randSpin(rng, 10), randSpin(rng, 10),
                    0.74F, 0.78F, 0.74F, COL_OLIVE_DARK, false, false, 110 + rng.nextInt(25)));
        }

        // 4. Massive thickened lower-leg greaves & armored front shin shields
        for (int side : new int[]{-1, 1}) {
            Vec3 greavePos = base.add(right.scale(side * 0.72D)).add(0.0D, 0.65D, 0.0D);
            addPiece(new DebrisPiece(greavePos, radialBurst(greavePos, blastCore, rng, 0.32D, 0.30D), -bodyYawDeg, 0,
                    randSpin(rng, 9), randSpin(rng, 9), randSpin(rng, 9),
                    0.96F, 0.84F, 0.96F, COL_ARMOR_SLATE, false, false, 116 + rng.nextInt(25)));

            Vec3 shinPlate = base.add(right.scale(side * 0.72D)).add(fwd.scale(0.45D)).add(0.0D, 0.90D, 0.0D);
            addPiece(new DebrisPiece(shinPlate, radialBurst(shinPlate, blastCore, rng, 0.38D, 0.36D), -bodyYawDeg, 0,
                    randSpin(rng, 12), randSpin(rng, 12), randSpin(rng, 12),
                    0.72F, 0.68F, 0.32F, side > 0 ? COL_HAZARD_YELLOW : COL_GUNMETAL_DARK, false, false, 106 + rng.nextInt(25)));
        }

        // Wide ground dust shockwave
        for (int i = 0; i < 18; i++) {
            double ang = (Math.PI * 2.0D * i) / 18.0D;
            level.addParticle(ModParticles.VOXEL_SMOKE.get(),
                    base.x + Math.cos(ang) * 1.25D, base.y + 0.55D, base.z + Math.sin(ang) * 1.25D,
                    Math.cos(ang) * 0.24D, 0.07D, Math.sin(ang) * 0.24D);
        }
    }

    private static void spawnMainBattleTankDebris(
            ClientLevel level,
            RandomSource rng,
            Vec3 base,
            float bodyYawDeg,
            float turretRelYawDeg
    ) {
        Vec3 hullFwd = Vec3.directionFromRotation(0.0F, bodyYawDeg).normalize();
        Vec3 hullRight = horizontalRight(hullFwd);
        float turretYawDeg = Mth.wrapDegrees(bodyYawDeg + turretRelYawDeg);
        Vec3 turretFwd = Vec3.directionFromRotation(0.0F, turretYawDeg).normalize();
        Vec3 turretRight = horizontalRight(turretFwd);
        Vec3 blastCore = base.add(0.0D, 1.85D, 0.0D);

        // 1. Sloped armored glacis, hull sponsons & glowing emerald front crest
        Vec3[] hullPlates = {
                base.add(0.0D, 1.65D, 0.0D).add(hullFwd.scale(2.40D)),
                base.add(0.0D, 1.50D, 0.0D).add(hullFwd.scale(-2.10D)),
                base.add(0.0D, 1.45D, 0.0D).add(hullRight.scale(1.45D)),
                base.add(0.0D, 1.45D, 0.0D).add(hullRight.scale(-1.45D)),
                base.add(0.0D, 2.05D, 0.0D).add(hullFwd.scale(0.65D))
        };
        int[] hullCols = {COL_OLIVE, COL_OLIVE_DARK, COL_ARMOR_SLATE, COL_ARMOR_SLATE, COL_GUNMETAL};
        for (int i = 0; i < hullPlates.length; i++) {
            Vec3 p = hullPlates[i];
            addPiece(new DebrisPiece(p, radialBurst(p, blastCore, rng, 0.52D, 0.58D), -bodyYawDeg, 0,
                    randSpin(rng, 11), randSpin(rng, 11), randSpin(rng, 11),
                    1.28F, 0.68F, 1.05F, hullCols[i], false, true, 125 + rng.nextInt(32)));
        }
        Vec3 crestPos = base.add(0.0D, 1.75D, 0.0D).add(hullFwd.scale(2.75D));
        addPiece(new DebrisPiece(crestPos, radialBurst(crestPos, blastCore, rng, 0.55D, 0.72D), -bodyYawDeg, 0,
                randSpin(rng, 22), randSpin(rng, 22), randSpin(rng, 22),
                0.56F, 0.56F, 0.18F, COL_GLOW_CYAN, true, false, 100 + rng.nextInt(24)));

        // 2. Four independent track pods + yellow-black hazard prows
        double[][] podOffsets = {
                {2.15D, 2.60D}, {-2.15D, 2.60D},
                {2.25D, -2.60D}, {-2.25D, -2.60D}
        };
        for (double[] off : podOffsets) {
            Vec3 podPos = base.add(0.0D, 0.75D, 0.0D).add(hullRight.scale(off[0])).add(hullFwd.scale(off[1]));
            addPiece(new DebrisPiece(podPos, radialBurst(podPos, blastCore, rng, 0.42D, 0.36D), -bodyYawDeg, 0,
                    randSpin(rng, 8), randSpin(rng, 9), randSpin(rng, 8),
                    1.15F, 0.85F, 1.65F, COL_GUNMETAL_DARK, false, true, 130 + rng.nextInt(30)));

            Vec3 prowPos = podPos.add(hullFwd.scale(off[1] > 0 ? 0.85D : -0.85D)).add(0.0D, 0.15D, 0.0D);
            addPiece(new DebrisPiece(prowPos, radialBurst(prowPos, blastCore, rng, 0.48D, 0.44D), -bodyYawDeg, 0,
                    randSpin(rng, 14), randSpin(rng, 14), randSpin(rng, 14),
                    0.96F, 0.32F, 0.36F, COL_HAZARD_YELLOW, false, false, 110 + rng.nextInt(25)));
        }

        // 3. Heavy low-profile turret block popping upward (turret toss!) + commander sight
        Vec3 turretCenter = base.add(0.0D, 3.15D, 0.0D).add(hullFwd.scale(-0.25D));
        addPiece(new DebrisPiece(turretCenter, radialBurst(turretCenter, blastCore, rng, 0.32D, 0.82D), -turretYawDeg, 0,
                randSpin(rng, 9), randSpin(rng, 10), randSpin(rng, 8),
                1.95F, 0.96F, 2.10F, COL_OLIVE, false, true, 140 + rng.nextInt(30)));

        Vec3 sightPos = turretCenter.add(0.0D, 0.95D, 0.0D).add(turretRight.scale(0.60D)).add(turretFwd.scale(0.55D));
        addPiece(new DebrisPiece(sightPos, radialBurst(sightPos, blastCore, rng, 0.40D, 0.88D), -turretYawDeg, 0,
                randSpin(rng, 18), randSpin(rng, 18), randSpin(rng, 18),
                0.56F, 0.46F, 0.56F, COL_OLIVE_DARK, false, false, 108 + rng.nextInt(24)));

        // 4. Heavy siege cannon barrel, twin barrels & cyan energy rail shards
        Vec3 siegeBarrelPos = turretCenter.add(turretFwd.scale(2.15D)).add(0.0D, 0.15D, 0.0D);
        addPiece(new DebrisPiece(siegeBarrelPos, radialBurst(siegeBarrelPos, blastCore, rng, 0.56D, 0.72D).add(turretFwd.scale(0.28D)),
                -turretYawDeg, -18.0F, randSpin(rng, 12), randSpin(rng, 11), randSpin(rng, 10),
                0.68F, 0.60F, 2.35F, COL_GUNMETAL_LIGHT, false, true, 132 + rng.nextInt(28)));

        for (int s : new int[]{-1, 1}) {
            Vec3 twinPos = turretCenter.add(turretFwd.scale(1.65D)).add(turretRight.scale(s * 0.52D));
            addPiece(new DebrisPiece(twinPos, radialBurst(twinPos, blastCore, rng, 0.52D, 0.62D), -turretYawDeg, 0,
                    randSpin(rng, 16), randSpin(rng, 16), randSpin(rng, 14),
                    0.38F, 0.38F, 1.38F, COL_GUNMETAL, false, true, 114 + rng.nextInt(25)));

            Vec3 railPos = siegeBarrelPos.add(turretRight.scale(s * 0.36D));
            addPiece(new DebrisPiece(railPos, radialBurst(railPos, blastCore, rng, 0.60D, 0.78D), -turretYawDeg, 0,
                    randSpin(rng, 26), randSpin(rng, 26), randSpin(rng, 26),
                    0.16F, 0.20F, 0.96F, COL_GLOW_CYAN, true, false, 96 + rng.nextInt(22)));

            // Glowing orange rear bustle counterweights
            Vec3 bustlePos = turretCenter.add(turretFwd.scale(-1.55D)).add(turretRight.scale(s * 0.75D));
            addPiece(new DebrisPiece(bustlePos, radialBurst(bustlePos, blastCore, rng, 0.50D, 0.66D), -turretYawDeg, 0,
                    randSpin(rng, 15), randSpin(rng, 15), randSpin(rng, 15),
                    0.78F, 0.76F, 0.56F, COL_GLOW_AMBER, true, true, 112 + rng.nextInt(26)));
        }

        // Wide ground dust & smoke shockwave ring
        for (int i = 0; i < 24; i++) {
            double ang = (Math.PI * 2.0D * i) / 24.0D;
            level.addParticle(ModParticles.VOXEL_SMOKE.get(),
                    base.x + Math.cos(ang) * 2.15D, base.y + 0.60D, base.z + Math.sin(ang) * 2.15D,
                    Math.cos(ang) * 0.32D, 0.09D, Math.sin(ang) * 0.32D);
        }
    }

    /**
     * Spawns 3D tumbling, bouncing, smoking scorched terrain clods & glowing shrapnel slivers
     * ejected from shell / artillery impacts (works even when block destruction is disabled).
     */
    public static void spawnExplosionDebris(
            ClientLevel level,
            Vec3 center,
            float radius,
            byte styleId
    ) {
        RandomSource rng = level.random;
        boolean pulseSiege = styleId == com.villagerwarfare.network.S2CExplosionVfxPayload.STYLE_PULSE_SIEGE_SHOCK;
        boolean heavy = pulseSiege || styleId == com.villagerwarfare.network.S2CExplosionVfxPayload.STYLE_HEAVY_ARTILLERY;

        // Sample ground block tint below detonation point for natural-looking earth/stone chunks
        BlockPos groundPos = BlockPos.containing(center.x, center.y - 0.65D, center.z);
        BlockState groundState = level.getBlockState(groundPos);
        int earthCol = groundState.isAir()
                ? COL_GUNMETAL_DARK
                : groundState.getMapColor(level, groundPos).col;
        if (earthCol == 0) {
            earthCol = COL_ARMOR_SLATE;
        }
        int scorchedCol = darkenRgb(earthCol, 0.55F);

        int chunkCount = pulseSiege ? 18 : (heavy ? 13 : 7);
        double powerScale = Mth.clamp(radius / 5.0D, 0.55D, 1.75D);

        for (int i = 0; i < chunkCount; i++) {
            double ang = (Math.PI * 2.0D * i) / chunkCount + (rng.nextDouble() - 0.5D) * 0.35D;
            double ringDist = 0.25D + rng.nextDouble() * Math.min(1.6D, radius * 0.28D);
            Vec3 spawnPos = center.add(Math.cos(ang) * ringDist, 0.18D + rng.nextDouble() * 0.35D, Math.sin(ang) * ringDist);

            double hVel = (0.18D + rng.nextDouble() * 0.36D) * powerScale;
            double yVel = (0.34D + rng.nextDouble() * 0.44D) * powerScale;
            Vec3 vel = new Vec3(Math.cos(ang) * hVel, yVel, Math.sin(ang) * hVel);

            boolean glowingShard = (pulseSiege && i % 3 == 0) || (!pulseSiege && heavy && i % 4 == 0);
            int color = glowingShard
                    ? (pulseSiege ? COL_GLOW_CYAN : COL_GLOW_AMBER)
                    : (i % 2 == 0 ? scorchedCol : earthCol);
            float sx = glowingShard ? (0.14F + rng.nextFloat() * 0.14F) : (0.24F + rng.nextFloat() * (heavy ? 0.34F : 0.20F));
            float sy = glowingShard ? (0.12F + rng.nextFloat() * 0.12F) : (0.18F + rng.nextFloat() * (heavy ? 0.26F : 0.16F));
            float sz = glowingShard ? (0.30F + rng.nextFloat() * 0.28F) : (0.24F + rng.nextFloat() * (heavy ? 0.34F : 0.20F));

            addPiece(new DebrisPiece(
                    spawnPos,
                    vel,
                    rng.nextFloat() * 360.0F,
                    rng.nextFloat() * 90.0F - 45.0F,
                    randSpin(rng, glowingShard ? 24.0F : 15.0F),
                    randSpin(rng, glowingShard ? 24.0F : 15.0F),
                    randSpin(rng, glowingShard ? 24.0F : 15.0F),
                    sx, sy, sz,
                    color,
                    glowingShard,
                    heavy || i % 2 == 0,
                    (heavy ? 58 : 40) + rng.nextInt(26)
            ));
        }
    }

    private static int darkenRgb(int rgb, float factor) {
        int r = Mth.clamp((int) (((rgb >> 16) & 0xFF) * factor), 0, 255);
        int g = Mth.clamp((int) (((rgb >> 8) & 0xFF) * factor), 0, 255);
        int b = Mth.clamp((int) ((rgb & 0xFF) * factor), 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    private static Vec3 horizontalRight(Vec3 forward) {
        Vec3 r = forward.cross(new Vec3(0.0D, 1.0D, 0.0D));
        return r.lengthSqr() < 1.0E-5D ? new Vec3(1.0D, 0.0D, 0.0D) : r.normalize();
    }

    private static Vec3 radialBurst(Vec3 partPos, Vec3 blastCore, RandomSource rng, double horizPower, double liftPower) {
        Vec3 out = partPos.subtract(blastCore);
        Vec3 horiz = new Vec3(out.x, 0.0D, out.z);
        Vec3 dir = horiz.lengthSqr() > 1.0E-4D
                ? horiz.normalize()
                : new Vec3(rng.nextDouble() - 0.5D, 0.0D, rng.nextDouble() - 0.5D).normalize();
        double hScale = horizPower * (0.65D + rng.nextDouble() * 0.75D);
        double yVel = liftPower * (0.55D + rng.nextDouble() * 0.70D) + Math.max(0.0D, out.y * 0.10D);
        double jitterX = (rng.nextDouble() - 0.5D) * 0.14D;
        double jitterZ = (rng.nextDouble() - 0.5D) * 0.14D;
        return new Vec3(dir.x * hScale + jitterX, yVel, dir.z * hScale + jitterZ);
    }

    private static float randSpin(RandomSource rng, float maxDegPerTick) {
        return (rng.nextFloat() * 2.0F - 1.0F) * maxDegPerTick;
    }

    private static void addPiece(DebrisPiece piece) {
        while (ACTIVE_PIECES.size() >= MAX_DEBRIS_PIECES) {
            ACTIVE_PIECES.remove(0);
        }
        ACTIVE_PIECES.add(piece);
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            ACTIVE_PIECES.clear();
            return;
        }
        if (mc.isPaused() || ACTIVE_PIECES.isEmpty()) {
            return;
        }

        RandomSource rng = level.random;
        Iterator<DebrisPiece> it = ACTIVE_PIECES.iterator();
        while (it.hasNext()) {
            DebrisPiece p = it.next();
            p.ageTicks++;
            if (p.ageTicks >= p.maxAgeTicks) {
                it.remove();
                continue;
            }

            p.prevX = p.x;
            p.prevY = p.y;
            p.prevZ = p.z;
            p.prevRotX = p.rotX;
            p.prevRotY = p.rotY;
            p.prevRotZ = p.rotZ;

            p.vy -= GRAVITY;
            p.vx *= AIR_DRAG;
            p.vz *= AIR_DRAG;

            // Horizontal movement + wall bounce
            double nextX = p.x + p.vx;
            if (isSolidBlockAt(level, nextX, p.y, p.z)) {
                p.vx = -p.vx * 0.42D;
            } else {
                p.x = nextX;
            }

            double nextZ = p.z + p.vz;
            if (isSolidBlockAt(level, p.x, p.y, nextZ)) {
                p.vz = -p.vz * 0.42D;
            } else {
                p.z = nextZ;
            }

            // Vertical movement + ground bounce & friction settling
            double nextY = p.y + p.vy;
            double floorY = findFloorY(level, p.x, nextY - p.supportRadius, p.z);
            if (!Double.isNaN(floorY) && nextY - p.supportRadius <= floorY) {
                p.y = floorY + p.supportRadius;
                if (p.vy < -0.10D) {
                    p.vy = -p.vy * 0.36D;
                    p.vx *= 0.72D;
                    p.vz *= 0.72D;
                    p.rotVx *= 0.62F;
                    p.rotVy *= 0.62F;
                    p.rotVz *= 0.62F;
                    p.onGround = false;
                } else {
                    p.vy = 0.0D;
                    p.vx *= 0.58D;
                    p.vz *= 0.58D;
                    p.rotVx *= 0.45F;
                    p.rotVy *= 0.45F;
                    p.rotVz *= 0.45F;
                    p.onGround = true;
                }
            } else {
                p.y = nextY;
                p.onGround = false;
            }

            p.rotX += p.rotVx;
            p.rotY += p.rotVy;
            p.rotZ += p.rotVz;

            if (p.smoking && p.ageTicks < 34 && rng.nextFloat() < (p.onGround ? 0.08F : 0.24F)) {
                level.addParticle(ModParticles.VOXEL_SMOKE.get(), p.x, p.y + 0.06D, p.z, 0.0D, 0.025D, 0.0D);
            }
        }
    }

    private static boolean isSolidBlockAt(ClientLevel level, double x, double y, double z) {
        BlockPos pos = BlockPos.containing(x, y, z);
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return false;
        }
        VoxelShape shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) {
            return false;
        }
        double localY = y - pos.getY();
        return localY >= shape.min(Direction.Axis.Y) && localY <= shape.max(Direction.Axis.Y);
    }

    private static double findFloorY(ClientLevel level, double x, double footY, double z) {
        BlockPos pos = BlockPos.containing(x, footY, z);
        BlockState state = level.getBlockState(pos);
        if (!state.isAir()) {
            VoxelShape shape = state.getCollisionShape(level, pos);
            if (!shape.isEmpty()) {
                return pos.getY() + shape.max(Direction.Axis.Y);
            }
        }
        return Double.NaN;
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || ACTIVE_PIECES.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        Vec3 camPos = event.getCamera().getPosition();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        RenderType renderType = RenderType.entityTranslucent(DEBRIS_METAL_TEXTURE);
        VertexConsumer consumer = bufferSource.getBuffer(renderType);

        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);

        for (DebrisPiece p : ACTIVE_PIECES) {
            float age = p.ageTicks + partialTick;
            float remaining = p.maxAgeTicks - age;
            if (remaining <= 0.0F) {
                continue;
            }
            float fade = remaining < 18.0F ? Mth.clamp(remaining / 18.0F, 0.0F, 1.0F) : 1.0F;
            float scale = remaining < 18.0F ? (0.35F + 0.65F * fade) : 1.0F;

            double ix = Mth.lerp(partialTick, p.prevX, p.x);
            double iy = Mth.lerp(partialTick, p.prevY, p.y);
            double iz = Mth.lerp(partialTick, p.prevZ, p.z);
            float rx = Mth.lerp(partialTick, p.prevRotX, p.rotX);
            float ry = Mth.lerp(partialTick, p.prevRotY, p.rotY);
            float rz = Mth.lerp(partialTick, p.prevRotZ, p.rotZ);

            int light = p.emissive
                    ? LightTexture.FULL_BRIGHT
                    : LevelRenderer.getLightColor(level, BlockPos.containing(ix, iy + 0.1D, iz));

            poseStack.pushPose();
            poseStack.translate(ix, iy, iz);
            poseStack.mulPose(Axis.YP.rotationDegrees(ry));
            poseStack.mulPose(Axis.XP.rotationDegrees(rx));
            poseStack.mulPose(Axis.ZP.rotationDegrees(rz));

            float hx = p.halfX * scale;
            float hy = p.halfY * scale;
            float hz = p.halfZ * scale;

            int baseR = (p.colorRgb >> 16) & 0xFF;
            int baseG = (p.colorRgb >> 8) & 0xFF;
            int baseB = p.colorRgb & 0xFF;
            int alpha = Math.max(12, Math.round(255.0F * fade));

            renderBox(consumer, poseStack.last(), hx, hy, hz, baseR, baseG, baseB, alpha, light);
            poseStack.popPose();
        }

        poseStack.popPose();
        bufferSource.endBatch(renderType);
    }

    private static void renderBox(
            VertexConsumer vc,
            PoseStack.Pose pose,
            float hx,
            float hy,
            float hz,
            int r,
            int g,
            int b,
            int a,
            int light
    ) {
        // +Y (top, brightest)
        emitQuad(vc, pose, -hx, hy, -hz, -hx, hy, hz, hx, hy, hz, hx, hy, -hz,
                scaleC(r, 1.0F), scaleC(g, 1.0F), scaleC(b, 1.0F), a, light, 0, 1, 0);
        // -Y (bottom, darkest)
        emitQuad(vc, pose, -hx, -hy, hz, -hx, -hy, -hz, hx, -hy, -hz, hx, -hy, hz,
                scaleC(r, 0.56F), scaleC(g, 0.56F), scaleC(b, 0.56F), a, light, 0, -1, 0);
        // -Z (north)
        emitQuad(vc, pose, hx, -hy, -hz, -hx, -hy, -hz, -hx, hy, -hz, hx, hy, -hz,
                scaleC(r, 0.85F), scaleC(g, 0.85F), scaleC(b, 0.85F), a, light, 0, 0, -1);
        // +Z (south)
        emitQuad(vc, pose, -hx, -hy, hz, hx, -hy, hz, hx, hy, hz, -hx, hy, hz,
                scaleC(r, 0.85F), scaleC(g, 0.85F), scaleC(b, 0.85F), a, light, 0, 0, 1);
        // -X (west)
        emitQuad(vc, pose, -hx, -hy, -hz, -hx, -hy, hz, -hx, hy, hz, -hx, hy, -hz,
                scaleC(r, 0.72F), scaleC(g, 0.72F), scaleC(b, 0.72F), a, light, -1, 0, 0);
        // +X (east)
        emitQuad(vc, pose, hx, -hy, hz, hx, -hy, -hz, hx, hy, -hz, hx, hy, hz,
                scaleC(r, 0.72F), scaleC(g, 0.72F), scaleC(b, 0.72F), a, light, 1, 0, 0);
    }

    private static void emitQuad(
            VertexConsumer vc,
            PoseStack.Pose pose,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float x4, float y4, float z4,
            int r, int g, int b, int a,
            int light,
            float nx, float ny, float nz
    ) {
        vc.addVertex(pose, x1, y1, z1).setColor(r, g, b, a).setUv(0.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x2, y2, z2).setColor(r, g, b, a).setUv(1.0F, 1.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x3, y3, z3).setColor(r, g, b, a).setUv(1.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x4, y4, z4).setColor(r, g, b, a).setUv(0.0F, 0.0F).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }

    private static int scaleC(int c, float mul) {
        return Mth.clamp(Math.round(c * mul), 0, 255);
    }

    private ClientDebrisManager() {
    }
}
