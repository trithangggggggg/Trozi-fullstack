package ra.demo.model.enums;

public enum ReputationEvent {
    ESCROW_DISBURSED(2),
    FIVE_STAR(2),
    CANCELLED_VIEWING(-5),
    VERIFIED_MISMATCH(-5),
    OFF_PLATFORM(-5),
    EARLY_TERMINATION(-5),
    MONTHLY_RECOVERY(1);

    public final int points;

    ReputationEvent(int points) {
        this.points = points;
    }
}
