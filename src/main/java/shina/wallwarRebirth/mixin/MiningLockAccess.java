package shina.wallwarRebirth.mixin;

import net.minecraft.core.BlockPos;

public interface MiningLockAccess {
    boolean miningLocked();

    BlockPos miningPos();
}
