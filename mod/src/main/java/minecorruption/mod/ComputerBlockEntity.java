package minecorruption.mod;

import com.mojang.serialization.Codec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;
import minecorruption.core.Architecture;
import minecorruption.core.Architectures;
import minecorruption.core.Firmware;
import minecorruption.core.Host;
import minecorruption.core.InputText;
import minecorruption.core.Machine;
import minecorruption.core.msp430.Msp430Assembler;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Holds the live machine for one computer block and connects it to the world. Server-side only in effect. */
public final class ComputerBlockEntity extends BlockEntity {
    /** Instructions per game tick: 40,000 a second. */
    private static final int STEPS_PER_TICK = 2000;
    private static final int LOG_LIMIT = 8192;
    private static final double REACH_SQUARED = 8 * 8;

    private Identifier firmwareId = Minecorruption.id("tutorial");
    private String secret = "";           // the security module's password; never part of the machine's memory
    private UUID owner;                   // who placed it; null if a command did
    private String source;                // a program written in the in-game editor; null while running datapack firmware
    private String sourceHints = "";
    private Machine machine;
    private int firmwareHash;
    private byte[] savedState;            // loaded from disk, waiting for the machine to be built
    private int savedHash;
    private final StringBuilder log = new StringBuilder();      // what the terminal shows
    private final StringBuilder unsent = new StringBuilder();   // the part viewers haven't been sent yet
    private final Set<UUID> viewers = new HashSet<>();
    private boolean outputsChanged;
    private boolean stopAnnounced;

    private final Host world = new Host() {
        @Override public void consoleOutput(int ch) {
            print(String.valueOf(ch == '\n' || (ch >= 0x20 && ch < 0x7F) ? (char) ch : '.'));
        }

        @Override public void redstoneChanged(int face, int level) {
            outputsChanged = true;      // applied after the CPU's time slice, not in the middle of it
        }
    };

