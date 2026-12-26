package fi.dy.masa.litematica.printerplus;

import baritone.Baritone;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.movement.ActionCosts;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;
import baritone.pathing.movement.CalculationContext;
import baritone.utils.PathingCommandContext;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.Vec3d;

final class PrinterPlusMovement {
    enum Result { MOVING, ARRIVED, BLOCKED, INTERRUPTED, UNAVAILABLE }
    private GroundProcess ground;
    private Baritone registeredWith;
    private int stationaryTicks;
    private int travelTicks;
    private Vec3d lastGroundPosition;

    boolean active() {
        return ground != null && ground.isActive();
    }

    Result move(Minecraft mc, Goal goal) {
        Baritone baritone = BundledBaritone.primary();

        if (goal.isInGoal(mc.player.getPosition())) {
            release();
            return Result.ARRIVED;
        }
        if (++travelTicks > 20 * 180) {
            release();
            return Result.BLOCKED;
        }
        if (ground != null && ground.failed) {
            Result result = ground.interrupted ? Result.INTERRUPTED : Result.BLOCKED;
            release();
            return result;
        }
        if ((ground == null || !ground.isActive()) && BundledBaritone.isWorking()) {
            release();
            return Result.INTERRUPTED;
        }
        if (baritone == null) {
            release();
            return Result.UNAVAILABLE;
        }
        if (registeredWith != baritone) {
            ground = new GroundProcess();
            baritone.getPathingControlManager().registerProcess(ground);
            registeredWith = baritone;
        }
        if (!ground.isActive()) ground.begin(baritone, goal);
        ground.held = false;
        Vec3d position = mc.player.getPositionVector();
        if (lastGroundPosition == null || lastGroundPosition.squareDistanceTo(position) > 0.0625) {
            lastGroundPosition = position;
            stationaryTicks = 0;
        } else if (!baritone.getPathingBehavior().getInProgress().isPresent() && ++stationaryTicks >= 100) {
            release();
            return Result.BLOCKED;
        }
        return Result.MOVING;
    }

    void release() {
        if (ground != null) {
            if (registeredWith.getPathingControlManager().mostRecentInControl().orElse(null) == ground) {
                registeredWith.getPathingBehavior().secretInternalSegmentCancel();
                registeredWith.getInputOverrideHandler().clearAllKeys();
            }
            ground.release();
        }
        lastGroundPosition = null;
        stationaryTicks = 0;
        travelTicks = 0;
    }

    void hold() {
        if (active()) ground.held = true;
    }

    // A lower priority than manual Baritone tasks lets the player take control.
    private static final class GroundProcess implements IBaritoneProcess {
        private PathingCommand command;
        private boolean failed;
        private boolean interrupted;
        private boolean held;

        void begin(Baritone baritone, Goal goal) {
            release();
            command = new PathingCommandContext(goal, PathingCommandType.SET_GOAL_AND_PATH,
                    new CalculationContext(baritone, true) {
                        {
                            maxFallHeightNoWater = Math.min(maxFallHeightNoWater, 1);
                        }

                        @Override
                        public double costOfPlacingAt(int x, int y, int z, IBlockState current) {
                            return ActionCosts.COST_INF;
                        }

                        @Override
                        public double breakCostMultiplierAt(int x, int y, int z, IBlockState current) {
                            return ActionCosts.COST_INF;
                        }

                        @Override
                        public double placeBucketCost() {
                            return ActionCosts.COST_INF;
                        }
                    });
        }

        void release() {
            command = null;
            failed = interrupted = held = false;
        }

        @Override public boolean isActive() { return command != null; }
        @Override public boolean isTemporary() { return false; }
        @Override public double priority() { return DEFAULT_PRIORITY - 1; }
        @Override public String displayName0() { return "Printer+ travel"; }

        @Override
        public void onLostControl() {
            if (isActive()) {
                command = null;
                failed = interrupted = true;
            }
        }

        @Override
        public PathingCommand onTick(boolean calcFailed, boolean safeToCancel) {
            if (held) return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
            if (!calcFailed) return command;
            command = null;
            failed = true;
            return new PathingCommand(null, PathingCommandType.CANCEL_AND_SET_GOAL);
        }
    }
}
