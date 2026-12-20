package com.villagerwarfare.combat;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Parabolic ballistics solver with discrete tick drag/gravity compensation and first-order moving-target lead.
 * Shared across cannon turrets, tanks, IFVs, artillery, and naval batteries.
 */
public final class BallisticsMath {
    public record AimSolution(
            float yawDeg,
            float pitchDeg,
            double flightTicks,
            float unclampedPitchDeg,
            boolean inPitchLimits
    ) {
        public AimSolution(float yawDeg, float pitchDeg, double flightTicks) {
            this(yawDeg, pitchDeg, flightTicks, pitchDeg, true);
        }
    }

    /**
     * Solves low-arc ballistic yaw/pitch angles (Minecraft rotation convention: pitch < 0 looks up)
     * from {@code origin} to a potentially moving target.
     */
    public static AimSolution solveParabolicAim(
            Vec3 origin,
            Vec3 targetPos,
            Vec3 targetVelocity,
            double shellSpeed,
            double gravity,
            double drag,
            float minPitchDeg,
            float maxPitchDeg
    ) {
        double speed = Math.max(0.25D, shellSpeed);
        Vec3 aimTarget = targetPos;
        double estimatedTicks = origin.distanceTo(targetPos) / speed;

        // 3 fixed-point iterations to refine lead point & flight duration under drag
        for (int iter = 0; iter < 3; iter++) {
            double clampedLeadTicks = Math.min(estimatedTicks, 45.0D);
            aimTarget = targetPos.add(
                    targetVelocity.x * clampedLeadTicks,
                    targetVelocity.y * clampedLeadTicks * 0.5D,
                    targetVelocity.z * clampedLeadTicks
            );
            double dist = origin.distanceTo(aimTarget);
            double avgSpeedFactor = drag < 0.9999D
                    ? Math.max(0.45D, (1.0D - Math.pow(drag, Math.max(1.0D, estimatedTicks))) / Math.max(1.0E-4D, (1.0D - drag) * Math.max(1.0D, estimatedTicks)))
                    : 1.0D;
            estimatedTicks = dist / Math.max(0.25D, speed * avgSpeedFactor);
        }

        Vec3 delta = aimTarget.subtract(origin);
        double horizDist = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        float yawDeg = horizDist > 1.0E-5D
                ? (float) (Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG)
                : 0.0F;

        if (gravity <= 1.0E-6D || horizDist < 0.5D) {
            float directPitch = (float) (-Mth.atan2(delta.y, Math.max(1.0E-5D, horizDist)) * Mth.RAD_TO_DEG);
            float clampedDirect = Mth.clamp(directPitch, minPitchDeg, maxPitchDeg);
            boolean directInLimits = directPitch >= minPitchDeg && directPitch <= maxPitchDeg;
            return new AimSolution(yawDeg, clampedDirect, estimatedTicks, directPitch, directInLimits);
        }

        // Solve exact vacuum low-arc angle, then refine with discrete tick integration when drag < 1
        double v2 = speed * speed;
        double v4 = v2 * v2;
        double disc = v4 - gravity * (gravity * horizDist * horizDist + 2.0D * delta.y * v2);

        double elevRad;
        if (disc >= 0.0D) {
            elevRad = Math.atan((v2 - Math.sqrt(disc)) / (gravity * horizDist));
        } else {
            // Target beyond flat-range envelope: elevate toward optimal long-range lob (~42 deg)
            elevRad = Math.toRadians(42.0D);
        }

        // Two discrete-tick correction passes for exact hit under Minecraft drag/gravity stepping
        if (drag < 0.9999D && disc >= 0.0D) {
            for (int pass = 0; pass < 2; pass++) {
                double simY = simulateYAtHorizDist(speed, elevRad, gravity, drag, horizDist);
                double errY = delta.y - simY;
                if (Math.abs(errY) < 0.05D) {
                    break;
                }
                elevRad += Math.atan2(errY, Math.max(1.0D, horizDist)) * 0.85D;
            }
        }

        // Convert mathematical elevation (+up) to Minecraft pitch (-up, +down)
        float rawMcPitchDeg = (float) (-Math.toDegrees(elevRad));
        float mcPitchDeg = Mth.clamp(rawMcPitchDeg, minPitchDeg, maxPitchDeg);
        boolean inLimits = disc >= 0.0D && rawMcPitchDeg >= minPitchDeg && rawMcPitchDeg <= maxPitchDeg;
        return new AimSolution(yawDeg, mcPitchDeg, estimatedTicks, rawMcPitchDeg, inLimits);
    }

    private static double simulateYAtHorizDist(
            double speed,
            double elevRad,
            double gravity,
            double drag,
            double targetHoriz
    ) {
        double vx = speed * Math.cos(elevRad);
        double vy = speed * Math.sin(elevRad);
        double x = 0.0D;
        double y = 0.0D;

        for (int tick = 0; tick < 160; tick++) {
            double nextX = x + vx;
            double nextY = y + vy;
            if (nextX >= targetHoriz) {
                double frac = vx > 1.0E-5D ? (targetHoriz - x) / vx : 0.0D;
                return y + vy * Mth.clamp(frac, 0.0D, 1.0D);
            }
            x = nextX;
            y = nextY;
            vx *= drag;
            vy = vy * drag - gravity;
            if (vx < 0.02D) {
                break;
            }
        }
        return y;
    }

    private BallisticsMath() {
    }
}
