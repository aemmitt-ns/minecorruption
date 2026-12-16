package minecorruption.core;

/**
 * What a machine is plugged into. The live block's host emits real redstone; a
 * debugger mirror's host only prints, which is what keeps the debugger from opening doors.
 */
public interface Host {
    void consoleOutput(int ch);

    void redstoneChanged(int face, int level);

    Host NONE = new Host() {
        @Override public void consoleOutput(int ch) {}
        @Override public void redstoneChanged(int face, int level) {}
    };
}
