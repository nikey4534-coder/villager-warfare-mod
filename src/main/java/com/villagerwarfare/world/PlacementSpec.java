package com.villagerwarfare.world;

/**
 * Dimensional and terrain compliance specification for deployable military structures (turrets, bunkers, etc.).
 */
public record PlacementSpec(
        int widthX,
        int heightY,
        int depthZ,
        boolean requireSolidFoundation,
        boolean allowLiquid
) {
    public static final PlacementSpec QUAD_MG_TURRET = new PlacementSpec(2, 2, 2, true, false);
    public static final PlacementSpec CANNON_TURRET = new PlacementSpec(3, 4, 3, true, false);

    public static PlacementSpec landStructure(int widthX, int heightY, int depthZ) {
        return new PlacementSpec(widthX, heightY, depthZ, true, false);
    }

    public String dimensionsText() {
        return this.widthX + "×" + this.heightY + "×" + this.depthZ;
    }

    public String footprintText() {
        return this.widthX + "×" + this.depthZ;
    }
}
