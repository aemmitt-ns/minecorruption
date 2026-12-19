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
import minecorruption.core.Disk;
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
    private Disk disk;                    // in the drive, or null
    private int seenGeneration = FirmwareRegistry.generation();
    private boolean driveLocked;          // only whoever may program this computer can change its disk
    private boolean debugLive;            // the debugger copies this run as it stands, instead of starting a new one

    private final Host world = new Host() {
        @Override public void consoleOutput(int ch) {
            print(String.valueOf(ch == '\n' || (ch >= 0x20 && ch < 0x7F) ? (char) ch : '.'));
        }

        @Override public void redstoneChanged(int face, int level) {
            outputsChanged = true;      // applied after the CPU's time slice, not in the middle of it
        }

        @Override public void diskWritten() {
            setChanged();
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
                    machine = new Machine(arch, withHintsPage(build(source), sourceHints));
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
            machine.drive().insert(disk);
            outputsChanged = true;
            refreshInputs();
        }
        return machine;
    }

    public Identifier firmwareId() {
        return firmwareId;
    }

    /** Everything on the terminal at the moment. */
    public String terminalText() {
        return log.toString();
    }

    /** What this computer is running, for window titles. */
    public String title() {
        return source != null ? "custom program" : firmwareId.toString();
    }

    // ---- ownership and the in-game editor --------------------------------------

    private static final String SOURCE_ARCH = "msp430";
    /** Room for a compiled program pasted in as hex, names and all, as well as for assembly typed by hand. */
    public static final int MAX_SOURCE = 64_000, MAX_HINTS = 4_000, MAX_SECRET = 64;

    /**
     * What the editor holds, as a program. It is either assembly, or a program compiled
     * elsewhere and pasted in as Intel HEX (what {@code ./mc copy} puts on the clipboard), which
     * brings its own names and hints with it. HEX lines start with a colon; assembly never does.
     */
    private static Firmware build(String text) {
        return text.stripLeading().startsWith(":") ? minecorruption.core.IntelHex.parse(text) : Architectures.get(SOURCE_ARCH).assemble(text);
    }

    /** Hints typed on the editor's Hints page replace any that came with the program; an empty page leaves those be. */
    private static Firmware withHintsPage(Firmware firmware, String page) {
        return page.isBlank() ? firmware : firmware.withHints(Firmware.parseHints(page));
    }

    /** A starting point for someone writing their first program: a working lock, and the helpers most programs need. */
    private static final String TEMPLATE = starter();

    private static String starter() {
        try (var in = Machine.class.getResourceAsStream("/minecorruption/starter.s")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (java.io.IOException | NullPointerException e) {
            throw new IllegalStateException("the starter program is missing from the mod", e);
        }
    }

    /** Records who placed the block. Only they, or an operator, may reprogram it or read its source. */
    public void claim(UUID player) {
        owner = player;
        setChanged();
    }

    boolean mayProgram(ServerPlayer player) {
        if (player.getUUID().equals(owner) || player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) return true;
        // A computer nobody owns (one a command or function put there) belongs to whoever owns the plot
        // it stands in. One that has an owner stays theirs wherever it is carried and set down.
        if (owner != null) return false;
        Plots.Plot plot = level instanceof ServerLevel serverLevel ? Plots.of(serverLevel).at(worldPosition) : null;
        return plot != null && plot.owner().equals(player.getUUID());
    }

    public UUID owner() {
        return owner;
    }

    // ---- picked up and put down ------------------------------------------------

    /** Whether there is anything here that would be lost if the block simply vanished. */
    boolean hasContents() {
        return source != null || !secret.isEmpty() || driveLocked || debugLive || !firmwareId.equals(Minecorruption.id("tutorial"));
    }

    /**
     * This computer as an item. If it holds anything, the item carries it, the way a shulker box
     * carries its contents: the program and hints, the password, what firmware it runs, the drive
     * lock and who owns it. Placing the item brings all of it back, and the program starts afresh.
     * The disk is not included: it drops beside the computer, as a disk.
     */
    net.minecraft.world.item.ItemStack asItem() {
        net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(ModContent.COMPUTER_ITEM);
        if (!hasContents() || level == null) return stack;
        net.minecraft.nbt.CompoundTag tag = saveCustomOnly(level.registryAccess());
        for (String gone : new String[] {"state", "firmware_hash", "log", "disk", "disk_label", "disk_protected"}) tag.remove(gone);
        stack.set(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA,
                net.minecraft.world.item.component.TypedEntityData.of(ModContent.COMPUTER_ENTITY, tag));
        return stack;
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
        Firmware built = assemble(player, text);
        if (built == null) return;
        int size = 0, vector = 1 << Architectures.get(SOURCE_ARCH).addressBits();
        boolean hasVector = false;
        for (Firmware.Segment segment : built.segments()) {
            size += segment.data().length;
            hasVector |= segment.address() <= vector - 2 && segment.address() + segment.data().length >= vector;
        }
        if (!hasVector) {
            ServerPlayNetworking.send(player, new Net.EditorResult(worldPosition, false, 0,
                    text.stripLeading().startsWith(":") ? "That compiled program has no reset vector, so nothing says where it starts."
                            : "Nothing says where to start. End with:  .org 0xfffe  and  .word start"));
            return;
        }
        source = text;
        sourceHints = hints;
        secret = password;
        restart();
        boolean compiled = text.stripLeading().startsWith(":");
        ServerPlayNetworking.send(player, new Net.EditorResult(worldPosition, true, 0, compiled
                ? "Installed a compiled program: " + size + " bytes, " + built.symbols().size() + " names. Started."
                : "Assembled " + size + " bytes and started."));
    }

    /** Assembles a program from the editor; on a mistake, tells the editor where and returns null. */
    private Firmware assemble(ServerPlayer player, String text) {
        try {
            return build(text);
        } catch (Msp430Assembler.AsmException e) {
            ServerPlayNetworking.send(player, new Net.EditorResult(worldPosition, false, e.line(), e.getMessage().lines().findFirst().orElse("error")));
        } catch (RuntimeException e) {
            ServerPlayNetworking.send(player, new Net.EditorResult(worldPosition, false, 0, (text.stripLeading().startsWith(":") ? "Could not read that compiled program: " : "Could not assemble: ") + e.getMessage()));
        }
        return null;
    }

    /** The editor's "To disk": assembles the program and writes it onto the disk in the drive, for a loader to run. */
    void programToDisk(ServerPlayer player, String text) {
        if (!mayProgram(player) || !isNear(player) || text.length() > MAX_SOURCE) return;
        String problem = disk == null ? "There is no disk in this computer's drive. Put one in first."
                : disk.writeProtected() ? "The disk in the drive is write-protected." : null;
        if (problem != null) {
            ServerPlayNetworking.send(player, new Net.EditorResult(worldPosition, false, 0, problem));
            return;
        }
        Firmware built = assemble(player, text);
        if (built == null) return;
        Disk made;
        try {
            made = Disk.program(built, Architectures.get(SOURCE_ARCH).addressBits());
        } catch (IllegalArgumentException e) {
            ServerPlayNetworking.send(player, new Net.EditorResult(worldPosition, false, 0, "Cannot go on a disk: " + e.getMessage()));
            return;
        }
        System.arraycopy(made.data(), 0, disk.data(), 0, Disk.SIZE);
        setChanged();
        ServerPlayNetworking.send(player, new Net.EditorResult(worldPosition, true, 0,
                "Wrote " + made.used() + " bytes to the disk. A computer running the loader (boot) will run it."));
    }

    /** The editor's "Drive": while locked, only someone who may program this computer can change its disk. */
    void toggleDriveLock(ServerPlayer player) {
        if (!mayProgram(player) || !isNear(player)) return;
        setDriveLocked(!driveLocked);
        ServerPlayNetworking.send(player, new Net.EditorResult(worldPosition, true, 0,
                driveLocked ? "Drive locked: only you can put a disk in or take it out." : "Drive unlocked: anyone can change the disk."));
    }

    /** The editor's "Debug": whether a debugger gets a new run of the program (the usual way) or a copy of this run as it stands. */
    void toggleDebugMode(ServerPlayer player) {
        if (!mayProgram(player) || !isNear(player)) return;
        setDebugLive(!debugLive);
        ServerPlayNetworking.send(player, new Net.EditorResult(worldPosition, true, 0, debugLive
                ? "Debuggers now copy this computer as it stands: memory, registers and all."
                : "Debuggers now start a new run of the program, and see nothing of this one."));
    }

    void setDebugLive(boolean live) {
        debugLive = live;
        setChanged();
    }

    public boolean debugLive() {
        return debugLive;
    }

    void setDriveLocked(boolean locked) {
        driveLocked = locked;
        setChanged();
    }

    // ---- the disk drive -------------------------------------------------------------

    public Disk disk() {
        return disk;
    }

    /** Puts a disk in the drive (null empties it) without anyone's hands being involved. */
    void setDisk(Disk disk) {
        this.disk = disk;
        if (machine != null) machine.drive().insert(disk);
        setChanged();
    }

    private boolean mayUseDrive(ServerPlayer player) {
        if (!driveLocked || mayProgram(player)) return true;
        player.sendOverlayMessage(Component.literal("This computer's drive is locked."));
        return false;
    }

    /** The disk in the player's hand goes into the drive; a disk already there comes out into the hand. */
    void insertDisk(ServerPlayer player, net.minecraft.world.InteractionHand hand) {
        if (!mayUseDrive(player)) return;
        Disk incoming = DiskItem.read(player.getItemInHand(hand)), old = disk;
        setDisk(incoming);
        player.setItemInHand(hand, old == null ? net.minecraft.world.item.ItemStack.EMPTY : DiskItem.stack(old));
        level.playSound(null, worldPosition, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.8f, 1.2f);
        player.sendOverlayMessage(Component.literal("Disk in the drive" + (incoming.label().isEmpty() ? "." : ": " + incoming.label())));
    }

    void ejectDisk(ServerPlayer player) {
        if (!isNear(player)) return;
        if (disk == null) {
            player.sendOverlayMessage(Component.literal("The drive is empty."));
            return;
        }
        if (!mayUseDrive(player)) return;
        net.minecraft.world.item.ItemStack out = DiskItem.stack(disk);
        setDisk(null);
        if (!player.addItem(out)) net.minecraft.world.Containers.dropItemStack(level, player.getX(), player.getY(), player.getZ(), out);
        level.playSound(null, worldPosition, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.8f, 1.2f);
        player.sendOverlayMessage(Component.literal("Disk taken out."));
    }

    /** A broken computer drops the disk that was in it. */
    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (disk != null && level != null) {
            net.minecraft.world.Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, DiskItem.stack(disk));
            disk = null;
        }
        super.preRemoveSideEffects(pos, state);
    }

    void serverTick() {
        if (seenGeneration != FirmwareRegistry.generation()) {      // datapacks were reloaded
            seenGeneration = FirmwareRegistry.generation();
            FirmwareRegistry.Entry entry = source != null ? null : FirmwareRegistry.get(firmwareId);
            // changed firmware starts afresh; unchanged firmware carries on exactly where it was
            if (source == null && (machine == null ? entry != null : entry == null || entry.hash() != firmwareHash)) restart();
        }
        Machine m = machine();
        if (m == null) return;
        m.tick();                               // the timer's clock; a sleeping program wakes when its ticks are up
        if (m.state() == Machine.State.RUNNING) {
            m.run(STEPS_PER_TICK);              // returns at once while the program sleeps
            setChanged();
        }
        if (m.rebootRequested()) reboot();      // the program asked to start over: clear the screen and do so
        if (!stopAnnounced && (m.state() == Machine.State.HALTED || m.state() == Machine.State.FAULTED)) {
            stopAnnounced = true;
            print(m.state() == Machine.State.FAULTED ? "\n[fault: " + m.faultMessage() + "]" : "\n[program finished]");
            print("\n[press Enter to reboot]\n");
        }
        if (outputsChanged) {
            outputsChanged = false;
            outputsMoved();
        }
        showState(m);
        flush();
    }

    /** Tells the surroundings a signal changed: the blocks against each face, and what touches those, since a face powers the block against it. */
    private void outputsMoved() {
        level.updateNeighborsAt(worldPosition, getBlockState().getBlock(), null);
        for (Direction side : Direction.values()) level.updateNeighborsAt(worldPosition.relative(side), getBlockState().getBlock(), null);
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
        if (machine() == null) outputsMoved();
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
        out.putBoolean("drive_locked", driveLocked);
        out.putBoolean("debug_live", debugLive);
        if (disk != null) {
            out.store("disk", Codec.BYTE_BUFFER, ByteBuffer.wrap(java.util.Arrays.copyOf(disk.data(), disk.used())));
            out.putString("disk_label", disk.label());
            out.putBoolean("disk_protected", disk.writeProtected());
        }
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
        driveLocked = in.getBooleanOr("drive_locked", false);
        debugLive = in.getBooleanOr("debug_live", false);
        disk = in.read("disk", Codec.BYTE_BUFFER).map(buffer -> {
            byte[] bytes = new byte[Math.min(buffer.remaining(), Disk.SIZE)];
            buffer.duplicate().get(bytes);
            return new Disk(bytes).label(in.getStringOr("disk_label", "")).writeProtected(in.getBooleanOr("disk_protected", false));
        }).orElse(null);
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
