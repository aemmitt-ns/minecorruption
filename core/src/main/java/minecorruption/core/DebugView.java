package minecorruption.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Everything a debugger screen shows at one moment: where the machine is, its
 * registers, the code around the program counter, a window of memory and the
 * redstone ports. Plain data, so it can be sent to a client and drawn there.
 */
public record DebugView(String status, int pc, List<String> registerNames, int[] registers, int registerDigits,
        String flags, List<Line> code, int memoryBase, byte[] memory, int[] redstoneIn, int[] redstoneOut,
        int stackPointer, List<StackEntry> stack) {

    /** One line of disassembly. {@code label} is empty unless a name starts here. */
    public record Line(int address, String label, String bytes, String text, boolean breakpoint) {}

    /** One word on the stack. {@code name} says where it points if it looks like an address in the program, else empty. */
    public record StackEntry(int address, int value, String name) {}

    public byte[] encode() {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF(status);
            out.writeInt(pc);
            out.writeByte(registerDigits);
            out.writeByte(registers.length);
            for (int i = 0; i < registers.length; i++) {
                out.writeUTF(registerNames.get(i));
                out.writeInt(registers[i]);
            }
            out.writeUTF(flags);
            out.writeShort(code.size());
            for (Line line : code) {
                out.writeInt(line.address);
                out.writeUTF(line.label);
                out.writeUTF(line.bytes);
                out.writeUTF(line.text);
                out.writeBoolean(line.breakpoint);
            }
            out.writeInt(memoryBase);
            out.writeShort(memory.length);
            out.write(memory);
            for (int v : redstoneIn) out.writeByte(v);
            for (int v : redstoneOut) out.writeByte(v);
            out.writeInt(stackPointer);
            out.writeByte(stack.size());
            for (StackEntry e : stack) {
                out.writeInt(e.address);
                out.writeInt(e.value);
                out.writeUTF(e.name);
            }
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static DebugView decode(byte[] data) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
            String status = in.readUTF();
            int pc = in.readInt();
            int digits = in.readUnsignedByte();
            int count = in.readUnsignedByte();
            List<String> names = new ArrayList<>();
            int[] registers = new int[count];
            for (int i = 0; i < count; i++) {
                names.add(in.readUTF());
                registers[i] = in.readInt();
            }
            String flags = in.readUTF();
            List<Line> code = new ArrayList<>();
            for (int i = 0, n = in.readUnsignedShort(); i < n; i++) {
                code.add(new Line(in.readInt(), in.readUTF(), in.readUTF(), in.readUTF(), in.readBoolean()));
            }
            int base = in.readInt();
            byte[] memory = new byte[in.readUnsignedShort()];
            in.readFully(memory);
            int[] rsIn = new int[6], rsOut = new int[6];
            for (int f = 0; f < 6; f++) rsIn[f] = in.readUnsignedByte();
            for (int f = 0; f < 6; f++) rsOut[f] = in.readUnsignedByte();
            int stackPointer = in.readInt();
            List<StackEntry> stack = new ArrayList<>();
            for (int i = 0, n = in.readUnsignedByte(); i < n; i++) stack.add(new StackEntry(in.readInt(), in.readInt(), in.readUTF()));
            return new DebugView(status, pc, names, registers, digits, flags, code, base, memory, rsIn, rsOut, stackPointer, stack);
        } catch (IOException e) {
            throw new IllegalArgumentException("truncated debugger view", e);
        }
    }
}
