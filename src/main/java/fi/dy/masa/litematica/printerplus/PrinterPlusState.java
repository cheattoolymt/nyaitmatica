package fi.dy.masa.litematica.printerplus;

public enum PrinterPlusState {
    IDLE, ANALYZING, PLAN, SUPPLY_MOVE, RESTOCK, MOVE, RETURN, PLACE, CHECK,
    VERIFY, LIGHTING, PAUSING, PAUSED, WAITING_FOR_MATERIALS, RECOVERING, COMPLETE, STOPPED, ERROR;

    public boolean running() {
        switch (this) {
            case ANALYZING: case PLAN: case SUPPLY_MOVE: case RESTOCK:
            case MOVE: case RETURN: case PLACE: case CHECK: case VERIFY: case LIGHTING: case PAUSING: case RECOVERING:
                return true;
            default:
                return false;
        }
    }
}
