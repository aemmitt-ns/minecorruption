package minecorruption.core;

/** Thrown by {@link Cpu#step()} when the processor cannot continue. */
public final class CpuFault extends RuntimeException {
    public CpuFault(String message) {
        super(message, null, false, false);
    }
}
