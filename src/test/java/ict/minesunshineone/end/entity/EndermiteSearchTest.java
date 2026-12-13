package ict.minesunshineone.end.entity;

/** Standalone JVM contract for the search clock, including an entire unsuccessful love period. */
public final class EndermiteSearchTest {
    public static void main(String[] args) {
        var clock = new EndermiteFarming.SearchCooldown();
        int scans = 0;
        for (int tick = 0; tick < 600; tick++) {
            boolean due = clock.tick();
            if (due != (tick % 10 == 0)) {
                throw new AssertionError("Unexpected search cadence at tick " + tick);
            }
            if (due) scans++;
        }
        if (scans != 60) throw new AssertionError("Unexpected scan count: " + scans);
        System.out.println("EndermiteSearchTest PASSED");
    }
}