    public ComputerBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.COMPUTER_ENTITY, pos, state);
    }

    /** The live machine, built on first use. Null on the client, or if the firmware isn't in any datapack. */
    public Machine machine() {
        if (machine == null && level != null && !level.isClientSide()) {
            if (source != null) {
                try {
                    Architecture arch = Architectures.get(SOURCE_ARCH);
                    machine = new Machine(arch, arch.assemble(source).withHints(Firmware.parseHints(sourceHints)));
                } catch (RuntimeException e) {      // it assembled when it was saved, so this means the assembler changed
                    Minecorruption.LOG.warn("Stored program at {} no longer assembles: {}", worldPosition, e.getMessage());
                    return null;
                }
                firmwareHash = 31 * source.hashCode() + sourceHints.hashCode();
            } else {
                FirmwareRegistry.Entry entry = FirmwareRegistry.get(firmwareId);
                if (entry == null) return null;
                machine = new Machine(entry.arch(), entry.firmware());
                firmwareHash = entry.hash();
            }
            if (savedState != null && savedHash == firmwareHash) {
                try {
                    machine.restore(savedState);
                } catch (IllegalArgumentException e) {
                    Minecorruption.LOG.warn("Discarding unreadable machine state at {}: {}", worldPosition, e.getMessage());
                    machine.reset();
                }
            }
            savedState = null;
            machine.setHost(world);
            machine.hsm().setSecret(secret.getBytes(StandardCharsets.ISO_8859_1));
            outputsChanged = true;
            refreshInputs();
        }
        return machine;
    }

    public Identifier firmwareId() {
        return firmwareId;
    }

    /** What this computer is running, for window titles. */
    public String title() {
        return source != null ? "custom program" : firmwareId.toString();
    }

    // ---- ownership and the in-game editor --------------------------------------

    private static final String SOURCE_ARCH = "msp430";
    public static final int MAX_SOURCE = 24_000, MAX_HINTS = 4_000, MAX_SECRET = 64;

    /** A starting point for someone writing their first program. */
    private static final String TEMPLATE = """
            ; My lock. F5 assembles this and loads it into the computer.
            ; In the debugger, "help asm" explains the instructions.

                    .org  0x4400
            start:  mov   #0x4400, sp
            again:  mov   #ask, r15
                    call  #puts
                    mov   #0x2000, r15          ; where the answer is stored
                    mov   #0x20, r14            ; the most characters to accept
                    call  #gets
                    cmp.b #'7', &0x2000         ; is the first character a 7?
                    jnz   again
                    mov.b #15, &RS_OUT_BACK     ; yes: signal on, out of the back
                    bis   #0x10, sr             ; and stop

            ; print the text r15 points at
            puts:   mov.b @r15+, r14
                    tst.b r14
                    jz    pdone
                    mov.b r14, &CON_TX
                    jmp   puts
            pdone:  ret

            ; wait for a line: r15 = where to put it, r14 = most characters
            gets:   mov   r15, &CON_BUF
                    mov   r14, &CON_LEN
                    mov.b #1, &CON_CTL
                    ret

            ask:    .asciz "What is the magic number?\\n"

                    .org  0xfffe
                    .word start
            """;

    /** Records who placed the block. Only they, or an operator, may reprogram it or read its source. */
    public void claim(UUID player) {
        owner = player;
        setChanged();
    }

    boolean mayProgram(ServerPlayer player) {
        if (player.getUUID().equals(owner) || player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) return true;
        // a computer standing in your plot is yours to program, whoever put it there
        Plots.Plot plot = level instanceof ServerLevel serverLevel ? Plots.of(serverLevel).at(worldPosition) : null;
        return plot != null && plot.owner().equals(player.getUUID());
    }

    void openEditor(ServerPlayer player) {
        if (!ModClients.hasMod(player)) {
            player.sendSystemMessage(Component.literal("Writing programs needs the Minecorruption mod installed. The terminal and debugger work without it."));
            return;
        }
        if (!mayProgram(player)) {
            player.sendSystemMessage(Component.literal("This computer belongs to someone else."));
            return;
        }
        String text = source;
        if (text == null) {
            FirmwareRegistry.Entry entry = FirmwareRegistry.get(firmwareId);
            // the default tutorial is not what someone opening the editor wants to edit: give them a starting point
            text = entry == null || entry.source() == null || firmwareId.equals(Minecorruption.id("tutorial")) ? TEMPLATE : entry.source();
        }
        String hints = source != null ? sourceHints : "";
        ServerPlayNetworking.send(player, new Net.OpenEditor(worldPosition, title(), text, hints, secret));
    }

    /** Assembles a program from the editor and, if it is sound, installs and starts it. */
    void program(ServerPlayer player, String text, String hints, String password) {
        if (!mayProgram(player) || !isNear(player)) return;
        if (text.length() > MAX_SOURCE || hints.length() > MAX_HINTS || password.length() > MAX_SECRET) {
            ServerPlayNetworking.send(player, new Net.EditorResult(worldPosition, false, 0, "Too long to store."));
            return;
        }
        Firmware built;
        try {
            built = Architectures.get(SOURCE_ARCH).assemble(text);
        } catch (Msp430Assembler.AsmException e) {
            ServerPlayNetworking.send(player, new Net.EditorResult(worldPosition, false, e.line(), e.getMessage().lines().findFirst().orElse("error")));
            return;
        } catch (RuntimeException e) {
            ServerPlayNetworking.send(player, new Net.EditorResult(worldPosition, false, 0, "Could not assemble: " + e.getMessage()));
            return;
        }
        int size = 0, vector = 1 << Architectures.get(SOURCE_ARCH).addressBits();
        boolean hasVector = false;
        for (Firmware.Segment segment : built.segments()) {
            size += segment.data().length;
            hasVector |= segment.address() <= vector - 2 && segment.address() + segment.data().length >= vector;
        }
        if (!hasVector) {
            ServerPlayNetworking.send(player, new Net.EditorResult(worldPosition, false, 0,
                    "Nothing says where to start. End with:  .org 0xfffe  and  .word start"));
            return;
        }
        source = text;
        sourceHints = hints;
        secret = password;
        restart();
        ServerPlayNetworking.send(player, new Net.EditorResult(worldPosition, true, 0, "Assembled " + size + " bytes and started."));
    }

    void serverTick() {
        Machine m = machine();
        if (m == null) return;
        if (m.state() == Machine.State.RUNNING) {
            m.run(STEPS_PER_TICK);
            setChanged();
        }
        if (!stopAnnounced && (m.state() == Machine.State.HALTED || m.state() == Machine.State.FAULTED)) {
            stopAnnounced = true;
            print(m.state() == Machine.State.FAULTED ? "\n[fault: " + m.faultMessage() + "]" : "\n[program finished]");
            print("\n[press Enter to reboot]\n");
        }
        if (outputsChanged) {
            outputsChanged = false;
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock(), null);
        }
        showState(m);
        flush();
    }

    /** Keeps the block's look in step with the machine, with a sound when something changes. */
    private void showState(Machine m) {
        boolean powered = false;
        for (int face = 0; face < 6; face++) powered |= m.redstone().output(face) > 0;
        ComputerBlock.Screen screen = switch (m.state()) {
            case WAITING_INPUT -> ComputerBlock.Screen.PROMPT;
            case FAULTED -> ComputerBlock.Screen.FAULT;
            default -> ComputerBlock.Screen.IDLE;
        };
        BlockState now = getBlockState();
        boolean wasPowered = now.getValue(ComputerBlock.POWERED);
        ComputerBlock.Screen wasScreen = now.getValue(ComputerBlock.SCREEN);
        if (powered == wasPowered && screen == wasScreen) return;

        if (powered != wasPowered) {       // a relay clicking over, whatever the signal is wired to
            level.playSound(null, worldPosition, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.6f, powered ? 0.9f : 0.6f);
        }
        if (screen == ComputerBlock.Screen.FAULT && wasScreen != screen) {
            level.playSound(null, worldPosition, SoundEvents.REDSTONE_TORCH_BURNOUT, SoundSource.BLOCKS, 0.5f, 1.4f);
        }
        level.setBlock(worldPosition, now.setValue(ComputerBlock.POWERED, powered).setValue(ComputerBlock.SCREEN, screen), 2);
    }

    // ---- redstone -----------------------------------------------------------

    int output(Direction side) {
        Machine m = machine();
        if (m == null) return 0;
        Direction facing = getBlockState().getValue(ComputerBlock.FACING);
        for (int face = 0; face < 6; face++) {
            if (ComputerBlock.faceDirection(facing, face) == side) return m.redstone().output(face);
        }
        return 0;
    }

    void refreshInputs() {
        if (machine == null || level == null) return;
        Direction facing = getBlockState().getValue(ComputerBlock.FACING);
        for (int face = 0; face < 6; face++) {
            Direction side = ComputerBlock.faceDirection(facing, face);
            machine.redstone().setInput(face, level.getSignal(worldPosition.relative(side), side));
        }
    }

    // ---- terminal -----------------------------------------------------------

    void openTerminal(ServerPlayer player) {
        viewers.add(player.getUUID());
        String text = machine() == null ? "[no firmware named " + firmwareId + " is loaded]\n" : log.toString();
        if (ModClients.hasMod(player)) Net.open(player, worldPosition, false, title(), text);
        else VanillaUi.openTerminal(player, worldPosition, title(), text);
    }

    void closeTerminal(ServerPlayer player) {
        viewers.remove(player.getUUID());
    }

    /** A line typed at the terminal: the answer to a prompt, or Enter on a stopped machine to reboot it. */
    void terminalInput(ServerPlayer player, String line) {
        Machine m = machine();
        if (m == null || !isNear(player)) return;
        switch (m.state()) {
            case WAITING_INPUT -> {
                // echo what was typed; if the program printed its own prompt, carry on along that line
                boolean midLine = log.length() > 0 && log.charAt(log.length() - 1) != '\n';
                print((midLine ? "" : "> ") + line + "\n");
                m.provideInput(InputText.parse(line));
            }
            case HALTED, FAULTED -> reboot();
            default -> {}       // still computing: nothing is listening
        }
        setChanged();
    }

    /**
     * The terminal's Reboot button: anyone standing at the computer may restart it, whatever it is
     * doing. Without this a program that keeps asking for input could never be started afresh.
     */
    void requestReboot(ServerPlayer player) {
        if (isNear(player)) reboot();
    }

    void reboot() {
        Machine m = machine();
        if (m == null) return;
        m.reset();
        refreshInputs();
        stopAnnounced = false;
        outputsChanged = true;
        log.setLength(0);
        unsent.setLength(0);
        for (ServerPlayer viewer : onlineViewers()) {
            if (ModClients.hasMod(viewer)) Net.open(viewer, worldPosition, false, title(), "");
            else VanillaUi.openTerminal(viewer, worldPosition, title(), "");
        }
        setChanged();
    }

    /** Installs different firmware and starts it. */
    void flash(Identifier id) {
        firmwareId = id;
        source = null;
        sourceHints = "";
        restart();
    }

    /** Throws the current machine away and starts whatever this computer is now set to run. */
    private void restart() {
        machine = null;
        savedState = null;
        stopAnnounced = false;
        outputsChanged = true;
        log.setLength(0);
        unsent.setLength(0);
        if (machine() == null) level.updateNeighborsAt(worldPosition, getBlockState().getBlock(), null);
        for (ServerPlayer viewer : onlineViewers()) openTerminal(viewer);
        setChanged();
    }

    /** Sets the password the security module checks against. Empty means it accepts nothing. */
    void setSecret(String secret) {
        this.secret = secret;
        if (machine != null) machine.hsm().setSecret(secret.getBytes(StandardCharsets.ISO_8859_1));
        setChanged();
    }

    private void print(String s) {
        log.append(s);
        if (log.length() > LOG_LIMIT) log.delete(0, log.length() - LOG_LIMIT);
        unsent.append(s);
    }

    private void flush() {
        if (unsent.length() == 0) return;
        String text = unsent.toString();
        unsent.setLength(0);
        for (ServerPlayer viewer : onlineViewers()) {
            if (ModClients.hasMod(viewer)) Net.output(viewer, worldPosition, false, text);
            else VanillaUi.terminalOutput(viewer, worldPosition, text);
        }
    }

    /** Viewers who are still connected and close by; anyone else is dropped from the list. */
    private Set<ServerPlayer> onlineViewers() {
        Set<ServerPlayer> online = new HashSet<>();
        if (!(level instanceof ServerLevel serverLevel)) return online;
        for (Iterator<UUID> it = viewers.iterator(); it.hasNext(); ) {
            ServerPlayer p = serverLevel.getServer().getPlayerList().getPlayer(it.next());
            if (p == null || p.level() != level || !isNear(p)) it.remove();
            else online.add(p);
        }
        return online;
    }

    private boolean isNear(ServerPlayer player) {
        return player.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5) <= REACH_SQUARED;
    }

    // ---- persistence --------------------------------------------------------

    @Override protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        out.putString("firmware", firmwareId.toString());
        out.putString("log", log.toString());
        out.putString("secret", secret);
        if (owner != null) out.putString("owner", owner.toString());
        if (source != null) {
            out.putString("source", source);
            out.putString("source_hints", sourceHints);
        }
        if (machine != null) {
            out.putInt("firmware_hash", firmwareHash);
            out.store("state", Codec.BYTE_BUFFER, ByteBuffer.wrap(machine.snapshot()));
        } else if (savedState != null) {
            out.putInt("firmware_hash", savedHash);
            out.store("state", Codec.BYTE_BUFFER, ByteBuffer.wrap(savedState));
        }
    }

    @Override protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        Identifier id = Identifier.tryParse(in.getStringOr("firmware", ""));
        if (id != null) firmwareId = id;
        log.setLength(0);
        log.append(in.getStringOr("log", ""));
        secret = in.getStringOr("secret", "");
        try {
            owner = in.getString("owner").map(UUID::fromString).orElse(null);
        } catch (IllegalArgumentException e) {
            owner = null;
        }
        source = in.getString("source").orElse(null);
        sourceHints = in.getStringOr("source_hints", "");
        savedHash = in.getIntOr("firmware_hash", 0);
        savedState = in.read("state", Codec.BYTE_BUFFER).map(buffer -> {
            byte[] bytes = new byte[buffer.remaining()];
            buffer.duplicate().get(bytes);
            return bytes;
        }).orElse(null);
        machine = null;
    }
}
