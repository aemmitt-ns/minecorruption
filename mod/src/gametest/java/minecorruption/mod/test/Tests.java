package minecorruption.mod.test;

import java.util.Arrays;

/** Which of the play-throughs to run this time. */
final class Tests {
    private Tests() {}

    /**
     * True if this test should sit this run out: `-PnoMod` runs only NoModTest (and the others
     * never run in that mode), and `-Ponly=A,B` narrows a run to the named tests.
     */
    static boolean skip(Object test) {
        String name = test.getClass().getSimpleName();
        if (Boolean.getBoolean("minecorruption.noClient") != name.equals("NoModTest")) return true;
        String only = System.getProperty("minecorruption.only", "");
        return !only.isEmpty() && Arrays.stream(only.split(",")).noneMatch(n -> n.trim().equals(name));
    }
}
