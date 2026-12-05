package shina.wallwarRebirth.server;

public interface MiningLockAccess {
    boolean miningLocked();

    void noteMiningSwing();

    void stopBuildingMining();
}
