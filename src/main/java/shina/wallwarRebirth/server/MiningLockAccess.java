package shina.wallwarRebirth.server;

import net.minecraft.core.BlockPos;

public interface MiningLockAccess {
    boolean miningLocked();

    BlockPos miningPos();

    void stopBuildingMining();
}
