package ict.minesunshineone.end.block;

public final class EnderMintRules {
    private EnderMintRules() { }
    public static int growthBound(float soilBonus, boolean eastWest, boolean northSouth, boolean diagonal) {
        return ict.minesunshineone.addons.block.NativeCropGrowth.growthBound(soilBonus, eastWest, northSouth, diagonal);
    }
}
