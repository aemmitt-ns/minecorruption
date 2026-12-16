package minecorruption.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/** A memory-mapped peripheral. Offsets are relative to where it is mapped on the {@link Bus}. */
public interface Device {
    int size();

    int read(int offset);

    void write(int offset, int value);

    void reset();

    void save(DataOutput out) throws IOException;

    void load(DataInput in) throws IOException;
}
